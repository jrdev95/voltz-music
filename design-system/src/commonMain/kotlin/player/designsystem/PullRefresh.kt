package player.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Puxar a lista para baixo atualiza. Quem usa leitor de tela tem a mesma ação no menu dele. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PullRefresh(refreshing: Boolean, onRefresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val state = rememberPullToRefreshState()
    val visible by remember(state) { derivedStateOf { state.distanceFraction > 0.01f } }
    PullToRefreshBox(
        refreshing, onRefresh,
        modifier.fillMaxSize().semantics {
            customActions = listOf(CustomAccessibilityAction("Atualizar") {
                onRefresh()
                true
            })
        },
        state,
        indicator = {
            // Parado, nada é desenhado: a espera se move sem parar.
            if (visible || refreshing) Box(
                Modifier.align(Alignment.TopCenter).graphicsLayer {
                    val pull = state.distanceFraction.coerceIn(0f, 1.4f)
                    translationY = (pull * 76 - 58).dp.toPx()
                    alpha = (pull * 1.6f).coerceAtMost(1f)
                    val grow = 0.6f + 0.4f * pull.coerceAtMost(1f)
                    scaleX = grow
                    scaleY = grow
                }.pullSurface().size(52.dp),
                contentAlignment = Alignment.Center,
            ) { Waiting(Modifier.size(32.dp)) }
        },
    ) { content() }
}

@Composable
private fun Modifier.pullSurface(): Modifier {
    val look = look
    return when (look.theme) {
        AppTheme.HYPER -> background(look.colors.background.copy(alpha = 0.86f), CircleShape).stillGlass(CircleShape, look)
        AppTheme.NOTHING -> background(look.colors.background, CircleShape).border(1.dp, look.colors.line, CircleShape)
        AppTheme.MATERIAL -> background(look.colors.cardHigh, CircleShape)
    }
}
