package player.core.domain

import kotlinx.coroutines.flow.StateFlow
import kotlin.random.Random

/** O que as telas podem pedir ao player, seja qual for o motor de áudio. Usar na thread principal. */
interface PlayerController {
    val state: StateFlow<PlayerState>

    /** Lido sob demanda: publicar a posição o tempo todo acordaria o processador à toa. */
    val positionMs: Long

    /** Troca a fila por [tracks] e toca a partir de [startIndex]. */
    fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean = state.value.shuffle)
    fun togglePlayback()
    fun next()

    /** Volta ao início da faixa ou, nos primeiros segundos, à faixa anterior. */
    fun previous()
    fun seekTo(positionMs: Long)
    fun skipTo(entryId: Long)
    fun setShuffle(enabled: Boolean)
    fun setRepeat(mode: RepeatMode)
    fun playNext(tracks: List<Track>)
    fun addToQueue(tracks: List<Track>)
    fun removeFromQueue(entryId: Long)
    fun moveInQueue(from: Int, to: Int)
    fun dismissError()
}

enum class RepeatMode { OFF, ALL, ONE }

enum class PlaybackSource { LOCAL, SPOTIFY }

data class PlayerState(
    val queue: PlayQueue = PlayQueue(),
    /** A música está tocando ou prestes a tocar. */
    val isPlaying: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    val error: String? = null,
    val source: PlaybackSource = PlaybackSource.LOCAL,
    /** A fila é a rádio da música com este nome. */
    val radioOf: String? = null,
    /** O outro aparelho em que o Spotify está tocando. Nulo quando o som sai deste. */
    val remoteDevice: String? = null,
) {
    /** O Spotify não deixa tirar nem reordenar músicas da fila. */
    val canEditQueue: Boolean get() = source == PlaybackSource.LOCAL

    val current: Track? get() = queue.current?.track
    val shuffle: Boolean get() = queue.shuffled
}

/** A mesma música pode estar duas vezes na fila, por isso cada lugar tem um [id]. */
data class QueueEntry(
    val id: Long,
    val track: Track,
    /** Lugar na ordem original, para desfazer o aleatório. */
    val order: Int,
)

/** Fila sempre na ordem em que vai tocar. O aleatório reorganiza a lista de verdade. */
data class PlayQueue(
    val entries: List<QueueEntry> = emptyList(),
    val index: Int = 0,
    val shuffled: Boolean = false,
) {
    val current: QueueEntry? get() = entries.getOrNull(index)

    fun shuffle(random: Random = Random): PlayQueue {
        val first = current ?: return copy(shuffled = true)
        return PlayQueue(listOf(first) + (entries - first).shuffled(random), 0, true)
    }

    fun unshuffle(): PlayQueue {
        val restored = entries.sortedBy { it.order }
        return PlayQueue(restored, restored.indexOf(current).coerceAtLeast(0), false)
    }

    /** Insere logo depois da música atual, também na ordem original. */
    fun insertNext(tracks: List<Track>): PlayQueue {
        val now = current ?: return append(tracks)
        val added = newEntries(tracks, now.order + 1)
        val shifted = entries.map { if (it.order > now.order) it.copy(order = it.order + added.size) else it }
        return copy(entries = shifted.take(index + 1) + added + shifted.drop(index + 1))
    }

    fun append(tracks: List<Track>) =
        copy(entries = entries + newEntries(tracks, (entries.maxOfOrNull { it.order } ?: -1) + 1))

    fun remove(entryId: Long): PlayQueue {
        val at = entries.indexOfFirst { it.id == entryId }
        if (at < 0) return this
        val left = entries.filterIndexed { i, _ -> i != at }
        val newIndex = if (at < index) index - 1 else index
        return copy(entries = left, index = newIndex.coerceIn(0, (left.size - 1).coerceAtLeast(0)))
    }

    fun move(from: Int, to: Int): PlayQueue {
        if (from !in entries.indices || to !in entries.indices || from == to) return this
        val playing = current
        val moved = entries.toMutableList().apply { add(to, removeAt(from)) }
        // Sem aleatório, a ordem que a pessoa montou passa a ser a original.
        val entries = if (shuffled) moved else moved.mapIndexed { i, entry -> entry.copy(order = i) }
        return copy(entries = entries, index = entries.indexOfFirst { it.id == playing?.id })
    }

    private fun newEntries(tracks: List<Track>, firstOrder: Int): List<QueueEntry> {
        val firstId = (entries.maxOfOrNull { it.id } ?: 0) + 1
        return tracks.mapIndexed { i, track -> QueueEntry(firstId + i, track, firstOrder + i) }
    }

    companion object {
        fun of(tracks: List<Track>, index: Int) =
            PlayQueue().append(tracks).copy(index = index.coerceIn(0, (tracks.size - 1).coerceAtLeast(0)))
    }
}

/** Guarda a fila para continuar de onde parou. */
interface QueueStore {
    suspend fun save(queue: PlayQueue, positionMs: Long, repeat: RepeatMode)

    /** Mais leve que [save]: só o ponto em que a música está. */
    suspend fun savePosition(index: Int, positionMs: Long)
    suspend fun load(): SavedQueue?
}

data class SavedQueue(val queue: PlayQueue, val positionMs: Long, val repeat: RepeatMode)
