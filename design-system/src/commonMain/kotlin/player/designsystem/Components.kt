package player.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** O fundo das telas. No HyperOS, dois brilhos com as cores da capa; [player] os põe embaixo. */
@Composable
fun LookBackground(player: Boolean, modifier: Modifier = Modifier) {
    // As cores só deslizam ao trocar de música. Um tema novo já começa com as dele.
    key(look.theme, look.dark) { Glow(player, modifier) }
}

@Composable
private fun Glow(player: Boolean, modifier: Modifier) {
    val look = look
    val slow = tween<Color>(600)
    val base by animateColorAsState(look.colors.background, slow)
    val warm by animateColorAsState(look.colors.warmGlow, slow)
    val cool by animateColorAsState(look.colors.coolGlow, slow)
    val move by animateFloatAsState(if (player) 1f else 0f, tween(500))
    // Pronto em uma textura: rolar a lista não recalcula os brilhos.
    Canvas(modifier.fillMaxSize().graphicsLayer { if (look.theme == AppTheme.HYPER) compositingStrategy = CompositingStrategy.Offscreen }) {
        drawRect(base)
        if (look.theme != AppTheme.HYPER) return@Canvas
        val cooler = 400.dp.toPx()
        val warmer = (if (look.dark) 330 - 50 * move else 380 - 50 * move).dp.toPx()
        val left = Offset(0f, size.height * 0.66f)
        val right = Offset(size.width * (0.9f + 0.15f * move), size.height * (0.03f + 0.88f * move))
        drawRect(Brush.radialGradient(listOf(cool, cool.copy(alpha = 0f)), left, cooler))
        drawRect(Brush.radialGradient(listOf(warm, warm.copy(alpha = 0f)), right, warmer), alpha = 1 - 0.4f * move)
    }
}

/** Texto de apoio. No Nothing, monoespaçado em maiúsculas. */
@Composable
fun DetailText(text: String, modifier: Modifier = Modifier, color: Color = look.colors.muted, maxLines: Int = 1) =
    Text(if (look.theme == AppTheme.NOTHING) text.uppercase() else text, modifier, color, style = look.type.detail, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
private fun label(text: String) = if (look.theme == AppTheme.NOTHING) text.uppercase() else text

/** Botão com nome. [main] é a ação principal da tela. */
@Composable
fun LookButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, main: Boolean = true, enabled: Boolean = true, icon: ImageVector? = null) {
    val look = look
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    // No Material a forma muda ao apertar.
    val corner by animateDpAsState(if (pressed && look.theme == AppTheme.MATERIAL) 12.dp else 25.dp, spring(0.8f, 600f))
    val shape = RoundedCornerShape(corner)
    val content = when {
        main -> look.colors.onSolid
        look.theme == AppTheme.MATERIAL -> look.colors.onSecond
        else -> look.colors.text
    }
    val surface = when {
        main -> Modifier.background(look.colors.solid, shape)
        look.theme == AppTheme.HYPER -> Modifier.stillGlass(shape, look)
        look.theme == AppTheme.NOTHING -> Modifier.border(1.dp, look.colors.line, shape)
        else -> Modifier.background(look.colors.second, shape)
    }
    Row(
        modifier.alpha(if (enabled) 1f else 0.4f).then(surface).clip(shape)
            .clickable(press, ripple(), enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = content)
        Text(label(text), color = content, style = look.type.button)
    }
}

/** Botão só com ícone, no alto das telas. */
@Composable
fun BarButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val look = look
    val surface = when (look.theme) {
        AppTheme.HYPER -> Modifier.stillGlass(CircleShape, look)
        AppTheme.NOTHING -> Modifier
        AppTheme.MATERIAL -> Modifier.background(look.colors.cardHigh, RoundedCornerShape(22.dp))
    }
    val shape = if (look.theme == AppTheme.MATERIAL) RoundedCornerShape(22.dp) else CircleShape
    Box(
        modifier.size(if (look.theme == AppTheme.MATERIAL) 54.dp else 48.dp, 48.dp).padding(vertical = if (look.theme == AppTheme.MATERIAL) 2.dp else 0.dp)
            .then(surface).clip(shape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, Modifier.size(24.dp), tint = look.colors.text) }
}

