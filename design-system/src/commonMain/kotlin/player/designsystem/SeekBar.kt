@file:OptIn(ExperimentalMaterial3Api::class)

package player.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A posição na música, de 0 a 1. HyperOS: linha com gota de vidro. Nothing: colunas de blocos.
 * Material: onda que corre enquanto a música toca. [seed] dá um desenho próprio a cada música no
 * Nothing; ele é decorativo, não o som medido.
 */
@Composable
fun SeekBar(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit, playing: Boolean, seed: Long, modifier: Modifier = Modifier) {
    val look = look
    val phase = wavePhase(playing && look.theme == AppTheme.MATERIAL && !look.lite)
    val swing by animateFloatAsState(if (playing && !look.lite) 1f else 0f, tween(400))
    Slider(
        value = value,
        onValueChange = onChange,
        onValueChangeFinished = onDone,
        modifier = modifier,
        thumb = {
            when (look.theme) {
                AppTheme.HYPER -> Box(Modifier.size(34.dp, 24.dp).shadow(4.dp, RoundedCornerShape(12.dp)).background(Color.White, RoundedCornerShape(12.dp)))
                AppTheme.NOTHING -> Spacer(Modifier.size(1.dp, 60.dp))
                AppTheme.MATERIAL -> Box(Modifier.size(5.dp, 32.dp).background(look.colors.accent, CircleShape))
            }
        },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(if (look.theme == AppTheme.NOTHING) 60.dp else 32.dp)) {
                val at = state.value
                when (look.theme) {
                    AppTheme.HYPER -> {
                        val thick = 8.dp.toPx()
                        val top = Offset(0f, center.y - thick / 2)
                        drawRoundRect(look.colors.track, top, Size(size.width, thick), CornerRadius(thick / 2))
                        drawRoundRect(look.colors.text, top, Size(size.width * at, thick), CornerRadius(thick / 2))
                    }
                    AppTheme.NOTHING -> blocks(at, 61, 10, seed, look.colors)
                    AppTheme.MATERIAL -> wave(at, phase.value, swing, look.colors)
                }
            }
        },
    )
}

@Composable
private fun wavePhase(running: Boolean): State<Float> =
    if (running) rememberInfiniteTransition().animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(1600, easing = LinearEasing)))
    else remember { mutableFloatStateOf(0f) }

private fun DrawScope.wave(at: Float, phase: Float, swing: Float, colors: LookColors) {
    val thick = 7.dp.toPx()
    val edge = size.width * at
    val gap = 10.dp.toPx()
    val end = edge - gap
    if (end > thick / 2) {
        val height = 4.dp.toPx() * swing
        val length = 40.dp.toPx()
        val path = Path()
        var x = thick / 2
        path.moveTo(x, center.y + height * sin(x / length * 2 * PI.toFloat() - phase))
        while (x < end) {
            x = minOf(x + 3f, end)
            path.lineTo(x, center.y + height * sin(x / length * 2 * PI.toFloat() - phase))
        }
        drawPath(path, colors.accent, style = Stroke(thick, cap = StrokeCap.Round))
    }
    val rest = edge + gap + thick / 2
    if (rest < size.width - thick / 2) {
        drawLine(colors.track, Offset(rest, center.y), Offset(size.width - thick / 2, center.y), thick, StrokeCap.Round)
        drawCircle(colors.accent, 2.dp.toPx(), Offset(size.width - thick / 2, center.y))
    }
}

/** A versão pequena do desenho do Nothing, para o mini player. */
@Composable
fun MiniBlocks(value: () -> Float, seed: Long, modifier: Modifier = Modifier) {
    val colors = look.colors
    Canvas(modifier) { blocks(value(), 58, 4, seed, colors) }
}

private val SHAPE = floatArrayOf(.25f, .45f, .5f, .55f, .9f, .95f, .5f, .55f, .6f, .95f, 1f, .7f, .35f, .15f)

private fun DrawScope.blocks(at: Float, columns: Int, rows: Int, seed: Long, colors: LookColors) {
    val wide = size.width / columns
    val tall = size.height / rows
    val gap = 1.6.dp.toPx()
    repeat(columns) { i ->
        val t = i / (columns - 1f) * (SHAPE.size - 1)
        val k = t.toInt().coerceAtMost(SHAPE.size - 2)
        val curve = SHAPE[k] + (SHAPE[k + 1] - SHAPE[k]) * (t - k)
        val noise = abs(sin((i + 1) * 12.9898 + (seed % 997) * 0.731) * 43758.5453) % 1
        val height = max(1, (rows * curve * (0.5 + 0.5 * noise)).roundToInt())
        val color = if (i / columns.toFloat() < at) colors.accent else colors.track
        repeat(height) { j -> drawRect(color, Offset(i * wide, size.height - (j + 1) * tall), Size(wide - gap, tall - gap)) }
    }
}
