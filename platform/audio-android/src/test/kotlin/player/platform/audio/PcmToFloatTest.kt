package player.platform.audio

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmToFloatTest {
    @Test
    fun every24BitValueSurvivesTheRoundTrip() {
        val values = IntArray(1 shl 16) { -(1 shl 23) + it * 256 + it % 256 }
        val buffer = ByteBuffer.allocate(values.size * 3)
        values.forEach { buffer.put(it.toByte()).put((it shr 8).toByte()).put((it shr 16).toByte()) }
        buffer.flip()
        val floats = FloatArray(values.size)
        PcmToFloat.convert(buffer, C.ENCODING_PCM_24BIT, floats, values.size)
        values.forEachIndexed { i, value -> assertEquals(value, (floats[i] * 8388608f).toInt()) }
        assertEquals("a posição não pode andar", 0, buffer.position())
    }

    @Test
    fun byteOrdersAgree() {
        val little = ByteBuffer.wrap(byteArrayOf(0x56, 0x34, 0x12, 0x56, 0x34, 0x92.toByte()))
        val big = ByteBuffer.wrap(byteArrayOf(0x12, 0x34, 0x56, 0x92.toByte(), 0x34, 0x56))
        val a = FloatArray(2)
        val b = FloatArray(2)
        PcmToFloat.convert(little, C.ENCODING_PCM_24BIT, a, 2)
        PcmToFloat.convert(big, C.ENCODING_PCM_24BIT_BIG_ENDIAN, b, 2)
        assertEquals(0x123456 / 8388608f, a[0], 0f)
        assertEquals(a.toList(), b.toList())
    }

    @Test
    fun fullScale16BitIsMinusOne() {
        val buffer = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putShort(-32768).putShort(16384)
        buffer.flip()
        val floats = FloatArray(2)
        PcmToFloat.convert(buffer, C.ENCODING_PCM_16BIT, floats, 2)
        assertEquals(listOf(-1f, 0.5f), floats.toList())
    }
}
