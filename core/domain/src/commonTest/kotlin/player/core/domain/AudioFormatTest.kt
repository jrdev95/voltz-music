package player.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class AudioFormatTest {
    @Test
    fun showsBitDepthAndRate() {
        assertEquals("FLAC 24/96", AudioFormat("FLAC", 96_000, 24).summary)
        assertEquals("FLAC 16/44,1", AudioFormat("FLAC", 44_100, 16).summary)
        assertEquals("WAV 8/11,025", AudioFormat("WAV", 11_025, 8).summary)
    }

    @Test
    fun omitsWhatIsUnknown() {
        assertEquals("MP3 48 kHz", AudioFormat("MP3", 48_000).summary)
        assertEquals("AAC", AudioFormat("AAC").summary)
    }
}
