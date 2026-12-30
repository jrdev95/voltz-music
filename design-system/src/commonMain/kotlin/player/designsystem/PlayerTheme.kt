package player.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.CancellationException

private data class Shown(val appearance: Appearance, val dark: Boolean)

/**
 * Veste o app com o tema escolhido. Ao trocar, a tela antiga vira uma imagem parada, e o tema novo
 * aparece por baixo dela. O conteúdo é o mesmo o tempo todo, então nada muda de lugar.
 */
@Composable
fun PlayerTheme(appearance: Appearance, systemDark: Boolean, reduceMotion: Boolean, cover: CoverColors, content: @Composable () -> Unit) {
    val wanted = Shown(appearance, appearance.isDark(systemDark))
    var shown by remember { mutableStateOf(wanted) }
    var old by remember { mutableStateOf<ImageBitmap?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var reveal by remember { mutableStateOf(Reveal.FADE) }
    var touch by remember { mutableStateOf(Offset.Unspecified) }
    val progress = remember { Animatable(0f) }
    val layer = rememberGraphicsLayer()

    LaunchedEffect(wanted) {
        if (wanted == shown) {
            capturing = false
            old = null
            return@LaunchedEffect
        }
        reveal = when {
            wanted.appearance.theme == shown.appearance.theme || wanted.appearance.lite || reduceMotion -> Reveal.FADE
            else -> Reveal.of(wanted.appearance.theme)
        }
        old = null
        capturing = true
        // O desenho acontece depois do aviso de cada quadro: no segundo, a gravação já existe.
        repeat(2) { withFrameNanos { } }
        val picture = try {
            layer.toImageBitmap()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null // Sem a imagem, a troca é direta.
        }
        capturing = false
        progress.snapTo(0f)
        old = picture
        shown = wanted
        // A primeira montagem do tema novo é pesada. A animação espera para não perder quadros.
        repeat(3) { withFrameNanos { } }
        progress.animateTo(1f, tween(reveal.millis, easing = reveal.easing))
        old = null
    }

    val type = lookType(shown.appearance.theme)
    val look = remember(shown, cover, type) {
        val pure = shown.appearance.pureBlack && shown.dark
        Look(
            shown.appearance.theme, shown.dark, shown.appearance.lite || reduceMotion,
            lookColors(shown.appearance.theme, shown.dark, pure, cover), type,
        )
    }
    MaterialTheme(remember(look) { look.scheme() }, shapes(look.theme), remember(type) { type.typography() }) {
        CompositionLocalProvider(LocalLook provides look, LocalContentColor provides look.colors.text, LocalTextStyle provides type.body) {
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.pressed }?.let { touch = it.position }
                    }
                },
            ) {
                Box(
                    Modifier.fillMaxSize().drawWithContent {
                        if (capturing) {
                            layer.record { this@drawWithContent.drawContent() }
                            drawLayer(layer)
                        } else {
                            drawContent()
                        }
                    },
                ) { content() }
                old?.let { picture -> Canvas(Modifier.fillMaxSize()) { reveal.draw(this, picture, progress.value, touch, look.colors) } }
            }
        }
    }
}
