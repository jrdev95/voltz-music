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
import player.core.domain.CreditGroup
import player.core.domain.Lyrics
import player.core.domain.PlayQueue
import player.core.domain.PlaybackSource
import player.core.domain.PlayerState
import player.core.domain.QueueEntry
import player.core.domain.RepeatMode
import player.core.domain.SpotifyCollection
import player.core.domain.SpotifyDevice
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

    /** Perguntas ao librespot, pelo número de cada uma. */
    private val questions = HashMap<Int, CompletableDeferred<JSONObject>>()
    private var lastQuestion = 0

    /** Onde o Spotify toca quando não é aqui. Os botões passam a comandar esse aparelho pela Web API. */
    private var remote: SpotifyDevice? = null
    private var radioOf: String? = null

    /** O último aleatório e a última repetição que a pessoa escolheu. */
    private var chosenShuffle = false
    private var chosenRepeat = RepeatMode.OFF

    /** O último estado contado pelo motor deste aparelho, mesmo com o som em outro. */
    private var playingHere = false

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
        // As anteriores à escolhida também: o aleatório e a repetição valem para a lista toda.
        val from = startIndex.coerceAtMost((tracks.size - MAX_URIS).coerceAtLeast(0))
        val uris = tracks.drop(from).take(MAX_URIS).map { it.uri }
        begin(first, shuffle) { playOnline(JSONObject().put("uris", JSONArray(uris)).put("offset", JSONObject().put("uri", first.uri))) }
    }

    override fun playCollection(collection: SpotifyCollection, first: Track?, shuffle: Boolean) = begin(first, shuffle) {
        val request = JSONObject().put("context_uri", collection.uri)
        if (first != null) playOnline(request.put("offset", JSONObject().put("uri", first.uri)))
        else if (remote != null) playOnline(request)
        else if (!soloist.load(request)) soloist.send("play", "uri" to collection.uri)
    }

    override fun playRadio(first: Track) {
        val again = playback.value.track?.uri == first.uri
        begin(first, shuffle = false, radio = true) {
            val next = station(first).ifEmpty { api.similar(first).map { it.uri } }
            val request = JSONObject().put("uris", JSONArray((listOf(first.uri) + next).distinct().take(MAX_URIS)))
            playOnline(if (again) request.put("position_ms", positionMs) else request)
        }
    }

    /** A rádio que o próprio Spotify monta. Vazia se o motor não a alcança. */
    private suspend fun station(first: Track): List<String> {
        if (!soloist.canAnswer || !soloist.isRunning) return emptyList()
        val uris = try { ask("radio", first)?.optJSONArray("uris") } catch (_: SpotifyException) { null } ?: return emptyList()
        return (0 until uris.length()).map(uris::optString).filter { it.startsWith("spotify:track:") }
    }

    /** Pergunta ao librespot algo que só os apps do Spotify leem. Nulo se o Spotify não tem a resposta. */
    private suspend fun ask(about: String, track: Track): JSONObject? {
        val id = ++lastQuestion
        val answer = CompletableDeferred<JSONObject>()
        questions[id] = answer
        try {
            if (!soloist.send("ask", "id" to id, "about" to about, "uri" to track.uri)) throw SpotifyException(NO_ANSWER)
            val event = withTimeout(ANSWER_MS) { answer.await() }
            if (event.optBoolean("failed")) throw SpotifyException(NO_ANSWER)
            return event.optJSONObject("value")
        } catch (_: TimeoutCancellationException) {
            throw SpotifyException(NO_ANSWER)
        } finally {
            questions -= id
        }
    }

    /** Liga o motor se preciso, sem deixá-lo desligar no meio da pergunta. */
    private suspend fun <T> awake(read: suspend () -> T): T {
        idle?.cancel()
        idle = null
        try {
            connect()
            return read()
        } finally {
            publish()
        }
    }

    override suspend fun lyrics(track: Track): Lyrics? = awake { ask("lyrics", track)?.toLyrics() }

    override suspend fun credits(track: Track): List<CreditGroup> = awake { ask("credits", track)?.toCredits().orEmpty() }

    // ---- Outro aparelho ----

    override suspend fun moveTo(device: SpotifyDevice) {
        val playing = state.value.isPlaying
        if (device.name == soloist.deviceName) return comeBack(playing)
        starting?.cancel()
        api.transfer(device.id, playing)
        focus.abandon()
        playingHere = playback.value.isPlaying && remote == null
        remote = device
        wanted = null
        wantedTrack = null
        publish()
        delay(SETTLE_MS)
        refreshRemote()
    }

    private suspend fun comeBack(playing: Boolean) {
        connect()
        soloist.send("activate")
        for (attempt in 1..DEVICE_ATTEMPTS) {
            val here = api.deviceId(soloist.deviceName)
            if (here != null) {
                if (playing && !focus.request()) throw SpotifyException("Outro app está usando o som.")
                if (playing) keepAlive()
                val away = remote
                remote = null
                try {
                    api.transfer(here, playing)
                } catch (e: SpotifyException) {
                    remote = away
                    throw e
                }
                return publish()
            }
            delay(1_000)
        }
        throw SpotifyException(NOT_LISTED)
    }

    override suspend fun refreshRemote() {
        if (remote == null) return
        val now = try { api.playing() } catch (_: SpotifyException) { return }
        // Enquanto a resposta vinha, o som pode ter voltado para cá.
        if (remote == null) return
        val device = now?.optJSONObject("device")?.toDevice()
        when {
            // Voltou para cá pelo app do Spotify.
            device?.name == soloist.deviceName -> {
                remote = null
                // O que o motor contou enquanto o som estava fora foi ignorado.
                soloist.send("get_queue")
            }
            // Nada tocando em lugar nenhum: o aparelho desligou.
            now == null -> {
                remote = null
                playback.value = playback.value.copy(status = "paused", speed = 0.0)
            }
            else -> {
                if (device != null) remote = device
                val playing = now.optBoolean("is_playing")
                val before = playback.value.track?.uri
                val track = now.optJSONObject("item")?.toTrack() ?: playback.value.track
                playback.value = playback.value.copy(
                    status = if (playing) "playing" else "paused", track = track, contextUri = now.optJSONObject("context")?.text("uri"),
                    anchorMs = now.optLong("progress_ms"), anchorAt = System.currentTimeMillis(), speed = if (playing) 1.0 else 0.0,
                    shuffle = now.optBoolean("shuffle_state"),
                    repeat = when (now.text("repeat_state")) { "track" -> RepeatMode.ONE; "context" -> RepeatMode.ALL; else -> RepeatMode.OFF },
                )
                if (wanted == playing) wanted = null
                if (before != track?.uri) readQueue(QUEUE_DELAY_MS)
            }
        }
        publish()
    }

    /** Manda um botão para o outro aparelho. Falso quando o som sai deste. */
    private fun away(method: String, path: String, vararg query: Pair<String, String>): Boolean {
        val device = remote ?: return false
        scope.launch {
            try {
                api.command(method, path, device.id, *query)
                delay(SETTLE_MS)
                refreshRemote()
                // Estes mudam as próximas sem mudar a música.
                if (remote != null && path in QUEUE_COMMANDS) readQueue(0)
            } catch (e: SpotifyException) {
                fail(e.message)
            }
        }
        return true
    }

    private fun begin(first: Track?, shuffle: Boolean?, radio: Boolean = false, action: suspend () -> Unit) {
        starting?.cancel()
        radioOf = first?.title.takeIf { radio }
        if (radio) playback.value = playback.value.copy(upcoming = emptyList())
        val before = playback.value
        // Repetindo, a rádio nunca seguiria adiante quando a lista acabasse.
        choose(shuffle ?: before.shuffle, if (radio) RepeatMode.OFF else before.repeat)
        error = null
        wantedTrack = first
        replacedUri = playback.value.track?.uri
        setWanted(true)
        if (remote == null && !focus.request()) return fail("Outro app está usando o som.")
        keepAlive()
        starting = scope.launch {
            try {
                if (remote == null) connect()
                if (remote == null || before.shuffle != chosenShuffle) sendShuffle()
                if (remote == null || before.repeat != chosenRepeat) sendRepeat()
                action()
                if (remote != null) {
                    delay(SETTLE_MS)
                    refreshRemote()
                }
                // O Soloist confirma por evento. Sem ele, o pedido se perdeu no caminho.
                withTimeout(CONFIRM_MS) { playback.first { it.isPlaying && (first == null || arrived(it.track)) } }
                wantedTrack = null
                // Antes de tocar, o motor pode ter ignorado o aleatório e a repetição.
                if (playback.value.shuffle != chosenShuffle) sendShuffle()
                if (playback.value.repeat != chosenRepeat) sendRepeat()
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
        remote?.let { return api.play(it.id, request) }
        if (soloist.load(request)) return
        soloist.send("activate")
        // Logo depois de ligar, o Spotify leva um instante para listar o aparelho.
        for (attempt in 1..DEVICE_ATTEMPTS) {
            val device = api.deviceId(soloist.deviceName)
            if (device != null) return api.play(device, request)
            delay(1_000)
        }
        throw SpotifyException(NOT_LISTED)
    }

    override fun togglePlayback() = if (state.value.isPlaying) pause() else start()

    private fun start() {
        val now = playback.value
        val again = resume
        when {
            remote != null -> {
                error = null
                setWanted(true)
                away("PUT", "play")
            }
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
        if (!away("PUT", "pause")) soloist.send("pause")
    }

    override fun next() { if (!away("POST", "next")) soloist.send("skip_next") }

    override fun previous() {
        if (positionMs > RESTART_AFTER_MS) seekTo(0) else if (!away("POST", "previous")) soloist.send("skip_prev")
    }

    override fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0)
        if (!away("PUT", "seek", "position_ms" to "$target") && !soloist.send("seek", "position_ms" to target)) return
        playback.value = playback.value.copy(anchorMs = target, anchorAt = System.currentTimeMillis())
        publish()
    }

    /** A fila do Spotify só anda para a frente, uma música por vez. */
    override fun skipTo(entryId: Long) {
        val steps = state.value.queue.entries.indexOfFirst { it.id == entryId }
        repeat(steps.coerceAtLeast(0)) { next() }
    }

    override fun setShuffle(enabled: Boolean) {
        choose(enabled, playback.value.repeat)
        publish()
        sendShuffle()
    }

    override fun setRepeat(mode: RepeatMode) {
        choose(playback.value.shuffle, mode)
        publish()
        sendRepeat()
    }

    /** O botão muda na hora. Com o motor desligado, a escolha vale quando ele ligar. */
    private fun choose(shuffle: Boolean, repeat: RepeatMode) {
        chosenShuffle = shuffle
        chosenRepeat = repeat
        playback.value = playback.value.copy(shuffle = shuffle, repeat = repeat)
    }

    private fun sendShuffle() {
        val enabled = chosenShuffle
        if (!away("PUT", "shuffle", "state" to "$enabled")) soloist.send("set_shuffle", "enabled" to enabled)
    }

    private fun sendRepeat() {
        val mode = chosenRepeat
        val name = when (mode) { RepeatMode.OFF -> "off"; RepeatMode.ALL -> "context"; RepeatMode.ONE -> "track" }
        if (away("PUT", "repeat", "state" to name)) return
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
        val sent = tracks.all { away("POST", "queue", "uri" to it.uri) || soloist.send("add_to_queue", "uri" to it.uri) }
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
        remote = null
        soloist.stop()
        publish()
    }

    // ---- O que chega do Soloist ----

    private fun received(event: JSONObject) {
        when (event.optString("type")) {
            "playback_failed" -> return refused(event.text("reason"))
            "queue_stale" -> return if (remote == null) readQueue(QUEUE_DELAY_MS) else Unit
            "answer" -> {
                questions[event.optInt("id")]?.complete(event)
                return
            }
            "friends" -> {
                val list = event.optJSONArray("friends")
                if (list != null) asked?.complete(readFriends(list, System.currentTimeMillis()))
                else asked?.completeExceptionally(SpotifyException(FRIENDS_FAILED))
                return
            }
        }
        val before = playback.value
        val now = before.after(event)
        if (remote != null) {
            // O motor daqui segue contando o próprio estado, parado. Só interessa se ele voltar a tocar.
            val here = now.status == "playing" || now.status == "buffering"
            if (event.optString("type") == "playback_state") {
                if (here && !playingHere) scope.launch { refreshRemote() }
                playingHere = here
            }
            playback.value = before.copy(loggedIn = now.loggedIn)
            if (now.loggedIn != before.loggedIn) now.loggedIn?.let(onLogin)
            return
        }
        playback.value = now
        // A fila do motor é a mais nova que existe.
        if (event.optString("type") == "queue_changed") queue?.cancel()
        // Uma lista escolhida em outro lugar encerra a rádio.
        if (event.optString("type") == "context_changed" && now.contextUri != null && now.contextUri != before.contextUri) radioOf = null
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

    /**
     * As próximas pela Web API: as de outro aparelho, ou as daqui se o motor não conseguiu descrevê-las.
     * O Spotify leva um instante para saber o que mudou, e vários avisos seguidos viram um pedido só.
     */
    private fun readQueue(waitMs: Long) {
        queue?.cancel()
        queue = scope.launch {
            delay(waitMs)
            val next = try { api.queue() } catch (_: SpotifyException) { return@launch }
            playback.value = playback.value.copy(upcoming = next.mapIndexed { i, track -> QueueEntry(stableId("$i ${track.uri}"), track, i + 1) })
            publish()
        }
    }

    /** A música pedida chegou, mesmo que o Spotify a tenha trocado por outra versão da mesma gravação. */
    private fun arrived(track: Track?) = track != null && (track.uri == wantedTrack?.uri || track.uri != replacedUri)

    private fun stopped(expired: Boolean) {
        questions.values.forEach { it.completeExceptionally(SpotifyException(NO_ANSWER)) }
        asked?.completeExceptionally(SpotifyException(FRIENDS_FAILED))
        // Com o som em outro aparelho, o motor daqui pode dormir.
        if (remote != null) {
            playback.value = playback.value.copy(loggedIn = null)
            return onStopped(expired)
        }
        val wasPlaying = state.value.isPlaying
        playback.value = SoloistPlayback(shuffle = playback.value.shuffle, repeat = playback.value.repeat)
        wanted = null
        wantedTrack = null
        queue?.cancel()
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
        mutableState.value = PlayerState(PlayQueue(entries, 0, now.shuffle), playing, now.repeat, error, PlaybackSource.SPOTIFY, radioOf.takeIf { current != null }, remote?.name)
        (sessionPlayer as SessionPlayer).refresh()

        val sounding = playing && remote == null
        focus.watchHeadphones(sounding)
        if (sounding) wake.acquire(WAKE_LIMIT_MS) else if (wake.isHeld) wake.release()
        if (sounding) {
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
        const val NO_ANSWER = "O Spotify não respondeu agora. Tente de novo."
        const val NOT_LISTED = "O Spotify ainda não enxerga este aparelho. Tente de novo."
        const val QUEUE_DELAY_MS = 1_500L
        val QUEUE_COMMANDS = setOf("shuffle", "repeat", "queue")
        const val ANSWER_MS = 12_000L

        /** O Spotify leva um instante para contar o que mudou em outro aparelho. */
        const val SETTLE_MS = 800L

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
