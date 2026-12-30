package player.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class LyricsTest {
    @Test
    fun readsTimesInOrderEvenWhenALineRepeats() {
        val lyrics = Lyrics.parse("[ar:Banda]\n[00:12.50]Um\n[00:20.5][01:02]Refrão\n[00:30]<00:30.10>Do<00:31.00>is")!!
        assertEquals(listOf(12_500L to "Um", 20_500L to "Refrão", 30_000L to "Dois", 62_000L to "Refrão"), lyrics.lines.map { it.startMs!! to it.text })
        assertEquals(-1, lyrics.lineAt(5_000))
        assertEquals(1, lyrics.lineAt(20_500))
        assertEquals(3, lyrics.lineAt(500_000))
    }

    @Test
    fun plainTextKeepsTheVersesApart() {
        val lyrics = Lyrics.parse("\nUm\n\nDois\n")!!
        assertFalse(lyrics.synced)
        assertEquals(listOf("Um", "", "Dois"), lyrics.lines.map { it.text })
        assertNull(Lyrics.parse(" \n[ti:Só o título]\n"))
    }
}
