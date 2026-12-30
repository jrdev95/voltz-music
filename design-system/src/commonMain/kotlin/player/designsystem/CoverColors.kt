package player.designsystem

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Uma cor sem a claridade: [hue] em graus e [chroma], a força, no espaço OKLCH. */
data class Tone(val hue: Float, val chroma: Float) {
    /** A mesma cor com claridade [lightness], sem passar da força [most]. Sai igual em claridade para qualquer matiz. */
    fun at(lightness: Float, most: Float): Color = oklch(lightness, min(most, most * (chroma / FULL).coerceIn(0.12f, 1f)), hue)

    private companion object { const val FULL = 0.05f }
}

/** As três cores que mandam em uma capa: a mais viva, a segunda e uma de contraste. */
data class CoverColors(val first: Tone, val second: Tone, val third: Tone) {
    companion object {
        /** As dos desenhos aprovados: coral, azul-petróleo e amarelo. */
        val Default = CoverColors(Tone(40f, 0.15f), Tone(210f, 0.06f), Tone(92f, 0.15f))

        /** Pesado para a thread principal. */
        fun from(image: ImageBitmap): CoverColors = fromPixels(shrink(image, 40).let { small ->
            IntArray(small.width * small.height).also { small.readPixels(it) }
        })

        internal fun fromPixels(argb: IntArray): CoverColors {
            val weight = FloatArray(BINS)
            val a = FloatArray(BINS)
            val b = FloatArray(BINS)
            argb.forEach { pixel ->
                val lab = oklab(pixel)
                val chroma = hypot(lab[1], lab[2])
                // Cinza, quase preto e quase branco não dizem cor nenhuma.
                if (chroma < 0.03f || lab[0] < 0.18f || lab[0] > 0.97f) return@forEach
                val bin = (hue(lab[1], lab[2]) / 360 * BINS).toInt() % BINS
                weight[bin] += chroma
                a[bin] += lab[1] * chroma
                b[bin] += lab[2] * chroma
            }
            fun tone(bin: Int) = Tone(hue(a[bin], b[bin]), hypot(a[bin], b[bin]) / weight[bin])
            val order = weight.indices.sortedByDescending { weight[it] }
            // Uma capa em preto e branco dá um tema sem cor.
            if (weight[order[0]] < argb.size * 0.0006f) return CoverColors(Tone(250f, 0f), Tone(250f, 0f), Tone(250f, 0f))
            val chosen = mutableListOf(tone(order[0]))
            for (bin in order.drop(1)) {
                if (weight[bin] < weight[order[0]] * 0.04f || chosen.size == 3) break
                val next = tone(bin)
                if (chosen.all { distance(it.hue, next.hue) > 40 }) chosen += next
            }
            // A mais viva é a principal, mesmo quando ocupa menos espaço.
            val main = chosen.take(2).maxBy { it.chroma }
            val others = chosen - main
            return CoverColors(
                main,
                others.getOrNull(0) ?: main,
                others.getOrNull(1) ?: Tone((main.hue + 52) % 360, main.chroma),
            )
        }

        private const val BINS = 24
    }
}

/** Uma cópia pequena da imagem. Esticada de volta, serve de desfoque sem custo por quadro. */
fun shrink(image: ImageBitmap, side: Int): ImageBitmap {
    val small = ImageBitmap(side, side)
    Canvas(small).drawImageRect(
        image, IntOffset.Zero, IntSize(image.width, image.height), IntOffset.Zero, IntSize(side, side),
        Paint().apply { filterQuality = FilterQuality.Medium },
    )
    return small
}

/** A capa tão desfocada que só restam as cores no lugar. Pequena: quem usa a estica. */
fun soften(image: ImageBitmap): ImageBitmap {
    // Encolher e esticar aos poucos desfoca sem deixar a grade dos pontos aparecer.
    var soft = shrink(image, 6)
    for (side in listOf(12, 24, 48, 96)) soft = shrink(soft, side)
    return soft
}

private fun distance(a: Float, b: Float) = abs(a - b).let { min(it, 360 - it) }

private fun hue(a: Float, b: Float) = ((atan2(b, a) * 180 / PI).toFloat() + 360) % 360

private fun oklab(argb: Int): FloatArray {
    fun linear(shift: Int): Float {
        val c = (argb shr shift and 0xFF) / 255f
        return if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    }
    val r = linear(16)
    val g = linear(8)
    val b = linear(0)
    val l = cbrt(0.41222147f * r + 0.53633254f * g + 0.06144599f * b)
    val m = cbrt(0.2119035f * r + 0.6806995f * g + 0.10739696f * b)
    val s = cbrt(0.08830246f * r + 0.28171884f * g + 0.6299787f * b)
    return floatArrayOf(
        0.21045426f * l + 0.7936178f * m - 0.004072047f * s,
        1.9779985f * l - 2.4285922f * m + 0.4505937f * s,
        0.025904037f * l + 0.78277177f * m - 0.80867577f * s,
    )
}

/** Baixa a força até a cor caber na tela, sem mudar matiz nem claridade. */
internal fun oklch(lightness: Float, chroma: Float, hue: Float): Color {
    val angle = hue * PI.toFloat() / 180
    var c = chroma
    while (true) {
        val a = c * cos(angle)
        val b = c * sin(angle)
        val l = (lightness + 0.39633778f * a + 0.21580376f * b).pow3()
        val m = (lightness - 0.105561346f * a - 0.06385417f * b).pow3()
        val s = (lightness - 0.08948418f * a - 1.2914855f * b).pow3()
        val red = 4.0767417f * l - 3.3077116f * m + 0.23096993f * s
        val green = -1.268438f * l + 2.6097574f * m - 0.34131938f * s
        val blue = -0.0041960863f * l - 0.7034186f * m + 1.7076147f * s
        if (c < 0.002f || (red in FITS && green in FITS && blue in FITS)) return Color(encode(red), encode(green), encode(blue))
        c -= 0.004f
    }
}

private val FITS = -0.001f..1.001f

private fun Float.pow3() = this * this * this

private fun encode(linear: Float): Float {
    val c = linear.coerceIn(0f, 1f)
    return if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1 / 2.4f) - 0.055f
}
