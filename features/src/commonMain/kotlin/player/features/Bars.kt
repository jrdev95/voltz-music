package player.features

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import player.designsystem.AppTheme
import player.designsystem.Backdrop
import player.designsystem.NavBar
import player.designsystem.NavItem
import player.designsystem.PlayerIcons
import player.designsystem.glassShadow
import player.designsystem.look
import player.designsystem.stillGlass
import kotlin.math.max
import kotlin.math.roundToInt

/** A barra encolhe quando a pessoa desce a lista e volta quando ela sobe. */
@Stable
internal class BarsFold(private val distance: Float) {
    /** 0 inteira, 1 encolhida. */
    val amount = Animatable(0f)
    var wanted by mutableStateOf(false)
    private var run = 0f

    val scroll = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (consumed.y == 0f) {
                // No alto da lista não há mais o que subir.
                if (available.y > 0) wanted = false
                return Offset.Zero
            }
            if (run * consumed.y < 0) run = 0f
            run += consumed.y
            if (run < -distance) wanted = true else if (run > distance) wanted = false
            return Offset.Zero
        }
    }
}

/**
 * O mini player e, embaixo dele, a barra de abas. Encolhida, ela vira dois botões ao lado do mini player:
 * a aba atual, que a abre de novo, e a busca. Com a tela deitada, ficam sempre lado a lado.
 */
@Composable
internal fun Bars(navigator: Navigator, typing: Boolean, playing: Boolean, backdrop: Backdrop, fold: BarsFold, mini: @Composable (Modifier, folded: Boolean) -> Unit) {
    val side = if (look.theme == AppTheme.NOTHING) 16.dp else 14.dp
    val items = listOf(
        NavItem("Início", PlayerIcons.Home, PlayerIcons.HomeFilled),
        NavItem("Novidades", PlayerIcons.News, PlayerIcons.NewsFilled),
        NavItem("Rádio", PlayerIcons.Radio, PlayerIcons.Radio),
        NavItem("Celular", PlayerIcons.Folder, PlayerIcons.FolderFilled),
        NavItem("Buscar", PlayerIcons.Search, PlayerIcons.Search),
    )
    val nav = @Composable { modifier: Modifier -> NavBar(items, navigator.tab.ordinal, { navigator.openTab(Tab.entries[it]) }, backdrop, modifier) }
    val window = LocalWindowInfo.current.containerSize
    val wide = window.width > window.height
    val area = Modifier.navigationBarsPadding().padding(start = side, end = side, top = 14.dp, bottom = 10.dp)

    val folded = fold.wanted && playing && !typing && !wide
    val simple = look.lite
    LaunchedEffect(folded, simple) { fold.amount.animateTo(if (folded) 1f else 0f, if (simple) tween(160) else spring(0.92f, 300f)) }
    LaunchedEffect(navigator.tab, navigator.depth) { fold.wanted = false }

    if (wide) return Row(area, Arrangement.spacedBy(10.dp), Alignment.Bottom) {
        if (playing) mini(Modifier.weight(1f), false)
        if (!typing) nav(Modifier.weight(1f))
    }
    Layout(
        contents = listOf(
            {
                AnimatedVisibility(
                    playing,
                    enter = expandVertically(tween(380, easing = EASE_OUT)) + fadeIn(tween(260, 80)),
                    exit = shrinkVertically(tween(260, easing = EASE)) + fadeOut(tween(160)),
                ) { mini(Modifier, folded) }
            },
            // Com o teclado aberto, o espaço é dos resultados.
            {
                if (!typing) nav(
                    Modifier.graphicsLayer {
                        val f = fold.amount.value
                        alpha = (1 - f * 1.7f).coerceIn(0f, 1f)
                        scaleX = lerp(1f, 0.7f, f)
                        scaleY = lerp(1f, 0.86f, f)
                    },
                )
            },
            {
                val here = items[navigator.tab.ordinal]
                RoundButton(here.selectedIcon, "Abrir a barra", fold) { fold.wanted = false }
            },
            {
                val other = if (navigator.tab == Tab.SEARCH) Tab.HOME else Tab.SEARCH
                RoundButton(items[other.ordinal].icon, items[other.ordinal].label, fold) { navigator.openTab(other) }
            },
        ),
        modifier = area,
    ) { (minis, navs, lefts, rights), room ->
        val f = fold.amount.value.coerceIn(0f, 1f)
        val gap = 8.dp.roundToPx()
        val small = ROUND.roundToPx()
        val inset = lerp(0f, (small + gap).toFloat(), f).roundToInt()
        val song = minis.firstOrNull()?.measure(Constraints.fixedWidth((room.maxWidth - 2 * inset).coerceAtLeast(0)))
        val tabs = navs.firstOrNull()?.measure(Constraints.fixedWidth(room.maxWidth))
        val left = lefts.first().measure(Constraints())
        val right = rights.first().measure(Constraints())
        val songHeight = song?.height ?: 0
        val whole = songHeight + (tabs?.let { it.height + if (songHeight > 0) gap else 0 } ?: 0)
        val height = lerp(whole.toFloat(), max(songHeight, small).toFloat(), f).roundToInt()
        layout(room.maxWidth, height) {
            // O que não aparece não é posto na tela, para não gastar desenho nem receber toques.
            if (f < 1f) tabs?.place(0, height - tabs.height)
            song?.place(inset, lerp(0f, (height - songHeight) / 2f, f).roundToInt())
            if (f > 0f) {
                left.place(0, height - (height.coerceAtMost(max(songHeight, small)) + small) / 2)
                right.place(room.maxWidth - small, height - (height.coerceAtMost(max(songHeight, small)) + small) / 2)
            }
        }
    }
}

private val ROUND = 56.dp

@Composable
private fun RoundButton(icon: ImageVector, name: String, fold: BarsFold, onClick: () -> Unit) {
    val look = look
    val shape = if (look.theme == AppTheme.NOTHING) RoundedCornerShape(16.dp) else CircleShape
    val surface = when (look.theme) {
        AppTheme.HYPER -> Modifier.glassShadow(ROUND / 2, look).background(look.colors.background.copy(alpha = 0.8f), shape).stillGlass(shape, look)
        AppTheme.NOTHING -> Modifier.background(look.colors.background, shape).border(1.dp, look.colors.line, shape)
        AppTheme.MATERIAL -> Modifier.shadow(3.dp, shape).background(look.colors.cardHigh, shape)
    }
    Box(
        Modifier.graphicsLayer {
            val f = fold.amount.value
            alpha = ((f - 0.3f) * 1.6f).coerceIn(0f, 1f)
            scaleX = lerp(0.6f, 1f, f)
            scaleY = scaleX
        }.size(ROUND).then(surface).clip(shape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, name, Modifier.size(26.dp), tint = look.colors.text) }
}
