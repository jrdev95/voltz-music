package player.features

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** O player, que cresce a partir do mini player e volta para ele, também acompanhando o dedo. */
@Stable
internal class PlayerSheet(private val scope: CoroutineScope, open: Boolean) {
    /** 0 no lugar do mini player, 1 na tela toda. */
    private val progress = Animatable(if (open) 1f else 0f)
    private var height = 1f

    /** Onde o mini player está. */
    var mini by mutableStateOf(Rect.Zero)

    val value: Float get() = progress.value
    val visible by derivedStateOf { progress.value > 0f }

    /** A tela de trás não aparece mais. */
    val covering by derivedStateOf { progress.value >= 1f }

    fun measured(size: Float) { height = size.coerceAtLeast(1f) }

    /** [delta] em pontos da tela, positivo para baixo. */
    fun drag(delta: Float) {
        scope.launch { progress.snapTo((progress.value - delta / travel).coerceIn(0f, 1f)) }
    }

    /** O dedo saiu: diz se o player fica aberto. */
    fun opensAfter(velocity: Float): Boolean = if (kotlin.math.abs(velocity) > FLING) velocity < 0 else value > 0.4f

    suspend fun settle(open: Boolean, velocity: Float?, simple: Boolean) {
        val target = if (open) 1f else 0f
        if (simple) progress.animateTo(target, tween(180))
        else progress.animateTo(target, spring(1f, if (open) 260f else 320f, 0.0005f), velocity?.let { -it / travel } ?: progress.velocity)
    }

    private val travel get() = (height - mini.height).coerceAtLeast(1f)

    private companion object { const val FLING = 900f }
}

/** Arrastar na vertical move o player. Vazio fora dele. */
internal val LocalSheetDrag = staticCompositionLocalOf<Modifier> { Modifier }

/** [onRelease] recebe se o player deve ficar aberto e a velocidade do dedo. */
@Composable
internal fun Modifier.dragsSheet(sheet: PlayerSheet, onRelease: (open: Boolean, velocity: Float) -> Unit): Modifier = draggable(
    rememberDraggableState(sheet::drag), Orientation.Vertical,
    onDragStopped = { velocity -> onRelease(sheet.opensAfter(velocity), velocity) },
)

internal fun Modifier.miniOf(sheet: PlayerSheet) = onGloballyPositioned { sheet.mini = it.boundsInRoot() }

/** Só a janela e a escala mudam: o conteúdo é medido uma vez, no tamanho final. */
@Composable
internal fun PlayerSheetBox(sheet: PlayerSheet, simple: Boolean, background: @Composable () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().onSizeChanged { sheet.measured(it.height.toFloat()) }.graphicsLayer {
            val p = sheet.value
            alpha = if (simple) p else (p * 10).coerceAtMost(1f)
            if (!simple && p < 1f) {
                clip = true
                shape = Window(sheet.mini, p)
            }
        }
            // O toque não passa para a lista de trás.
            .pointerInput(Unit) {},
    ) {
        background()
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val p = sheet.value
                if (simple || p >= 1f) return@graphicsLayer
                transformOrigin = TransformOrigin(0f, 0f)
                // Cresce depressa no começo, para o conteúdo logo encher a largura.
                val scale = lerp(0.2f, 1f, 1 - (1 - p) * (1 - p) * (1 - p))
                scaleX = scale
                scaleY = scale
                translationX = lerp(sheet.mini.left, 0f, p)
                translationY = lerp(sheet.mini.top, 0f, p)
                alpha = ((p - 0.03f) * 7).coerceIn(0f, 1f)
            },
        ) { content() }
    }
}

private class Window(private val mini: Rect, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val corner = with(density) { lerp(34.dp.toPx(), 26.dp.toPx(), progress) }
        return Outline.Rounded(
            RoundRect(
                Rect(lerp(mini.left, 0f, progress), lerp(mini.top, 0f, progress), lerp(mini.right, size.width, progress), lerp(mini.bottom, size.height, progress)),
                CornerRadius(corner),
            ),
        )
    }
}
