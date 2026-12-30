package player.platform.spotify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Looper
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import player.core.domain.PlayQueue
import player.core.domain.PlaybackSource
import player.core.domain.PlayerState
import player.core.domain.QueueEntry
import player.core.domain.RepeatMode
import player.core.domain.SpotifyCollection
import player.core.domain.SpotifyException
import player.core.domain.SpotifyFriend
import player.core.domain.SpotifyPlayer
import player.core.domain.Track

/**
 * Comanda o motor do Spotify. No Soloist, a Web API só escolhe o que tocar; pausar, pular e o resto vão direto pelo
 * controle local, sem depender da internet. Usar só na thread principal, da qual [scope] é.
 */
@OptIn(UnstableApi::class)
internal class SoloistPlayerController(
    private val context: Context,
    private val soloist: Soloist,
    private val api: SpotifyApi,
    private val scope: CoroutineScope,
    /** Mantém o app vivo com a tela apagada. */
    private val keepAlive: () -> Unit,
    private val onLogin: (Boolean) -> Unit,
    /** Verdadeiro se parou por a versão do Soloist ter vencido. */
    private val onStopped: (Boolean) -> Unit,
) : SpotifyPlayer {
    private val playback = MutableStateFlow(SoloistPlayback())
    private val mutableState = MutableStateFlow(PlayerState(source = PlaybackSource.SPOTIFY))
    override val state: StateFlow<PlayerState> = mutableState.asStateFlow()
    override val positionMs: Long get() = playback.value.positionAt(System.currentTimeMillis())
    val isLoggedIn: Boolean get() = soloist.isRunning && playback.value.loggedIn == true
    val quality: String? get() = playback.value.quality

    /** O que a pessoa pediu e o Soloist ainda não confirmou: a tela responde na hora. */
    private var wanted: Boolean? = null
    private var wantedTrack: Track? = null
    private var replacedUri: String? = null
    private var error: String? = null

    /** Fechado pela pessoa: a notificação sai, mas a música fica guardada. */
    private var released = false

    /** Para recomeçar do mesmo ponto depois de desligar o Soloist parado. */
    private var resume: Resume? = null
    private var starting: Job? = null
    private var idle: Job? = null
    private var unwanted: Job? = null
    private var queue: Job? = null
    private var asked: CompletableDeferred<List<SpotifyFriend>>? = null

    /** O mesmo player, na forma que a notificação e os fones entendem. */
    val sessionPlayer: Player = SessionPlayer()

    private val focus = Focus()
    private val wake = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "voltzmusic:spotify").apply { setReferenceCounted(false) }

    init {
        soloist.listener = object : Soloist.Listener {
            override fun onEvent(event: JSONObject) { scope.launch { received(event) } }
            override fun onStopped(expired: Boolean) { scope.launch { stopped(expired) } }
        }
    }

    // ---- Pedidos ----

    override fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean) {
        val first = tracks.getOrNull(startIndex) ?: return
        // Listas soltas não têm endereço próprio, então vão inteiras no pedido, que tem limite de tamanho.
        val uris = tracks.drop(startIndex).take(MAX_URIS).map { it.uri }
        begin(first, shuffle) { playOnline(JSONObject().put("uris", JSONArray(uris))) }
    }

    override fun playCollection(collection: SpotifyCollection, first: Track?, shuffle: Boolean) = begin(first, shuffle) {
        val request = JSONObject().put("context_uri", collection.uri)
        if (first != null) playOnline(request.put("offset", JSONObject().put("uri", first.uri)))
        else if (!soloist.load(request)) soloist.send("play", "uri" to collection.uri)
    }

    override fun playRadio(first: Track) = begin(first, shuffle = false) {
        // Repetindo, a primeira música nunca daria lugar às parecidas.
        setRepeat(RepeatMode.OFF)
        playOnline(JSONObject().put("uris", JSONArray(listOf(first.uri))))
    }

    private fun begin(first: Track?, shuffle: Boolean?, action: suspend () -> Unit) {
        starting?.cancel()
        error = null
        wantedTrack = first
        replacedUri = playback.value.track?.uri
        setWanted(true)
        if (!focus.request()) return fail("Outro app está usando o som.")
        keepAlive()
        starting = scope.launch {
            try {
                connect()
                if (shuffle != null) soloist.send("set_shuffle", "enabled" to shuffle)
                action()
                // O Soloist confirma por evento. Sem ele, o pedido se perdeu no caminho.
                withTimeout(CONFIRM_MS) { playback.first { it.isPlaying && (first == null || arrived(it.track)) } }
                wantedTrack = null
                publish()
            } catch (_: TimeoutCancellationException) {
                fail("O Spotify não começou a tocar. Tente de novo.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: SpotifyException) {
                fail(e.message)
            }
        }
    }

    override suspend fun friends(): List<SpotifyFriend> {
        // Com a tela aberta, o motor não desliga por falta de música.
        idle?.cancel()
        idle = null
        try {
            connect()
            val answer = asked?.takeIf { it.isActive } ?: CompletableDeferred<List<SpotifyFriend>>().also {
                asked = it
                if (!soloist.send("friends")) it.completeExceptionally(SpotifyException(FRIENDS_FAILED))
            }
            return withTimeout(CONNECT_MS) { answer.await() }
        } catch (_: TimeoutCancellationException) {
            asked = null
            throw SpotifyException("O Spotify não respondeu. Confira a internet.")
        } finally {
            publish()
        }
    }

    /** Liga o Soloist, se preciso, e espera ele entrar na conta. */
    private suspend fun connect() {
        try {
            withTimeout(CONNECT_MS) {
                // Um processo antigo pode ainda estar terminando.
                while (!soloist.isRunning) { soloist.start(); delay(100) }
                playback.first { it.loggedIn == true }
            }
        } catch (_: TimeoutCancellationException) {
            throw SpotifyException(
                if (playback.value.loggedIn == false) "Conecte este aparelho de novo na área do Spotify."
                else "O Spotify não respondeu. Confira a internet.",
            )
        }
    }

    private suspend fun playOnline(request: JSONObject) {
        if (soloist.load(request)) return
        soloist.send("activate")
        // Logo depois de ligar, o Spotify leva um instante para listar o aparelho.
        for (attempt in 1..DEVICE_ATTEMPTS) {
            val device = api.deviceId(soloist.deviceName)
            if (device != null) return api.play(device, request)
            delay(1_000)
        }
        throw SpotifyException("O Spotify ainda não enxerga este aparelho. Tente de novo.")
    }

    override fun togglePlayback() = if (state.value.isPlaying) pause() else start()

    private fun start() {
        val now = playback.value
        val again = resume
        when {
            soloist.isRunning && now.track != null && now.loggedIn == true -> {
                error = null
                setWanted(true)
                if (!focus.request()) return fail("Outro app está usando o som.")
                keepAlive()
                soloist.send("play")
            }
            again != null -> begin(again.track, null) {
                playOnline(
                    JSONObject().put("position_ms", again.positionMs).apply {
                        if (again.contextUri == null) put("uris", JSONArray(listOf(again.track.uri)))
                        else put("context_uri", again.contextUri).put("offset", JSONObject().put("uri", again.track.uri))
                    },
                )
            }
        }
    }

    private fun pause() {
        focus.abandon()
        hold()
    }

    private fun hold() {
        starting?.cancel()
        setWanted(false)
        soloist.send("pause")
    }

    override fun next() { soloist.send("skip_next") }
    override fun previous() { if (positionMs > RESTART_AFTER_MS) seekTo(0) else soloist.send("skip_prev") }

    override fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0)
        if (!soloist.send("seek", "position_ms" to target)) return
        playback.value = playback.value.copy(anchorMs = target, anchorAt = System.currentTimeMillis())
        publish()
    }

    /** A fila do Spotify só anda para a frente, uma música por vez. */
    override fun skipTo(entryId: Long) {
        val steps = state.value.queue.entries.indexOfFirst { it.id == entryId }
        repeat(steps.coerceAtLeast(0)) { soloist.send("skip_next") }
    }

    override fun setShuffle(enabled: Boolean) { soloist.send("set_shuffle", "enabled" to enabled) }

    override fun setRepeat(mode: RepeatMode) {
        val (first, second) = when (mode) {
            RepeatMode.OFF -> ("set_repeat_track" to false) to ("set_repeat_context" to false)
            RepeatMode.ALL -> ("set_repeat_track" to false) to ("set_repeat_context" to true)
            RepeatMode.ONE -> ("set_repeat_context" to false) to ("set_repeat_track" to true)
        }
        soloist.send(first.first, "enabled" to first.second)
        soloist.send(second.first, "enabled" to second.second)
    }

    override fun playNext(tracks: List<Track>) = addToQueue(tracks)

    override fun addToQueue(tracks: List<Track>) {
        val sent = tracks.all { soloist.send("add_to_queue", "uri" to it.uri) }
        if (!sent) fail("Toque algo do Spotify antes de montar a fila.")
    }

    // O Spotify não oferece estas duas; as telas escondem os botões.
    override fun removeFromQueue(entryId: Long) = Unit
    override fun moveInQueue(from: Int, to: Int) = Unit

    override fun dismissError() {
        error = null
        publish()
    }

    /** Desliga tudo. A música e o ponto ficam para a próxima vez. */
    fun release() {
        starting?.cancel()
        focus.abandon()
        released = true
        soloist.stop()
        publish()
    }

    // ---- O que chega do Soloist ----

    private fun received(event: JSONObject) {
        when (event.optString("type")) {
            "playback_failed" -> return refused(event.text("reason"))
            "queue_stale" -> return readQueue()
            "friends" -> {
                val list = event.optJSONArray("friends")
                if (list != null) asked?.complete(readFriends(list, System.currentTimeMillis()))
                else asked?.completeExceptionally(SpotifyException(FRIENDS_FAILED))
                return
            }
        }
        val before = playback.value
        val now = before.after(event)
        playback.value = now
        if (now.loggedIn == true && before.loggedIn != true) {
            // Antes do login ele recusa estas perguntas.
            soloist.send("get_state")
            soloist.send("get_queue")
        }
        if (now.loggedIn != before.loggedIn) now.loggedIn?.let(onLogin)
        if (now.track != null) {
            if (arrived(now.track)) wantedTrack = null
            resume = Resume(now.track, now.contextUri, now.positionAt(System.currentTimeMillis()))
        }
        // "Parado" logo após pedir para tocar é o estado antigo, ainda a caminho.
        if (wanted == now.isPlaying) wanted = null
        if (now.isPlaying && !before.isPlaying && starting?.isActive != true) {
            // Começou pelo app do Spotify, em outro aparelho por exemplo.
            if (focus.request()) keepAlive() else hold()
        }
        publish()
    }

    /** Só o librespot avisa disto: o Soloist resolve sozinho ou para. */
    private fun refused(reason: String?) {
        starting?.cancel()
        playback.value = playback.value.copy(status = "paused", speed = 0.0)
        fail(
            when (reason) {
                "key" -> "O Spotify não entrega o som desta conta ao librespot, o que é comum em contas novas. Escolha o Soloist em Conta e som."
                "login" -> "O Spotify recusou a entrada pelo librespot. Autorize o som de novo em Conta e som."
                "premium" -> "O Spotify só deixa outros apps tocarem em contas Premium."
                else -> "O librespot não conseguiu abrir estas músicas. Tente outra ou escolha o Soloist em Conta e som."
            },
        )
    }

    /** O librespot só conhece os endereços das próximas. Vários avisos seguidos viram um pedido só. */
    private fun readQueue() {
        queue?.cancel()
        queue = scope.launch {
            // O Spotify leva um instante para saber o que mudou aqui.
            delay(QUEUE_DELAY_MS)
            val next = try { api.queue() } catch (_: SpotifyException) { return@launch }
            playback.value = playback.value.copy(upcoming = next.mapIndexed { i, track -> QueueEntry(stableId("$i ${track.uri}"), track, i + 1) })
            publish()
        }
    }

    /** A música pedida chegou, mesmo que o Spotify a tenha trocado por outra versão da mesma gravação. */
    private fun arrived(track: Track?) = track != null && (track.uri == wantedTrack?.uri || track.uri != replacedUri)

    private fun stopped(expired: Boolean) {
        val wasPlaying = state.value.isPlaying
        playback.value = SoloistPlayback(shuffle = playback.value.shuffle, repeat = playback.value.repeat)
        wanted = null
        wantedTrack = null
        queue?.cancel()
        asked?.completeExceptionally(SpotifyException(FRIENDS_FAILED))
        onStopped(expired)
        // Desligado a pedido não é falha.
        if (wasPlaying && (expired || !released)) {
            starting?.cancel()
            fail(if (expired) "Esta versão do Soloist venceu. Baixe a nova na área do Spotify." else "O Spotify parou. Toque de novo para religar.")
        } else publish()
    }

    private fun setWanted(playing: Boolean) {
        wanted = playing
        if (playing) released = false
        unwanted?.cancel()
        // Se o Soloist nunca confirmar, volta a valer o que ele diz.
        unwanted = scope.launch {
            delay(CONNECT_MS + CONFIRM_MS)
            wanted = null
            publish()
        }
        publish()
    }

    private fun fail(message: String?) {
        error = message
        wanted = null
        wantedTrack = null
        focus.abandon()
        publish()
    }

    private fun publish() {
        val now = playback.value
        val playing = wanted ?: now.isPlaying
        val current = wantedTrack ?: now.track ?: resume?.track
        val entries = if (current == null) emptyList() else {
            listOf(QueueEntry(stableId("atual ${current.uri}"), current, 0)) + if (wantedTrack == null) now.upcoming else emptyList()
        }
        mutableState.value = PlayerState(PlayQueue(entries, 0, now.shuffle), playing, now.repeat, error, PlaybackSource.SPOTIFY)
        (sessionPlayer as SessionPlayer).refresh()

        focus.watchHeadphones(playing)
        if (playing) wake.acquire(WAKE_LIMIT_MS) else if (wake.isHeld) wake.release()
        if (playing) {
            idle?.cancel()
            idle = null
        } else if (idle == null && soloist.isRunning && now.loggedIn == true) {
            // Ligado à toa, o Soloist gasta bateria.
            idle = scope.launch {
                delay(IDLE_MS)
                idle = null
                soloist.stop()
            }
        }
    }

    private class Resume(val track: Track, val contextUri: String?, val positionMs: Long)

    /** Divide o som com os outros apps, inclusive com o player local, que perde a vez quando este começa. */
    private inner class Focus : AudioManager.OnAudioFocusChangeListener {
        private val manager = context.getSystemService(AudioManager::class.java)
        private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            )
            .setOnAudioFocusChangeListener(this)
            .build()
        private var held = false
        private var returnAfterCall = false
        private var watching = false

        /** Tirar o fone pausa, em vez de continuar no alto-falante. */
        private val unplugged = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = pause()
        }

        fun request(): Boolean {
            returnAfterCall = false
            if (!held) held = manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            return held
        }

        fun abandon() {
            returnAfterCall = false
            if (held) manager.abandonAudioFocusRequest(request)
            held = false
        }

        fun watchHeadphones(playing: Boolean) {
            if (playing == watching) return
            watching = playing
            if (playing) context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            else context.unregisterReceiver(unplugged)
        }

        override fun onAudioFocusChange(change: Int) {
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    held = false
                    if (state.value.isPlaying) hold()
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (state.value.isPlaying) {
                    hold()
                    returnAfterCall = true
                }
                AudioManager.AUDIOFOCUS_GAIN -> if (returnAfterCall) {
                    returnAfterCall = false
                    start()
                }
            }
        }
    }

    private inner class SessionPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        // Player tem funções com os mesmos nomes: sem dizer de quem são, elas chamariam a si mesmas.
        private val controller = this@SoloistPlayerController

        fun refresh() = invalidateState()

        override fun getState(): State {
            val now = controller.state.value
            val items = now.queue.entries.map { entry ->
                val track = entry.track
                MediaItemData.Builder(entry.id)
                    .setMediaItem(
                        MediaItem.Builder().setMediaId(track.uri).setMediaMetadata(
                            MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).setAlbumTitle(track.album)
                                .setArtworkUri(track.coverUrl?.let(Uri::parse)).setIsPlayable(true).setIsBrowsable(false).build(),
                        ).build(),
                    )
                    .setDurationUs(if (track.durationMs > 0) track.durationMs * 1000 else C.TIME_UNSET)
                    .setIsSeekable(true)
                    .build()
            }
            return State.Builder()
                .setAvailableCommands(COMMANDS)
                .setPlaylist(items)
                .setCurrentMediaItemIndex(if (items.isEmpty()) C.INDEX_UNSET else 0)
                .setPlaybackState(if (items.isEmpty() || released) STATE_IDLE else STATE_READY)
                .setPlayWhenReady(now.isPlaying, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setContentPositionMs(controller.positionMs)
                .setRepeatMode(
                    when (now.repeat) {
                        RepeatMode.OFF -> REPEAT_MODE_OFF
                        RepeatMode.ALL -> REPEAT_MODE_ALL
                        RepeatMode.ONE -> REPEAT_MODE_ONE
                    },
                )
                .build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean) = done { if (playWhenReady) controller.start() else controller.pause() }
        override fun handlePrepare() = done { }
        override fun handleStop() = done { controller.pause() }
        override fun handleRelease() = done { }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = done {
            when (seekCommand) {
                COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> controller.next()
                COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> controller.previous()
                else -> controller.seekTo(if (positionMs == C.TIME_UNSET) 0 else positionMs)
            }
        }

        private inline fun done(action: () -> Unit): ListenableFuture<*> {
            action()
            return Futures.immediateVoidFuture()
        }
    }

    private companion object {
        const val MAX_URIS = 50
        const val DEVICE_ATTEMPTS = 6
        const val CONNECT_MS = 25_000L
        const val CONFIRM_MS = 15_000L
        const val RESTART_AFTER_MS = 3_000L
        const val IDLE_MS = 5 * 60_000L
        const val FRIENDS_FAILED = "O Spotify não mostrou a atividade dos amigos agora."
        const val QUEUE_DELAY_MS = 1_500L

        /** Renovado a cada evento. O limite só protege a bateria se algo travar. */
        const val WAKE_LIMIT_MS = 30 * 60_000L

        val COMMANDS: Player.Commands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_RELEASE,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA,
        ).build()
    }
}