/** Escolha entre poucas opções: abas, claro ou escuro. Com mais de quatro, a fileira rola para o lado. */
@Composable
fun <T> Choices(options: List<T>, selected: T, name: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier, tabs: Boolean = false) {
    val look = look
    val group = modifier.fillMaxWidth().selectableGroup()
    val long = options.size > 4
    val index = options.indexOf(selected)
    val slide = rememberSlide(index)
    val side = if (long) 18.dp else 0.dp
    fun Modifier.roll() = composed { if (long) horizontalScroll(rememberScrollState()) else this }
    when (look.theme) {
        AppTheme.HYPER -> SlidingRow(
            slide, if (long) Widths.Natural else Widths.Equal,
            group.stillGlass(RoundedCornerShape(25.dp), look).padding(5.dp).clip(RoundedCornerShape(21.dp)).roll().height(42.dp),
            mark = { left, right -> drawRoundRect(look.colors.solid, Offset(left, 0f), Size(right - left, size.height), CornerRadius(size.height / 2)) },
        ) {
            options.forEachIndexed { i, option ->
                Option(name(option), i == index, { lerp(look.colors.text, look.colors.onSolid, slide.open(i)) }, Modifier, RoundedCornerShape(21.dp), side = side) { onSelect(option) }
            }
        }
        AppTheme.NOTHING -> if (tabs) SlidingRow(
            slide, Widths.Natural, group.horizontalScroll(rememberScrollState()).height(48.dp), gap = 20.dp,
            mark = { left, right -> drawRect(look.colors.accent, Offset(left, size.height - 10.dp.toPx()), Size(right - left, 2.dp.toPx())) },
        ) {
            options.forEachIndexed { i, option ->
                Option(name(option), i == index, { lerp(look.colors.muted, look.colors.text, slide.open(i)) }, Modifier, RoundedCornerShape(4.dp)) { onSelect(option) }
            }
        } else SlidingRow(
            slide, if (long) Widths.Natural else Widths.Equal, group.border(1.dp, look.colors.line, RoundedCornerShape(8.dp)).padding(3.dp).height(42.dp),
            mark = { left, right -> drawRoundRect(look.colors.accent, Offset(left, 0f), Size(right - left, size.height), CornerRadius(5.dp.toPx())) },
        ) {
            options.forEachIndexed { i, option ->
                Option(name(option), i == index, { lerp(look.colors.text, look.colors.onAccent, slide.open(i)) }, Modifier, RoundedCornerShape(5.dp)) { onSelect(option) }
            }
        }
        AppTheme.MATERIAL -> Row(group.roll().height(46.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            options.forEachIndexed { i, option ->
                val on = i == index
                val spring = spring<Dp>(0.8f, 420f)
                val start by animateDpAsState(if (on || i == 0) 23.dp else 10.dp, spring)
                val end by animateDpAsState(if (on || i == options.lastIndex) 23.dp else 10.dp, spring)
                val weight by animateFloatAsState(if (on) 1.32f else 1f, spring(0.85f, 420f))
                val fill by animateColorAsState(if (on) look.colors.third else look.colors.cardHigh, spring(1f, 500f))
                val color by animateColorAsState(if (on) look.colors.onThird else look.colors.text, spring(1f, 500f))
                Option(
                    name(option), on, { color }, (if (long) Modifier else Modifier.weight(weight)).fillMaxHeight(),
                    RoundedCornerShape(start.coerceAtLeast(0.dp), end.coerceAtLeast(0.dp), end.coerceAtLeast(0.dp), start.coerceAtLeast(0.dp)),
                    fill, side, check = true,
                ) { onSelect(option) }
            }
        }
    }
}

@Composable
private fun Option(
    text: String, on: Boolean, color: () -> Color, modifier: Modifier, shape: Shape,
    fill: Color = Color.Transparent, side: Dp = 0.dp, check: Boolean = false, onClick: () -> Unit,
) {
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(on) { if (on) view.bringIntoView() }
    Row(
        modifier.bringIntoViewRequester(view).clip(shape).background(fill).selectable(on, role = Role.Tab, onClick = onClick).padding(horizontal = side),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (check) AnimatedVisibility(on, enter = expandHorizontally(spring(1f, 500f)) + fadeIn(), exit = shrinkHorizontally(spring(1f, 500f)) + fadeOut()) {
            Icon(PlayerIcons.Check, null, Modifier.padding(end = 4.dp).size(18.dp), tint = color())
        }
        val style = if (look.theme == AppTheme.NOTHING) look.type.detail else look.type.button.copy(fontSize = look.type.button.fontSize * 0.94f)
        BasicText(label(text), style = style.copy(fontSize = style.fontSize * tightScale()), color = { color() }, maxLines = 1, softWrap = false)
    }
}

/** Segura a letra em 1,15 vez onde o espaço é fixo e o texto não pode quebrar. */
@Composable
fun tightScale() = (1.15f / LocalDensity.current.fontScale).coerceAtMost(1f)

/** Uma linha dentro de um grupo, com cantos que dependem do lugar. */
enum class Place { ONLY, FIRST, MIDDLE, LAST;
    companion object {
        fun of(index: Int, count: Int) = when {
            count <= 1 -> ONLY
            index == 0 -> FIRST
            index == count - 1 -> LAST
            else -> MIDDLE
        }
    }
}

/**
 * A superfície de uma linha de lista. [active] é a música que está tocando.
 * HyperOS: solta sobre o fundo. Nothing: separada por fios. Material: cartões encaixados.
 */
@Composable
fun Modifier.rowSurface(place: Place, active: Boolean): Modifier {
    val look = look
    return when (look.theme) {
        AppTheme.HYPER -> RoundedCornerShape(28.dp).let { shape ->
            padding(horizontal = 12.dp).then(if (active) Modifier.stillGlass(shape, look) else Modifier.clip(shape))
        }
        AppTheme.NOTHING -> padding(horizontal = 24.dp).lineAbove(look.colors.line)
        AppTheme.MATERIAL -> {
            val big = 24.dp
            val small = 8.dp
            val spring = spring<Dp>(0.85f, 380f)
            val top by animateDpAsState(if (active) 34.dp else if (place == Place.FIRST || place == Place.ONLY) big else small, spring)
            val bottom by animateDpAsState(if (active) 34.dp else if (place == Place.LAST || place == Place.ONLY) big else small, spring)
            val shape = RoundedCornerShape(top.coerceAtLeast(0.dp), top.coerceAtLeast(0.dp), bottom.coerceAtLeast(0.dp), bottom.coerceAtLeast(0.dp))
            padding(horizontal = 16.dp, vertical = 1.5.dp).clip(shape).background(if (active) look.colors.second else look.colors.card)
        }
    }
}

private fun Modifier.lineAbove(color: Color) = drawBehind { drawLine(color, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }

/** Cartão de avisos e ajustes. */
@Composable
fun Modifier.cardSurface(place: Place = Place.ONLY): Modifier {
    val look = look
    return when (look.theme) {
        AppTheme.HYPER -> stillGlass(RoundedCornerShape(28.dp), look)
        AppTheme.NOTHING -> clip(RoundedCornerShape(14.dp)).background(look.colors.card).border(1.dp, look.colors.line, RoundedCornerShape(14.dp))
        AppTheme.MATERIAL -> {
            val top = if (place == Place.FIRST || place == Place.ONLY) 28.dp else 8.dp
            val bottom = if (place == Place.LAST || place == Place.ONLY) 28.dp else 8.dp
            clip(RoundedCornerShape(top, top, bottom, bottom)).background(look.colors.card)
        }
    }
}

@Composable
fun LookSwitch(checked: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val look = look
    val on = when (look.theme) {
        AppTheme.HYPER -> if (look.dark) Color(0xFF4FB7C0) else Color(0xFF17707A)
        else -> look.colors.accent
    }
    val side by animateDpAsState(if (checked) 25.dp else 5.dp, spring(0.85f, 480f))
    val fill by animateColorAsState(if (checked) on else look.colors.track)
    Box(modifier.alpha(if (enabled) 1f else 0.42f).size(52.dp, 32.dp).background(fill, CircleShape)) {
        Box(
            Modifier.padding(start = side.coerceAtLeast(0.dp), top = 5.dp).size(22.dp).background(
                when {
                    look.theme != AppTheme.MATERIAL -> Color.White
                    checked -> look.colors.onAccent
                    else -> look.colors.muted
                },
                CircleShape,
            ),
        )
    }
}

/** Uma linha de ajuste que liga e desliga. */
@Composable
fun SwitchRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Row(
        modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).alpha(if (enabled) 1f else 0.5f)) {
            Text(title, style = look.type.item)
            detail?.let { DetailSentence(it) }
        }
        LookSwitch(checked, enabled = enabled)
    }
}

