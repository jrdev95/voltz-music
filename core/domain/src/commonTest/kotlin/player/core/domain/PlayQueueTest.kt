package player.core.domain

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlayQueueTest {
    private val queue = PlayQueue.of((1L..6L).map(::track), 2)

    private fun PlayQueue.ids() = entries.map { it.track.id }

    @Test
    fun shuffleKeepsCurrentFirstAndLosesNothing() {
        val shuffled = queue.shuffle(Random(1))
        assertEquals(3, shuffled.current?.track?.id)
        assertEquals(0, shuffled.index)
        assertEquals((1L..6L).toSet(), shuffled.ids().toSet())
        assertEquals(6, shuffled.entries.size)
    }

    @Test
    fun unshuffleRestoresOrderAndCurrent() {
        val playingOther = queue.shuffle(Random(1)).copy(index = 4)
        val restored = playingOther.unshuffle()
        assertEquals((1L..6L).toList(), restored.ids())
        assertEquals(playingOther.current, restored.current)
    }

    @Test
    fun insertNextWhileShuffledStaysAfterCurrentWhenRestored() {
        val changed = queue.shuffle(Random(1)).insertNext(listOf(track(10), track(11)))
        assertEquals(listOf(3L, 10L, 11L), changed.ids().take(3))
        assertEquals(listOf(1L, 2L, 3L, 10L, 11L, 4L, 5L, 6L), changed.unshuffle().ids())
    }

    @Test
    fun sameTrackTwiceHasDistinctEntries() {
        val changed = queue.append(listOf(track(1)))
        assertEquals(7, changed.entries.map { it.id }.toSet().size)
        assertEquals(listOf(2L, 3L, 4L, 5L, 6L, 1L), changed.remove(changed.entries[0].id).ids())
    }

    @Test
    fun removeKeepsPlayingTheSameTrack() {
        assertEquals(3, queue.remove(queue.entries[0].id).current?.track?.id)
        assertEquals(3, queue.remove(queue.entries[5].id).current?.track?.id)
        // Removida a atual, a próxima assume o lugar; no fim, a anterior.
        assertEquals(4, queue.remove(queue.entries[2].id).current?.track?.id)
        val last = queue.copy(index = 5)
        assertEquals(5, last.remove(last.entries[5].id).current?.track?.id)
        assertTrue(PlayQueue.of(listOf(track(1)), 0).let { it.remove(it.entries[0].id) }.entries.isEmpty())
    }

    @Test
    fun moveKeepsCurrentAndBecomesTheOriginalOrder() {
        val moved = queue.move(0, 4)
        assertEquals(listOf(2L, 3L, 4L, 5L, 1L, 6L), moved.ids())
        assertEquals(3, moved.current?.track?.id)
        assertEquals(moved.ids(), moved.shuffle(Random(2)).unshuffle().ids())
    }

    @Test
    fun emptyQueueAcceptsEverything() {
        assertEquals(null, PlayQueue().shuffle().unshuffle().current)
        assertEquals(1, PlayQueue().insertNext(listOf(track(1))).current?.track?.id)
    }
}
