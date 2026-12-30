package player.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

class NavItem(val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

/** A barra de abas, solta das bordas. O conteúdo passa por trás dela. */
@Composable
fun NavBar(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit, backdrop: Backdrop, modifier: Modifier = Modifier) {
    val look = look
    val slide = rememberSlide(selected)
    val group = modifier.fillMaxWidth().selectableGroup()
    val content = @Composable { items.forEachIndexed { i, item -> NavButton(item, i == selected, { slide.open(i) }) { onSelect(i) } } }
    when (look.theme) {
        AppTheme.HYPER -> SlidingRow(
            slide, Widths.Equal, group.glassShadow(33.dp, look).liquidGlass(backdrop, 33.dp).padding(6.dp).height(54.dp),
            mark = { left, right -> glassDrop(left, right, look.dark) }, content = content,
        )
        AppTheme.NOTHING -> RoundedCornerShape(16.dp).let { shape ->
            SlidingRow(
                slide, Widths.Equal, group.background(look.colors.background, shape).border(1.dp, look.colors.line, shape).padding(horizontal = 8.dp).height(60.dp),
                mark = { left, right ->
                    // Um traço vermelho corre pela borda de cima.
                    val inset = ((right - left) / 2 - 13.dp.toPx()).coerceAtLeast(0f).coerceAtMost(28.dp.toPx())
                    drawRect(look.colors.accent, Offset(left + inset, 0f), Size(right - left - 2 * inset, 3.dp.toPx()))
                },
                content = content,
            )
        }
        AppTheme.MATERIAL -> RoundedCornerShape(33.dp).let { shape ->
            SlidingRow(
                slide, Widths.Opening(138.dp), group.shadow(3.dp, shape).background(look.colors.cardHigh, shape).padding(8.dp).height(50.dp),
                mark = { left, right -> drawRoundRect(look.colors.second, Offset(left, 0f), Size(right - left, size.height), CornerRadius(size.height / 2)) },
                content = content,
            )
        }
    }
}

/** Uma gota de vidro mais clara dentro do vidro. */
internal fun DrawScope.glassDrop(left: Float, right: Float, dark: Boolean) {
    val white = Color.White
    val fill = if (dark) listOf(white.copy(alpha = 0.32f), white.copy(alpha = 0.14f), white.copy(alpha = 0.22f)) else listOf(white, white.copy(alpha = 0.66f), white.copy(alpha = 0.86f))
    val room = Size(right - left, size.height)
    val corner = CornerRadius(size.height / 2)
    drawRoundRect(Brush.verticalGradient(fill), Offset(left, 0f), room, corner)
    val edge = 1.dp.toPx()
    drawRoundRect(
        Brush.linearGradient(listOf(white.copy(alpha = 0.7f), white.copy(alpha = 0.12f), white.copy(alpha = 0.4f)), Offset(left, 0f), Offset(right, size.height)),
        Offset(left + edge / 2, edge / 2), Size(room.width - edge, room.height - edge), corner, style = Stroke(edge),
    )
}

@Composable
private fun NavButton(item: NavItem, chosen: Boolean, open: () -> Float, onClick: () -> Unit) {
    val look = look
    val press = remember { MutableInteractionSource() }
    // A resposta ao toque é a própria marca.
    val button = Modifier.selectable(chosen, press, indication = null, role = Role.Tab, onClick = onClick).semantics { contentDescription = item.label }
    val style = look.type.button.copy(fontWeight = FontWeight.SemiBold)
    when (look.theme) {
        AppTheme.MATERIAL -> Row(button.clipToBounds(), Arrangement.Center, Alignment.CenterVertically) {
            NavIcon(item, open, look.colors.muted, look.colors.onSecond)
            BasicText(
                item.label,
                Modifier.clearAndSetSemantics {}.graphicsLayer { alpha = ((open() - 0.4f) / 0.6f).coerceIn(0f, 1f) }.layout { text, _ ->
                    val label = text.measure(androidx.compose.ui.unit.Constraints())
                    layout((label.width * open()).roundToInt(), label.height) { label.place(0, 0) }
                }.padding(start = 8.dp),
                style = style.copy(color = look.colors.onSecond, fontSize = style.fontSize * tightScale()), maxLines = 1, softWrap = false,
            )
        }
        else -> Column(button, Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            val nothing = look.theme == AppTheme.NOTHING
            NavIcon(item, open, look.colors.muted, look.colors.text)
            BasicText(
                if (nothing) item.label.uppercase() else item.label, Modifier.clearAndSetSemantics {},
                style = (if (nothing) look.type.detail.copy(fontSize = 10.sp * tightScale()) else style.copy(fontSize = 11.5.sp * tightScale())).copy(lineHeight = 13.sp * tightScale()),
                color = { lerp(look.colors.muted, look.colors.text, open()) }, maxLines = 1, softWrap = false,
            )
        }
    }
}

/** O desenho vazado some enquanto o cheio aparece. */
@Composable
internal fun NavIcon(item: NavItem, open: () -> Float, off: Color, on: Color) = Box {
    Icon(item.icon, null, Modifier.size(24.dp).graphicsLayer { alpha = 1 - open() }, tint = off)
    Icon(item.selectedIcon, null, Modifier.size(24.dp).graphicsLayer { alpha = open() }, tint = on)
}