/** Frase de apoio: nunca em maiúsculas, porque é para ler inteira. */
@Composable
fun DetailSentence(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(top = 2.dp), look.colors.muted, style = look.type.body.copy(fontSize = look.type.detail.fontSize * 1.07f, lineHeight = look.type.detail.lineHeight * 1.05f))

@Composable
fun SearchBox(text: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val look = look
    val shape = RoundedCornerShape(if (look.theme == AppTheme.NOTHING) 12.dp else 26.dp)
    val surface = when (look.theme) {
        AppTheme.HYPER -> Modifier.stillGlass(shape, look)
        AppTheme.NOTHING -> Modifier.border(1.dp, look.colors.line, shape)
        AppTheme.MATERIAL -> Modifier.background(look.colors.cardHigh, shape)
    }
    BasicTextField(
        text, onChange, modifier.fillMaxWidth().semantics { contentDescription = hint },
        textStyle = look.type.body.copy(color = look.colors.text), singleLine = true, cursorBrush = SolidColor(look.colors.accent),
        decorationBox = { field ->
            Row(surface.height(52.dp).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(PlayerIcons.Search, null, Modifier.size(22.dp), tint = look.colors.muted)
                Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    if (text.isEmpty()) Text(hint, color = look.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (text.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(PlayerIcons.Close, "Limpar a busca") }
            }
        },
    )
}

/** Escurece o que passa atrás do mini player, para ele se destacar. */
@Composable
fun BottomFade(modifier: Modifier = Modifier) {
    val base = look.colors.background
    val most = if (look.theme == AppTheme.HYPER) 0.35f else 0.9f
    Box(modifier.background(Brush.verticalGradient(listOf(base.copy(alpha = 0f), base.copy(alpha = most)))))
}

@Composable
fun WithContentColor(color: Color, content: @Composable () -> Unit) = CompositionLocalProvider(LocalContentColor provides color, content = content)
