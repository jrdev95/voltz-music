package player.platform.audio

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import player.core.domain.FileNotes
import player.core.domain.HistoryRepository
import player.core.domain.PlayQueue
import player.core.domain.PlayerController
import player.core.domain.PlayerState
import player.core.domain.QueueEntry
import player.core.domain.QueueStore
import player.core.domain.RepeatMode
import player.core.domain.Track

/**
 * Liga a nossa fila ao ExoPlayer. Pertence ao processo: a tela pode fechar enquanto a música toca.
 *
 * A lista do ExoPlayer é sempre igual a [queue], na mesma ordem. Por isso toda mudança passa por
 * aqui, e o aleatório do próprio ExoPlayer fica desligado. Usar só na thread principal, da qual
 * [scope] também precisa ser.
 */
@OptIn(UnstableApi::class)
class Media3PlayerController(
    private val context: Context,
    private val store: QueueStore,
    private val history: HistoryRepository,
    private val scope: CoroutineScope,
) : PlayerController {
    val engine = AudioEngine(context)
    private val player = engine.player

    private var queue = PlayQueue()
    private var error: String? = null

    /** Faixas seguidas que não tocaram. Evita girar para sempre em uma fila só de arquivos ruins. */
    private var failures = 0

    private val mutableState = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = mutableState.asStateFlow()
    override val positionMs: Long get() = player.currentPosition

    private val listening = ListeningCounter()
    private var periodicSave: Job? = null
    private val saveRequests = Channel<Unit>(Channel.CONFLATED)
    private var queueChanged = false

    private var service: ListenableFuture<MediaController>? = null

    /** Termina quando a fila da última vez já voltou para o player. */
    private val restoration: Job

    init {
        player.addListener(Events())
        restoration = scope.launch { restore() }
        scope.launch { for (request in saveRequests) save() }
    }

    override fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean) {
        if (tracks.isEmpty()) return
        val ordered = PlayQueue.of(tracks, startIndex)
        queue = if (shuffle) ordered.shuffle() else ordered
        failures = 0
        error = null
        player.setMediaItems(queue.entries.map { it.toMediaItem() }, queue.index, 0)
        start()
        queueChanged()
    }

    override fun togglePlayback() {
        if (Util.shouldShowPlayButton(player)) start() else player.pause()
    }

    private fun start() {
        if (player.mediaItemCount == 0) return
        keepAlive()
        failures = 0
        Util.handlePlayButtonAction(player)
    }

    override fun next() = player.seekToNext()
    override fun previous() = player.seekToPrevious()
    override fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    override fun skipTo(entryId: Long) {
        val index = queue.entries.indexOfFirst { it.id == entryId }
        if (index < 0) return
        player.seekTo(index, 0)
        start()
    }

    override fun setShuffle(enabled: Boolean) {
        if (enabled == queue.shuffled) return
        queue = if (enabled) queue.shuffle() else queue.unshuffle()
        // Troca tudo em volta da música atual, que continua tocando sem corte.
        player.removeMediaItems(player.currentMediaItemIndex + 1, player.mediaItemCount)
        player.removeMediaItems(0, player.currentMediaItemIndex)
        val items = queue.entries.map { it.toMediaItem() }
        player.addMediaItems(items.drop(queue.index + 1))
        player.addMediaItems(0, items.take(queue.index))
        queueChanged()
    }

    override fun setRepeat(mode: RepeatMode) {
        player.repeatMode = REPEAT_MODES.getValue(mode)
        queueChanged()
    }

    override fun playNext(tracks: List<Track>) = insert(queue.insertNext(tracks), tracks.size, queue.index + 1)

    override fun addToQueue(tracks: List<Track>) = insert(queue.append(tracks), tracks.size, queue.entries.size)

    private fun insert(changed: PlayQueue, count: Int, at: Int) {
        val index = at.coerceAtMost(queue.entries.size)
        queue = changed
        player.addMediaItems(index, queue.entries.subList(index, index + count).map { it.toMediaItem() })
        queueChanged()
    }

    override fun removeFromQueue(entryId: Long) {
        val index = queue.entries.indexOfFirst { it.id == entryId }
        if (index < 0) return
        queue = queue.remove(entryId)
        player.removeMediaItem(index)
        queueChanged()
    }

    override fun moveInQueue(from: Int, to: Int) {
        val moved = queue.move(from, to)
        if (moved === queue) return
        queue = moved
        player.moveMediaItem(from, to)
        queueChanged()
    }

    override fun dismissError() {
        error = null
        publish()
    }

    /** O que o arquivo que está tocando guarda. Nulo enquanto ele não foi aberto. */
    fun notes(): FileNotes? {
        val tracks = player.currentTracks.groups.takeIf { it.isNotEmpty() } ?: return null
        return readNotes(tracks.flatMap { group -> (0 until group.length).mapNotNull { group.getTrackFormat(it).metadata } })
    }

    /** Fila para o Android recomeçar a música quando o app estava fechado. Nulo se não há nada salvo. */
    internal suspend fun resumableItems(): List<MediaItem>? {
        restoration.join()
        return queue.entries.map { it.toMediaItem() }.ifEmpty { null }
    }

    /** O serviço mantém o app vivo com a tela apagada e publica os controles. Só existe quando há o que tocar. */
    fun keepAlive() {
        if (service != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        service = MediaController.Builder(context, token).buildAsync()
    }

    /** Solta o serviço e os recursos de áudio. A fila e a posição ficam. */
    fun releaseService() {
        service?.let(MediaController::releaseFuture)
        service = null
        player.stop()
    }

    private suspend fun restore() {
        val saved = store.load() ?: return
        // A pessoa pode ter escolhido outra música enquanto o banco abria.
        if (queue.entries.isNotEmpty()) return
        queue = saved.queue
        player.repeatMode = REPEAT_MODES.getValue(saved.repeat)
        player.setMediaItems(queue.entries.map { it.toMediaItem() }, queue.index, saved.positionMs)
        publish()
    }

    private fun queueChanged() {
        queueChanged = true
        saveRequests.trySend(Unit)
        publish()
    }

    private suspend fun save() {
        val whole = queueChanged
        queueChanged = false
        val index = player.currentMediaItemIndex
        try {
            if (whole) store.save(queue.copy(index = index), player.currentPosition, state.value.repeat)
            else store.savePosition(index, player.currentPosition)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Não foi possível salvar a fila", e)
        }
    }

    private fun publish() {
        if (queue.entries.isNotEmpty()) queue = queue.copy(index = player.currentMediaItemIndex)
        mutableState.value = PlayerState(
            queue = queue,
            isPlaying = !Util.shouldShowPlayButton(player),
            repeat = REPEAT_MODES.entries.first { it.value == player.repeatMode }.key,
            error = error,
        )
    }

    /** Pula a faixa que não toca. Para depois de tentar a fila inteira. */
    private fun skipBroken(reason: String) {
        error = "Não foi possível tocar \"${queue.current?.track?.title.orEmpty()}\". $reason"
        failures++
        if (failures < queue.entries.size && player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.prepare()
        } else {
            player.pause()
            player.stop()
        }
        publish()
    }

    private inner class Events : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                )
            ) saveRequests.trySend(Unit)
            publish()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (player.currentMediaItemIndex in queue.entries.indices) {
                queue = queue.copy(index = player.currentMediaItemIndex)
            }
            listening.start(queue.current?.track.takeIf { mediaItem != null })
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) failures = 0
            listening.playing(isPlaying)
            periodicSave?.cancel()
            // Se o Android encerrar o app de surpresa, perde no máximo este intervalo.
            periodicSave = if (!isPlaying) null else scope.launch {
                while (true) {
                    delay(SAVE_INTERVAL_MS)
                    saveRequests.trySend(Unit)
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) = skipBroken(
            when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "O arquivo não está mais no aparelho."
                PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "O app não tem permissão para ler o arquivo."
                else -> "O arquivo está danificado ou o formato não é aceito."
            },
        )

        /** Sem decodificador, o ExoPlayer não dá erro: ele passa a música inteira em silêncio. */
        override fun onTracksChanged(tracks: Tracks) {
            if (!tracks.isEmpty && !tracks.isTypeSelected(C.TRACK_TYPE_AUDIO)) {
                skipBroken("Este aparelho não decodifica o formato.")
            }
        }
    }

    /** Conta a música como ouvida depois de 30 segundos de som, ou de metade dela se for curta. */
    private inner class ListeningCounter {
        private var track: Track? = null
        private var leftMs = 0L
        private var playingSince = 0L
        private var timer: Job? = null

        fun start(track: Track?) {
            timer?.cancel()
            this.track = track
            leftMs = track?.let { if (it.durationMs > 0) minOf(LISTENED_MS, it.durationMs / 2) else LISTENED_MS } ?: 0
            if (player.isPlaying) playing(true)
        }

        fun playing(isPlaying: Boolean) {
            if (timer?.isActive == true) {
                timer?.cancel()
                leftMs -= SystemClock.elapsedRealtime() - playingSince
            }
            val track = track ?: return
            if (!isPlaying) return
            playingSince = SystemClock.elapsedRealtime()
            timer = scope.launch {
                delay(leftMs)
                this@ListeningCounter.track = null
                history.record(track.id)
            }
        }
    }

    private companion object {
        const val TAG = "Player"
        const val SAVE_INTERVAL_MS = 15_000L
        const val LISTENED_MS = 30_000L

        val REPEAT_MODES = mapOf(
            RepeatMode.OFF to Player.REPEAT_MODE_OFF,
            RepeatMode.ALL to Player.REPEAT_MODE_ALL,
            RepeatMode.ONE to Player.REPEAT_MODE_ONE,
        )
    }
}

/** A capa vem do próprio arquivo da música, pelo [ArtworkBitmapLoader]. */
private fun QueueEntry.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id.toString())
    .setUri(track.uri)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setArtworkUri(Uri.parse(track.uri))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build(),
    )
    .build()
