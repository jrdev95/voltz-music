package player.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** A marca da opção escolhida. A ponta da frente chega antes da de trás, então ela estica no caminho. */
@Composable
internal fun rememberSlide(selected: Int): Slide {
    val theme = look.theme
    val slide = remember(theme) { Slide(selected) }
    LaunchedEffect(slide, selected) {
        val (front, back) = when (theme) {
            AppTheme.HYPER -> spring<Float>(0.95f, 260f, STEP) to spring<Float>(1f, 130f, STEP)
            AppTheme.NOTHING -> spring<Float>(1f, 620f, STEP) to spring<Float>(1f, 380f, STEP)
            AppTheme.MATERIAL -> spring<Float>(0.8f, 380f, STEP) to spring<Float>(0.86f, 200f, STEP)
        }
        slide.moveTo(selected, front, back)
    }
    return slide
}

private const val STEP = 0.001f

internal class Slide(start: Int) {
    private val front = Animatable(start.toFloat())
    private val back = Animatable(start.toFloat())
    val low get() = min(front.value, back.value)
    val high get() = max(front.value, back.value)

    /** Quanto a opção está aberta, de 0 a 1. A soma de todas é sempre 1. Ler só ao medir ou desenhar. */
    fun open(index: Int) = (1 - abs(front.value - index)).coerceIn(0f, 1f)

    suspend fun moveTo(target: Int, frontSpec: SpringSpec<Float>, backSpec: SpringSpec<Float>) = kotlinx.coroutines.coroutineScope {
        launch { front.animateTo(target.toFloat(), frontSpec) }
        launch { back.animateTo(target.toFloat(), backSpec) }
    }
}

/** Como as opções dividem a largura. */
internal sealed interface Widths {
    data object Equal : Widths
    /** Cada uma do tamanho do próprio nome. */
    data object Natural : Widths
    /** A aberta fica com [open], e as outras dividem o resto. */
    class Opening(val open: Dp) : Widths
}

/** Opções lado a lado, com [mark] atrás da escolhida. Mover a marca não refaz as opções, só mede e desenha. */
@Composable
internal fun SlidingRow(
    slide: Slide,
    widths: Widths,
    modifier: Modifier,
    gap: Dp = 0.dp,
    mark: DrawScope.(left: Float, right: Float) -> Unit,
    content: @Composable () -> Unit,
) {
    val edges = remember { Edges() }
    Layout(
        content,
        modifier.drawBehind {
            if (edges.left.isNotEmpty()) mark(edges.at(edges.left, slide.low), edges.at(edges.right, slide.high))
        },
    ) { options, room ->
        val space = gap.roundToPx()
        val height = room.maxHeight
        val total = room.maxWidth - space * (options.size - 1)
        val left = FloatArray(options.size)
        val right = FloatArray(options.size)
        var x = 0f
        val placed = options.mapIndexed { i, option ->
            val width = when (widths) {
                Widths.Equal -> total / options.size.toFloat()
                Widths.Natural -> option.maxIntrinsicWidth(height).toFloat()
                is Widths.Opening -> {
                    val big = min(widths.open.toPx(), total * 0.5f)
                    lerp((total - big) / (options.size - 1), big, slide.open(i))
                }
            }
            left[i] = x
            right[i] = x + width
            val whole = right[i].roundToInt() - left[i].roundToInt()
            x += width + space
            option.measure(Constraints.fixed(whole.coerceAtLeast(0), height))
        }
        edges.left = left
        edges.right = right
        layout(if (widths == Widths.Natural) (x - space).roundToInt() else room.maxWidth, height) {
            placed.forEachIndexed { i, option -> option.place(left[i].roundToInt(), 0) }
        }
    }
}

private class Edges {
    var left = FloatArray(0)
    var right = FloatArray(0)

    fun at(edge: FloatArray, position: Float): Float {
        val p = position.coerceIn(0f, edge.lastIndex.toFloat())
        val i = p.toInt()
        return lerp(edge[i], edge[min(i + 1, edge.lastIndex)], p - i)
    }
}
