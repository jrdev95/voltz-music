package player.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Biscoito do Material 3 Expressive: um círculo com [waves] ondas de altura [depth]. */
data class CookieShape(val waves: Int, val depth: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Generic(polar(size, 0f) { 1 - depth + depth * cos(waves * it) })
}

private fun polar(size: Size, turn: Float, radius: (Float) -> Float) = Path().apply {
    val steps = 180
    for (i in 0 until steps) {
        val angle = i * 2 * PI.toFloat() / steps
        val r = radius(angle) / 2
        val x = size.width * (0.5f + r * cos(angle + turn))
        val y = size.height * (0.5f + r * sin(angle + turn))
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** As sete formas do indicador de espera do Material 3 Expressive, na ordem oficial. */
private val WAITING: List<(Float) -> Float> = listOf(
    { a -> 0.86f + 0.14f * cos(10 * a) },
    { a -> 0.92f + 0.08f * cos(9 * a) },
    { a -> 0.9f + 0.07f * cos(5 * a) },
    { a -> ellipse(a, 0.62f) },
    { a -> 0.88f + 0.12f * cos(8 * a) },
    { a -> 0.86f + 0.14f * cos(4 * a) },
    { a -> ellipse(a, 0.74f) },
)

private fun ellipse(angle: Float, ratio: Float) = ratio / kotlin.math.sqrt((ratio * cos(angle)).pow(2) + sin(angle).pow(2))

/** Espera curta, com o desenho de cada tema. */
@Composable
fun Waiting(modifier: Modifier = Modifier) {
    val look = look
    val time by rememberInfiniteTransition().animateFloat(
        0f, WAITING.size.toFloat(), infiniteRepeatable(tween(WAITING.size * 650, easing = LinearEasing), RepeatMode.Restart),
    )
    Canvas(modifier.size(48.dp).semantics { contentDescription = "Carregando" }) {
        when (look.theme) {
            AppTheme.MATERIAL -> {
                val step = time.toInt() % WAITING.size
                val t = time - time.toInt()
                // Mola: passa um pouco do ponto e volta.
                val bounce = 1 - cos(t * 4.5f * PI.toFloat()) * (1 - t).pow(3)
                val from = WAITING[step]
                val to = WAITING[(step + 1) % WAITING.size]
                val turn = (step + bounce) * PI.toFloat() / 2.5f + time * 0.6f
                drawPath(polar(size, turn) { (from(it) + (to(it) - from(it)) * bounce).coerceIn(0.3f, 1.1f) }, look.colors.accent)
            }
            AppTheme.NOTHING -> repeat(8) { i ->
                val lit = (time * 3).toInt() % 8 == i
                val side = size.width / 8
                drawRect(if (lit) look.colors.accent else look.colors.track, Offset(i * side, center.y - side / 2), Size(side * 0.72f, side * 0.72f))
            }
            AppTheme.HYPER -> {
                val stroke = Stroke(4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                val room = Size(size.width * 0.6f, size.height * 0.6f)
                val corner = Offset(size.width * 0.2f, size.height * 0.2f)
                drawArc(look.colors.track, 0f, 360f, false, corner, room, style = stroke)
                drawArc(look.colors.text, time * 540, 60 + 40 * abs(sin(time * PI.toFloat())), false, corner, room, style = stroke)
            }
        }
    }
}
