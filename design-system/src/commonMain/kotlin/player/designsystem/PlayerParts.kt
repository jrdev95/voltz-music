package player.designsystem

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp

/** Uma película clara e lisa, sem brilho nem sombra: as peças do player ficam sobre a própria capa. */
val Look.film: Color get() = if (theme == AppTheme.HYPER) colors.text.copy(alpha = if (dark) 0.11f else 0.08f) else if (theme == AppTheme.NOTHING) colors.background.copy(alpha = 0.72f) else colors.card
private val Look.strongFilm: Color get() = colors.text.copy(alpha = if (dark) 0.22f else 0.14f)

/** Superfície das peças do player. */
@Composable
fun Modifier.playerSurface(shape: Shape): Modifier {
    val look = look
    return background(look.film, shape).then(if (look.theme == AppTheme.NOTHING) Modifier.border(1.dp, look.colors.line, shape) else Modifier)
}

/** As seções do player, só com ícones, em uma pílula fina. */
@Composable
fun SectionBar(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val look = look
    val slide = rememberSlide(selected)
    val mark = when (look.theme) {
        AppTheme.HYPER -> look.strongFilm
        AppTheme.NOTHING -> look.colors.solid
        AppTheme.MATERIAL -> look.colors.second
    }
    val on = when (look.theme) {
        AppTheme.HYPER -> look.colors.text
        AppTheme.NOTHING -> look.colors.onSolid
        AppTheme.MATERIAL -> look.colors.onSecond
    }
    SlidingRow(
        slide, Widths.Equal, modifier.playerSurface(CircleShape).selectableGroup().padding(4.dp).height(40.dp),
        mark = { left, right -> drawRoundRect(mark, Offset(left, 0f), Size(right - left, size.height), CornerRadius(size.height / 2)) },
    ) {
        items.forEachIndexed { i, item ->
            Box(
                Modifier.selectable(i == selected, null, ripple(bounded = false, radius = 26.dp), role = Role.Tab) { onSelect(i) }.semantics { contentDescription = item.label },
                contentAlignment = Alignment.Center,
            ) { NavIcon(item, { slide.open(i) }, look.colors.muted, on) }
        }
    }
}

/** Botão redondo pequeno. [fill] e [tint] mudam sobre a capa e quando ligado. */
@Composable
fun SmallButton(icon: ImageVector, name: String, onClick: () -> Unit, modifier: Modifier = Modifier, fill: Color = look.film, tint: Color = look.colors.text, size: Dp = 42.dp, iconSize: Dp = 22.dp) {
    val look = look
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val round by animateDpAsState(if (pressed && look.theme == AppTheme.MATERIAL) size * 0.25f else size / 2, spring(0.75f, 600f))
    val shape = RoundedCornerShape(round.coerceAtLeast(0.dp))
    Box(
        modifier.minimumInteractiveComponentSize().size(size).background(fill, shape)
            .then(if (look.theme == AppTheme.NOTHING && fill.alpha < 1f) Modifier.border(1.dp, look.colors.line, shape) else Modifier)
            .clickable(press, ripple(bounded = false, radius = size / 2), role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, name, Modifier.size(iconSize), tint) }
}

/** Um botão do transporte: anterior, tocar, próxima. O desenho de dentro é de quem chama. */
@Composable
fun TransportButton(main: Boolean, onClick: () -> Unit, width: Dp, height: Dp, corner: Dp = height / 2, content: @Composable (tint: Color) -> Unit) {
    val look = look
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val shrink by animateDpAsState(if (pressed && look.theme != AppTheme.MATERIAL) 4.dp else 0.dp, spring(0.7f, 700f))
    val round by animateDpAsState(if (pressed && look.theme == AppTheme.MATERIAL) 16.dp else corner, spring(0.7f, 500f))
    val shape = RoundedCornerShape(round.coerceAtLeast(0.dp))
    val (fill, tint) = when {
        look.theme == AppTheme.MATERIAL -> if (main) look.colors.accent to look.colors.onAccent else look.colors.second to look.colors.onSecond
        look.theme == AppTheme.NOTHING -> if (main) look.colors.accent to look.colors.onAccent else Color.Transparent to look.colors.text
        else -> if (main) look.colors.solid to look.colors.onSolid else look.film to look.colors.text
    }
    Box(Modifier.size(width, height), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(width - shrink.coerceAtLeast(0.dp), height - shrink.coerceAtLeast(0.dp)).background(fill, shape)
                .clickable(press, ripple(bounded = false, radius = minOf(width, height) / 2), role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { content(tint) }
    }
}
