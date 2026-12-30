package player.platform.audio

import androidx.media3.common.Metadata
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileTagsTest {
    private fun frame(encoding: Int, end: ByteArray, text: ByteArray) = byteArrayOf(encoding.toByte()) + "por".toByteArray() + end + text

    @Test
    fun readsLyricsInEveryEncoding() {
        assertEquals("Olá\nmundo", readUnsynced(frame(3, byteArrayOf(0), "Olá\nmundo".toByteArray())))
        assertEquals("Olá", readUnsynced(frame(0, byteArrayOf(0), "Olá".toByteArray(Charsets.ISO_8859_1))))
        val mark = byteArrayOf(-1, -2)
        assertEquals("Olá", readUnsynced(frame(1, mark + byteArrayOf(0, 0), mark + "Olá".toByteArray(Charsets.UTF_16LE))))
        assertNull(readUnsynced(byteArrayOf(3, 1)))
        assertNull(readUnsynced(frame(3, byteArrayOf(0), byteArrayOf())))
    }

    @Test
    fun prefersTimedLyricsAndGroupsCredits() {
        val notes = readNotes(
            listOf(
                Metadata(BinaryFrame("USLT", frame(3, byteArrayOf(0), "sem tempo".toByteArray())), VorbisComment("LYRICS", "[00:01.00]com tempo")),
                Metadata(VorbisComment("COMPOSER", "Ana"), VorbisComment("composer", "Beto"), VorbisComment("ARTIST", "Banda"), VorbisComment("GENRE", "Rock")),
            ),
        )
        assertTrue(notes.lyrics!!.synced)
        assertEquals(listOf("Interpretada por" to listOf("Banda"), "Composta por" to listOf("Ana", "Beto")), notes.credits.map { it.role to it.people })
    }
}
