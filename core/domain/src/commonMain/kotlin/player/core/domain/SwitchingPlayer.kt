package player.core.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Um player só para as telas: manda na fonte que tocou por último e pausa a outra.
 *
 * As filas não se misturam. As regras do Spotify não permitem juntar as músicas dele com outras.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwitchingPlayer(
    private val local: PlayerController,
    private val spotify: PlayerController,
    scope: CoroutineScope,
) : PlayerController {
    private val mutableSource = MutableStateFlow(PlaybackSource.LOCAL)
    val source: StateFlow<PlaybackSource> = mutableSource.asStateFlow()

    private val active get() = of(source.value)

    // Um erro da fonte parada também aparece: a pessoa pode ter mexido na fila dela.
    override val state: StateFlow<PlayerState> = source.flatMapLatest { which ->
        combine(of(which).state, otherThan(which).state) { now, other -> if (now.error == null && other.error != null) now.copy(error = other.error) else now }
    }
        .stateIn(scope, SharingStarted.Eagerly, local.state.value)

    override val positionMs: Long get() = active.positionMs

    init {
        for (which in PlaybackSource.entries) scope.launch {
            // Pega também o que começa fora das telas: fone, notificação ou o app do Spotify.
            of(which).state.map { it.isPlaying }.distinctUntilChanged().filter { it }.collect { activate(which) }
        }
    }

    private fun of(source: PlaybackSource) = if (source == PlaybackSource.LOCAL) local else spotify

    private fun otherThan(source: PlaybackSource) = of(PlaybackSource.entries.first { it != source })

    private fun activate(source: PlaybackSource) {
        val other = otherThan(source)
        if (other.state.value.isPlaying) other.togglePlayback()
        // O erro da outra já não importa, a pessoa foi ouvir outra coisa.
        other.dismissError()
        mutableSource.value = source
    }

    override fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean) {
        val first = tracks.firstOrNull() ?: return
        activate(sourceOf(first))
        active.play(tracks, startIndex, shuffle)
    }

    override fun togglePlayback() = active.togglePlayback()
    override fun next() = active.next()
    override fun previous() = active.previous()
    override fun seekTo(positionMs: Long) = active.seekTo(positionMs)
    override fun skipTo(entryId: Long) = active.skipTo(entryId)
    override fun setShuffle(enabled: Boolean) = active.setShuffle(enabled)
    override fun setRepeat(mode: RepeatMode) = active.setRepeat(mode)
    override fun removeFromQueue(entryId: Long) = active.removeFromQueue(entryId)
    override fun moveInQueue(from: Int, to: Int) = active.moveInQueue(from, to)
    override fun dismissError() {
        local.dismissError()
        spotify.dismissError()
    }

    /** Entra na fila da fonte da música, mesmo que a outra esteja tocando. */
    override fun playNext(tracks: List<Track>) {
        tracks.firstOrNull()?.let { of(sourceOf(it)).playNext(tracks) }
    }

    override fun addToQueue(tracks: List<Track>) {
        tracks.firstOrNull()?.let { of(sourceOf(it)).addToQueue(tracks) }
    }

    private fun sourceOf(track: Track) = if (track.isSpotify) PlaybackSource.SPOTIFY else PlaybackSource.LOCAL
}
