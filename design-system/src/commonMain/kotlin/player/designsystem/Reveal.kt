package player.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** As transições aprovadas em `mockups/transicao-temas.html`, uma por tema de chegada. */
internal enum class Reveal(val millis: Int, val easing: Easing) {
    /** Um feixe de luz desce na diagonal. */
    BEAM(620, LinearEasing),

    /** Uma linha vermelha varre a tela, e o tema antigo se desfaz em pontos. */
    SCAN(860, CubicBezierEasing(0.35f, 0f, 0.3f, 1f)),

    /** Uma onda circular nasce no toque. */
    WAVE(760, CubicBezierEasing(0.3f, 0f, 0.25f, 1f)),
    FADE(320, CubicBezierEasing(0.2f, 0f, 0f, 1f));

    /** Desenha o que ainda resta da tela antiga, e o efeito da passagem. */
    fun draw(scope: DrawScope, old: ImageBitmap, p: Float, touch: Offset, colors: LookColors) = with(scope) {
        when (this@Reveal) {
            FADE -> drawImage(old, alpha = 1 - p)
            WAVE -> wave(old, p, if (touch.isSpecified) touch else center, colors)
            BEAM -> beam(old, p)
            SCAN -> scan(old, p)
        }
    }

    companion object {
        fun of(theme: AppTheme) = when (theme) {
            AppTheme.HYPER -> BEAM
            AppTheme.NOTHING -> SCAN
            AppTheme.MATERIAL -> WAVE
        }
    }
}

private fun DrawScope.wave(old: ImageBitmap, p: Float, from: Offset, colors: LookColors) {
    val far = hypot(max(from.x, size.width - from.x), max(from.y, size.height - from.y)) + 50.dp.toPx()
    val radius = far * p
    val swing = min(radius * 0.09f, 20.dp.toPx()) * (1 - p * 0.4f)
    fun ring(grow: Float, turn: Float, strength: Float) = Path().apply {
        for (i in 0..180) {
            val angle = i / 180f * 2 * PI.toFloat()
            val r = max(0f, radius + grow + swing * strength * cos(12 * angle + turn))
            val x = from.x + r * cos(angle)
            val y = from.y + r * sin(angle)
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    val edge = ring(0f, p * 5, 1f)
    clipPath(edge, ClipOp.Difference) { drawImage(old) }
    val fade = ((1 - p) * 5).coerceIn(0f, 1f)
    drawPath(ring(5.dp.toPx(), 1 - p * 6, 1.25f), colors.third, fade, Stroke(3.dp.toPx(), join = StrokeJoin.Round))
    drawPath(edge, colors.accent, fade * 0.25f, Stroke(16.dp.toPx(), join = StrokeJoin.Round))
    drawPath(edge, colors.accent, fade, Stroke(5.dp.toPx(), join = StrokeJoin.Round))
}

private fun DrawScope.beam(old: ImageBitmap, p: Float) {
    val eased = if (p < 0.5f) 2 * p * p else 1 - (-2 * p + 2).pow(2) / 2
    // As medidas do desenho aprovado são em pontos de uma tela de 412 x 892.
    val unit = size.width / 412
    val start = -330 + (size.height / unit + 460) * eased
    fun y(x: Float) = (start + x * 0.62f - x * x * 0.00042f) * unit
    fun line(lift: Float) = Path().apply {
        for (i in 0..36) {
            val x = -20f + i * 12.6f
            if (i == 0) moveTo(x * unit, y(x) - lift) else lineTo(x * unit, y(x) - lift)
        }
    }
    val revealed = line(0f).apply {
        lineTo(size.width * 1.1f, -size.height)
        lineTo(-size.width * 0.1f, -size.height)
        close()
    }
    clipPath(revealed, ClipOp.Difference) { drawImage(old) }
    val light = Brush.horizontalGradient(listOf(Color(0xFF38B6FF), Color(0xFFE8FBFF), Color(0xFF6FD3FF)))
    for ((width, alpha) in listOf(90f to 0.07f, 56f to 0.11f, 30f to 0.2f, 13f to 0.4f, 4f to 1f)) {
        drawPath(line(width * 0.28f * unit), light, alpha, Stroke(width * unit), blendMode = BlendMode.Plus)
    }
}

private fun DrawScope.scan(old: ImageBitmap, p: Float) {
    val cell = 7.dp.toPx()
    val rows = 11
    val y = -4.dp.toPx() + (size.height + rows * cell + 8.dp.toPx()) * p
    clipRect(top = y) { drawImage(old) }
    // Pontos com a imagem antiga, cada vez menores: uma chamada por linha.
    val picture = ShaderBrush(ImageShader(old))
    val columns = (size.width / cell).toInt() + 1
    repeat(rows) { row ->
        val center = y - (row + 0.5f) * cell
        if (center in 0f..size.height) drawPoints(
            List(columns) { Offset((it + 0.5f) * cell, center) }, PointMode.Points, picture,
            strokeWidth = cell * 1.24f * (1 - row / rows.toFloat()), cap = StrokeCap.Round,
        )
    }
    val red = Color(0xFFD71921)
    val tail = 46.dp.toPx()
    drawRect(Brush.verticalGradient(listOf(red.copy(alpha = 0f), red.copy(alpha = 0.52f)), y - tail, y), Offset(0f, y - tail), Size(size.width, tail))
    drawRect(Color(0xFFFF3B43), Offset(0f, y - 1.dp.toPx()), Size(size.width, 2.5.dp.toPx()))
    val mark = Size(2.dp.toPx(), 16.dp.toPx())
    drawRect(Color(0xFFFF3B43), Offset(10.dp.toPx(), y - 8.dp.toPx()), mark)
    drawRect(Color(0xFFFF3B43), Offset(size.width - 12.dp.toPx(), y - 8.dp.toPx()), mark)
}
