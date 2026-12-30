package player.core.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SwitchingPlayerTest {
    private class Fake(source: PlaybackSource) : PlayerController {
        override val state = MutableStateFlow(PlayerState(source = source))
        override val positionMs = 0L
        val queued = mutableListOf<Track>()
        override fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean) { state.value = state.value.copy(isPlaying = true) }
        override fun togglePlayback() { state.value = state.value.copy(isPlaying = !state.value.isPlaying) }
        override fun addToQueue(tracks: List<Track>) { queued += tracks }
        override fun playNext(tracks: List<Track>) { queued += tracks }
        override fun dismissError() { state.value = state.value.copy(error = null) }
        override fun next() = Unit
        override fun previous() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun skipTo(entryId: Long) = Unit
        override fun setShuffle(enabled: Boolean) = Unit
        override fun setRepeat(mode: RepeatMode) = Unit
        override fun removeFromQueue(entryId: Long) = Unit
        override fun moveInQueue(from: Int, to: Int) = Unit
    }

    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val local = Fake(PlaybackSource.LOCAL)
    private val spotify = Fake(PlaybackSource.SPOTIFY)
    private val player = SwitchingPlayer(local, spotify, scope)
    private val online = track(9).copy(uri = "spotify:track:9")

    @AfterTest
    fun close() = scope.cancel()

    @Test
    fun startingOneSourcePausesTheOther() {
        player.play(listOf(track(1)), 0)
        player.play(listOf(online), 0)
        assertFalse(local.state.value.isPlaying)
        assertTrue(spotify.state.value.isPlaying)
        assertEquals(PlaybackSource.SPOTIFY, player.state.value.source)
        // Pelo fone ou pela notificação, sem passar pelas telas.
        local.togglePlayback()
        assertFalse(spotify.state.value.isPlaying)
        assertEquals(PlaybackSource.LOCAL, player.state.value.source)
    }

    @Test
    fun queueingDoesNotSwitchSource() {
        player.play(listOf(track(1)), 0)
        player.addToQueue(listOf(online))
        assertEquals(listOf(online), spotify.queued)
        assertTrue(local.state.value.isPlaying)
        assertEquals(PlaybackSource.LOCAL, player.source.value)
    }

    @Test
    fun startingOneSourceClearsTheErrorOfTheOther() {
        spotify.state.value = spotify.state.value.copy(error = "falhou")
        player.play(listOf(track(1)), 0)
        assertEquals(null, player.state.value.error)
    }

    @Test
    fun errorOfTheIdleSourceIsShownAndDismissed() {
        player.play(listOf(track(1)), 0)
        spotify.state.value = spotify.state.value.copy(error = "falhou")
        assertEquals("falhou", player.state.value.error)
        assertTrue(player.state.value.isPlaying)
        player.dismissError()
        assertEquals(null, player.state.value.error)
    }
}
