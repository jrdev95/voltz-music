package player.designsystem

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize

/** O que passa por trás do vidro. */
class Backdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberBackdrop(): Backdrop = rememberGraphicsLayer().let { layer -> remember(layer) { Backdrop(layer) } }

/** Marca o conteúdo que o vidro vai mostrar curvado. O vidro precisa ficar fora dele. */
fun Modifier.backdropSource(backdrop: Backdrop, enabled: Boolean): Modifier = if (!enabled) this else this
    .onGloballyPositioned { backdrop.origin = it.positionInRoot() }
    .drawWithContent {
        backdrop.layer.record { this@drawWithContent.drawContent() }
        drawLayer(backdrop.layer)
    }

/**
 * Vidro líquido: desfoca o que está atrás e curva a borda, como uma lente. Só vale a pena sobre
 * conteúdo que se move. Nulo onde o Android não oferece o efeito.
 */
internal expect fun liquidEffect(size: Size, radius: Float, density: Float): RenderEffect?

/** O vidro é calculado com um quarto dos pontos. Como tudo ali é desfocado, não se nota. */
private const val GLASS_SCALE = 0.5f

/** Placa de vidro sobre [backdrop], com cantos [corner]. */
fun Modifier.liquidGlass(backdrop: Backdrop, corner: Dp): Modifier = composed {
    val look = LocalLook.current
    val lens = rememberGraphicsLayer()
    var position by remember { mutableStateOf(Offset.Zero) }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(corner)
    val tint = look.colors.background
    onGloballyPositioned { position = it.positionInRoot() }
        .clip(shape)
        .drawWithCache {
            val effect = if (look.lite) null else liquidEffect(size * GLASS_SCALE, corner.toPx().coerceAtMost(size.minDimension / 2) * GLASS_SCALE, density * GLASS_SCALE)
            onDrawBehind {
                if (effect == null) {
                    drawRect(tint.copy(alpha = 0.94f))
                } else {
                    lens.renderEffect = effect
                    lens.record(size = (size * GLASS_SCALE).toIntSize()) {
                        drawRect(tint)
                        val shift = backdrop.origin - position
                        scale(GLASS_SCALE, Offset.Zero) { translate(shift.x, shift.y) { drawLayer(backdrop.layer) } }
                    }
                    scale(1 / GLASS_SCALE, Offset.Zero) { drawLayer(lens) }
                    drawRect(tint.copy(alpha = if (look.dark) 0.5f else 0.62f))
                }
                drawRect(Brush.linearGradient(listOf(look.colors.card, Color.Transparent), Offset.Zero, Offset(size.width * 0.3f, size.height)))
            }
        }
        .glassEdge(shape, look.dark)
}

/** Vidro parado sobre o fundo liso: a transparência basta, sem o custo da lente. */
fun Modifier.stillGlass(shape: Shape, look: Look, strong: Boolean = false): Modifier = this
    .clip(shape)
    .drawBehind {
        val white = Color.White
        val (top, low, base, glow) = when {
            look.dark && strong -> listOf(0.42f, 0.12f, 0.14f, 0.42f)
            look.dark -> listOf(0.20f, 0.04f, 0.06f, 0.18f)
            strong -> listOf(0.85f, 0.20f, 0.25f, 1f)
            else -> listOf(0.70f, 0.14f, 0.22f, 0.80f)
        }
        drawRect(white.copy(alpha = base))
        drawRect(Brush.linearGradient(0f to white.copy(alpha = top), 0.5f to white.copy(alpha = low), start = Offset.Zero, end = Offset(size.width * 0.3f, size.height)))
        // Luz refratada na base.
        if (size.width < size.height * 1.5f) {
            drawRect(Brush.radialGradient(0f to white.copy(alpha = glow), 0.56f to Color.Transparent, center = Offset(size.width / 2, size.height * 1.12f), radius = size.height))
        } else {
            drawRect(Brush.verticalGradient(0.55f to Color.Transparent, 1f to white.copy(alpha = glow * 0.4f)))
        }
    }
    .glassEdge(shape, look.dark)

private fun Modifier.glassEdge(shape: Shape, dark: Boolean) = border(
    1.4.dp,
    if (dark) Brush.linearGradient(0f to Color(0xC4FFFFFF), 0.3f to Color(0x26FFFFFF), 0.68f to Color(0x26FFFFFF), 1f to Color(0xC4FFFFFF))
    else Brush.linearGradient(0f to Color.White, 0.3f to Color(0x80FFFFFF), 0.68f to Color(0x80FFFFFF), 1f to Color.White),
    shape,
)

/**
 * Sombra para vidro redondo ou em pílula: fica só em volta, porque por baixo escureceria o vidro.
 * Vira uma textura pronta, porque o vidro é redesenhado a cada quadro da rolagem e ela não muda.
 */
fun Modifier.glassShadow(corner: Dp, look: Look): Modifier = drawWithCache {
    val color = if (look.dark) Color.Black else Color(0xFF17464F)
    val steps = 7
    val round = corner.toPx().coerceAtMost(size.minDimension / 2)
    val margin = 28.dp.toPx()
    val glass = size
    val outline = Path().apply { addRoundRect(RoundRect(Rect(Offset(margin, margin), glass), CornerRadius(round))) }
    val shadow = obtainGraphicsLayer().apply {
        compositingStrategy = CompositingStrategy.Offscreen
        record(size = Size(glass.width + 2 * margin, glass.height + 2 * margin).toIntSize()) {
            clipPath(outline, ClipOp.Difference) {
                repeat(steps) { i ->
                    val grow = (2 + i * 2.6f).dp.toPx()
                    drawRoundRect(
                        color.copy(alpha = if (look.dark) 0.045f else 0.022f),
                        Offset(margin - grow, margin - grow + 6.dp.toPx()),
                        Size(glass.width + 2 * grow, glass.height + 2 * grow),
                        CornerRadius(round + grow),
                    )
                }
            }
        }
    }
    onDrawBehind { translate(-margin, -margin) { drawLayer(shadow) } }
}
