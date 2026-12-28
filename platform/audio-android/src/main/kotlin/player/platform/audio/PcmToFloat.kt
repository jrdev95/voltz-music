package player.platform.audio

import androidx.media3.common.C
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Converte PCM intercalado em float sem perder os bits de arquivos de até 24 bits. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object PcmToFloat {
    fun bytesPerSample(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_8BIT -> 1
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 2
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 3
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 4
        C.ENCODING_PCM_DOUBLE -> 8
        else -> 0
    }

    fun isSupported(encoding: Int) = bytesPerSample(encoding) > 0

    /** Lê [count] amostras a partir da posição de [input], sem mover a posição. */
    fun convert(input: ByteBuffer, encoding: Int, output: FloatArray, count: Int) {
        val order = input.order()
        input.order(ByteOrder.LITTLE_ENDIAN)
        val p = input.position()
        when (encoding) {
            C.ENCODING_PCM_8BIT -> for (i in 0 until count) output[i] = ((input.get(p + i).toInt() and 0xFF) - 128) / 128f
            C.ENCODING_PCM_16BIT -> for (i in 0 until count) output[i] = input.getShort(p + i * 2) / 32768f
            C.ENCODING_PCM_16BIT_BIG_ENDIAN ->
                for (i in 0 until count) output[i] = java.lang.Short.reverseBytes(input.getShort(p + i * 2)) / 32768f
            C.ENCODING_PCM_24BIT -> for (i in 0 until count) {
                val at = p + i * 3
                output[i] = int24(input.get(at), input.get(at + 1), input.get(at + 2))
            }
            C.ENCODING_PCM_24BIT_BIG_ENDIAN -> for (i in 0 until count) {
                val at = p + i * 3
                output[i] = int24(input.get(at + 2), input.get(at + 1), input.get(at))
            }
            C.ENCODING_PCM_32BIT -> for (i in 0 until count) output[i] = input.getInt(p + i * 4) / 2147483648f
            C.ENCODING_PCM_32BIT_BIG_ENDIAN ->
                for (i in 0 until count) output[i] = Integer.reverseBytes(input.getInt(p + i * 4)) / 2147483648f
            C.ENCODING_PCM_FLOAT -> for (i in 0 until count) output[i] = input.getFloat(p + i * 4)
            C.ENCODING_PCM_DOUBLE -> for (i in 0 until count) output[i] = input.getDouble(p + i * 8).toFloat()
            else -> error("PCM não suportado: $encoding")
        }
        input.order(order)
    }

    private fun int24(low: Byte, middle: Byte, high: Byte): Float =
        ((high.toInt() shl 16) or ((middle.toInt() and 0xFF) shl 8) or (low.toInt() and 0xFF)) / 8388608f
}
