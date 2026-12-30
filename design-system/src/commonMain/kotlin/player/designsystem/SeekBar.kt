@file:OptIn(ExperimentalMaterial3Api::class)

package player.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A posição na música, de 0 a 1. HyperOS: linha fina com um ponto. Nothing: colunas de blocos.
 * Material: onda que corre enquanto a música toca. [seed] dá um desenho próprio a cada música no
 * Nothing; ele é decorativo, não o som medido.
 */
@Composable
fun SeekBar(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit, playing: Boolean, seed: Long, modifier: Modifier = Modifier) {
    val look = look
    val phase = wavePhase(playing && look.theme == AppTheme.MATERIAL && !look.lite)
    val swing by animateFloatAsState(if (playing && !look.lite) 1f else 0f, tween(400))
    val touch = remember { MutableInteractionSource() }
    val dragging by touch.collectIsDraggedAsState()
    val blocks = look.theme == AppTheme.NOTHING
    val beat = blocksPhase(playing && blocks && !look.lite)
    val glide = glide(value, still = dragging || !blocks)
    Slider(
        value = value,
        onValueChange = onChange,
        onValueChangeFinished = onDone,
        modifier = modifier,
        interactionSource = touch,
        thumb = {
            when (look.theme) {
                AppTheme.HYPER -> Box(Modifier.size(15.dp).background(look.colors.text, CircleShape))
                AppTheme.NOTHING -> Spacer(Modifier.size(1.dp, BLOCKS))
                AppTheme.MATERIAL -> Box(Modifier.size(4.dp, 26.dp).background(look.colors.accent, CircleShape))
            }
        },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(if (look.theme == AppTheme.NOTHING) BLOCKS else 26.dp)) {
                val at = state.value
                when (look.theme) {
                    AppTheme.HYPER -> {
                        val thick = 5.dp.toPx()
                        // O Slider recua a barra em meia bolinha: aqui ela volta a alinhar com os tempos.
                        val edge = 7.5.dp.toPx()
                        val top = Offset(-edge, center.y - thick / 2)
                        drawRoundRect(look.colors.track, top, Size(size.width + 2 * edge, thick), CornerRadius(thick / 2))
                        drawRoundRect(look.colors.text, top, Size(edge + size.width * at, thick), CornerRadius(thick / 2))
                    }
                    AppTheme.NOTHING -> blocks(glide.value, 61, 6, seed, look.colors, beat.value, swing)
                    AppTheme.MATERIAL -> wave(at, phase.value, swing, look.colors)
                }
            }
        },
    )
}

/** O tempo da música chega em saltos de um quarto de segundo. Aqui ele vira um movimento contínuo. */
@Composable
private fun glide(value: Float, still: Boolean): State<Float> =
    animateFloatAsState(value, if (still) snap() else tween(280, easing = LinearEasing), visibilityThreshold = 0.00001f)

@Composable
private fun blocksPhase(running: Boolean): State<Float> {
    // Ao pausar, o desenho desce de onde está, em vez de voltar ao começo do ciclo.
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        var last = 0L
        while (running) withFrameMillis { now ->
            if (last != 0L) phase.floatValue = (phase.floatValue + (now - last) / 2_600f * 2 * PI.toFloat()) % (2 * PI.toFloat())
            last = now
        }
    }
    return phase
}

@Composable
private fun wavePhase(running: Boolean): State<Float> =
    if (running) rememberInfiniteTransition().animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(1600, easing = LinearEasing)))
    else remember { mutableFloatStateOf(0f) }

private fun DrawScope.wave(at: Float, phase: Float, swing: Float, colors: LookColors) {
    val thick = 5.dp.toPx()
    val edge = size.width * at
    val gap = 10.dp.toPx()
    val end = edge - gap
    if (end > thick / 2) {
        val height = 3.dp.toPx() * swing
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
    val at = glide(value(), still = false)
    Canvas(modifier) { blocks(at.value, 58, 4, seed, colors) }
}

private val BLOCKS = 30.dp

private val SHAPE = floatArrayOf(.25f, .45f, .5f, .55f, .9f, .95f, .5f, .55f, .6f, .95f, 1f, .7f, .35f, .15f)

/** Quantas colunas acendem ao mesmo tempo, de baixo para cima, no ponto onde a música está. */
private const val FRONT = 3f

/** Até onde o ponto da música balança as colunas, para cada lado. */
private const val REACH = 9f

/** [phase] e [swing] dão o balanço em volta do ponto da música. Parado, [swing] é zero. */
private fun DrawScope.blocks(at: Float, columns: Int, rows: Int, seed: Long, colors: LookColors, phase: Float = 0f, swing: Float = 0f) {
    val wide = size.width / columns
    val tall = size.height / rows
    val block = Size(wide - 1.6.dp.toPx(), tall - 1.6.dp.toPx())
    val front = at * (columns + FRONT)
    repeat(columns) { i ->
        val t = i / (columns - 1f) * (SHAPE.size - 1)
        val k = t.toInt().coerceAtMost(SHAPE.size - 2)
        val curve = SHAPE[k] + (SHAPE[k + 1] - SHAPE[k]) * (t - k)
        val noise = abs(sin((i + 1) * 12.9898 + (seed % 997) * 0.731) * 43758.5453) % 1
        val still = max(1, (rows * curve * (0.5 + 0.5 * noise)).roundToInt())
        val away = (i - at * columns) / REACH
        val height = (still + 1.3f * swing * exp(-away * away) * sin(2 * phase - i * 0.55f)).coerceIn(1f, rows.toFloat())
        val lit = ((front - i) / FRONT).coerceIn(0f, 1f) * height
        repeat(ceil(height).toInt()) { j ->
            val color = lerp(colors.track, colors.accent, (lit - j).coerceIn(0f, 1f))
            // O bloco do topo aparece e some aos poucos.
            val shown = (height - j).coerceAtMost(1f)
            drawRect(color, Offset(i * wide, size.height - (j + 1) * tall), block, alpha = shown)
        }
    }
}
