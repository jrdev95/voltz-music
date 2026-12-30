package player.features

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.Flow
import player.core.domain.Track
import player.designsystem.AppTheme
import player.designsystem.BarButton
import player.designsystem.CookieShape
import player.designsystem.DetailText
import player.designsystem.Place
import player.designsystem.PlayerIcons
import player.designsystem.WithContentColor
import player.designsystem.look
import player.designsystem.rowSurface
import player.designsystem.shrink

internal const val UNKNOWN_ARTIST = "Artista desconhecido"

/** Observa um Flow criado durante a composição sem refazê-lo a cada redesenho. */
@Composable
internal fun <T> Flow<T>.collectOnce(initial: T, vararg keys: Any?): State<T> =
    remember(*keys) { this }.collectAsState(initial)

/** Espaço que o mini player, a barra de abas e a do Android ocupam embaixo. */
internal val LocalBottomSpace = compositionLocalOf { 0.dp }

/** Verdadeiro nas telas que têm outra embaixo, e por isso mostram o botão de voltar. */
internal val LocalInnerScreen = compositionLocalOf { false }

/** Amigos e perfil, no alto das telas iniciais de cada aba. */
internal val LocalRootActions = compositionLocalOf<@Composable () -> Unit> { {} }

/** Folga das listas, para a última linha não ficar atrás do mini player. */
@Composable
internal fun listPadding(top: Dp = 4.dp) = PaddingValues(top = top, bottom = LocalBottomSpace.current + 12.dp)

/** Título da tela. [above] fica em cima dele, nas telas iniciais. */
@Composable
internal fun TopBar(title: String, navigator: Navigator, above: (@Composable () -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val inner = LocalInnerScreen.current
    val margin = if (look.theme == AppTheme.NOTHING) 24.dp else 18.dp
    Row(
        Modifier.fillMaxWidth().padding(start = if (inner) 12.dp else margin, end = 14.dp, top = 6.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (inner) BarButton(PlayerIcons.Back, "Voltar", navigator::back)
        Column(Modifier.weight(1f).padding(start = if (inner) 4.dp else 0.dp)) {
            above?.invoke()
            val style = look.type.title
            Text(
                if (look.theme == AppTheme.NOTHING) title.uppercase() else title,
                Modifier.semantics { heading() },
                style = if (inner) style.copy(fontSize = 24.sp, lineHeight = 28.sp, letterSpacing = (-0.015).em) else style,
                maxLines = if (inner) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        actions()
        if (!inner) LocalRootActions.current()
    }
}

@Composable
internal fun SectionTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    val margin = look.margin + if (look.theme == AppTheme.NOTHING) 0.dp else 2.dp
    Row(Modifier.fillMaxWidth().padding(start = margin, end = 8.dp, top = 18.dp, bottom = 6.dp).heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        if (look.theme == AppTheme.NOTHING) Box(Modifier.padding(end = 8.dp).size(7.dp).background(look.colors.accent, CircleShape))
        Text(if (look.theme == AppTheme.NOTHING) text.uppercase() else text, Modifier.weight(1f).semantics { heading() }, style = look.type.section, maxLines = 2)
        if (action != null) TextButton(onClick = onAction) { Text(action, style = look.type.button) }
    }
}

class MenuOption(val label: String, val action: () -> Unit)

@Composable
internal fun MoreMenu(description: String, options: List<MenuOption>, tint: Color = look.colors.text, contained: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    Box {
        if (contained) BarButton(PlayerIcons.More, description, { open = true })
        else IconButton(onClick = { open = true }) { Icon(PlayerIcons.More, description, tint = tint) }
        DropdownMenu(
            open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.small,
            border = if (look.theme == AppTheme.NOTHING) BorderStroke(1.dp, look.colors.line) else null,
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        open = false
                        option.action()
                    },
                )
            }
        }
    }
}

@Composable
internal fun TrackRow(
    track: Track,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    place: Place = Place.MIDDLE,
    trailing: @Composable RowScope.() -> Unit,
) {
    val look = look
    val shape = if (isCurrent && look.theme == AppTheme.MATERIAL && !track.isSpotify) CookieShape(9, 0.035f) else coverShape(CoverSize.ROW, track.isSpotify)
    ItemRow(
        track.cover(), shape, track.title, listOfNotNull(track.artist ?: UNKNOWN_ARTIST, track.album).joinToString(" · "),
        modifier.semantics { if (isCurrent) stateDescription = "Tocando agora" }, place, isCurrent, onClick,
    ) {
        if (isCurrent && look.theme != AppTheme.NOTHING) Icon(PlayerIcons.Playing, null, Modifier.padding(end = 4.dp).size(22.dp))
        else DetailText(clock(track.durationMs), Modifier.padding(end = 2.dp), if (isCurrent) LocalContentColor.current else look.colors.muted)
        trailing()
    }
}

/** Linha com capa, usada em todas as listas. */
@Composable
internal fun ItemRow(
    cover: Cover?,
    shape: Shape,
    title: String,
    detail: String?,
    modifier: Modifier = Modifier,
    place: Place = Place.MIDDLE,
    active: Boolean = false,
    onClick: () -> Unit,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val look = look
    val content = if (active && look.theme == AppTheme.MATERIAL) look.colors.onSecond else look.colors.text
    WithContentColor(content) {
        Row(
            modifier.fillMaxWidth().rowSurface(place, active).clickable(onClick = onClick).heightIn(min = if (look.theme == AppTheme.NOTHING) 76.dp else 68.dp)
                .padding(start = if (look.theme == AppTheme.NOTHING) 0.dp else if (active && cover?.isSpotify == true) 15.dp else 9.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(cover, Modifier.size(52.dp), CoverSize.ROW, shape)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (active && look.theme == AppTheme.NOTHING) Box(Modifier.padding(end = 8.dp).size(8.dp).background(look.colors.accent, CircleShape))
                    Text(title, style = look.type.item, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!detail.isNullOrEmpty()) DetailText(detail, Modifier.padding(top = 2.dp), if (active) content else look.colors.muted)
            }
            trailing()
        }
    }
}

/** Capa com nome, dos carrosséis e das grades. No HyperOS o nome vai em vidro sobre a capa, menos nas do Spotify. */
@Composable
internal fun CoverCard(cover: Cover?, title: String, detail: String?, modifier: Modifier, onClick: () -> Unit) {
    val look = look
    val spotify = cover?.isSpotify == true
    val shape = coverShape(CoverSize.CARD, spotify)
    val image = rememberArtwork(cover)
    if (look.theme == AppTheme.HYPER && !spotify) {
        Box(modifier.aspectRatio(1f).clip(shape).clickable(onClick = onClick)) {
            ArtworkImage(image, Modifier.fillMaxSize(), shape)
            GlassCaption(image, title, detail, Modifier.align(Alignment.BottomCenter))
        }
        return
    }
    val boxed = look.theme == AppTheme.MATERIAL && !spotify
    Column(
        modifier.clip(if (boxed) shape else RoundedCornerShape(8.dp)).then(if (boxed) Modifier.background(look.colors.second) else Modifier).clickable(onClick = onClick),
    ) {
        ArtworkImage(image, Modifier.fillMaxWidth().aspectRatio(1f), if (boxed) RoundedCornerShape(0.dp) else shape)
        WithContentColor(if (boxed) look.colors.onSecond else look.colors.text) {
            Column(if (boxed) Modifier.padding(horizontal = 18.dp, vertical = 10.dp) else Modifier.padding(top = 8.dp, bottom = 4.dp)) {
                Text(title, style = look.type.item, maxLines = 1, overflow = TextOverflow.Ellipsis)
                DetailText(detail.orEmpty(), Modifier.padding(top = 1.dp), if (boxed) look.colors.onSecond else look.colors.muted)
            }
        }
    }
}

@Composable
private fun GlassCaption(image: ImageBitmap?, title: String, detail: String?, modifier: Modifier) {
    // A capa em miniatura, esticada, faz o papel do desfoque sem custo por quadro.
    val tiny = remember(image) { image?.let { shrink(it, 14) } }
    val shape = RoundedCornerShape(24.dp)
    WithContentColor(Color.White) {
        Column(
            modifier.fillMaxWidth().padding(8.dp).clip(shape).drawBehind {
                tiny?.let {
                    val side = size.width + 16.dp.toPx()
                    drawImage(
                        it, dstOffset = IntOffset(-8.dp.roundToPx(), (size.height + 8.dp.toPx() - side).toInt()),
                        dstSize = IntSize(side.toInt(), side.toInt()), filterQuality = FilterQuality.Medium,
                    )
                }
                drawRect(Color(0x940A1C20))
            }.border(1.2.dp, Brush.linearGradient(0f to Color(0xC4FFFFFF), 0.3f to Color(0x1CFFFFFF), 0.68f to Color(0x1CFFFFFF), 1f to Color(0xC4FFFFFF)), shape)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(title, style = look.type.item.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            DetailText(detail.orEmpty(), color = Color(0xD9FFFFFF))
        }
    }
}

/** Menu de uma música, igual em todas as listas. [extra] entra no fim. */
@Composable
internal fun TrackMenu(track: Track, isFavorite: Boolean, actions: TrackActions, extra: List<MenuOption> = emptyList()) {
    MoreMenu(
        "Opções de ${track.title}",
        buildList {
            add(MenuOption("Tocar em seguida") { actions.player.playNext(listOf(track)) })
            add(MenuOption("Adicionar à fila") { actions.player.addToQueue(listOf(track)) })
            add(MenuOption("Adicionar à playlist") { actions.addToPlaylist(listOf(track)) })
            add(MenuOption(if (isFavorite) "Tirar das favoritas" else "Favoritar") { actions.setFavorite(track, !isFavorite) })
            addAll(goTo(track, actions.navigator))
            addAll(extra)
        },
    )
}

internal fun goTo(track: Track, navigator: Navigator): List<MenuOption> = if (track.isSpotify) emptyList() else listOfNotNull(
    track.albumId?.takeIf { track.album != null }?.let { MenuOption("Ir para o álbum") { navigator.replaceOverlay(Screen.AlbumDetail(it)) } },
    track.artist?.let { MenuOption("Ir para o artista") { navigator.replaceOverlay(Screen.ArtistDetail(it)) } },
)

@Composable
internal fun EmptyMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp).padding(bottom = LocalBottomSpace.current), contentAlignment = Alignment.Center) {
        Text(text, color = look.colors.muted, textAlign = TextAlign.Center)
    }
}

internal fun clock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val minutes = seconds / 60
    val tail = (seconds % 60).toString().padStart(2, '0')
    return if (minutes < 60) "$minutes:$tail" else "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:$tail"
}

internal fun songs(count: Int) = if (count == 1) "1 música" else "${grouped(count)} músicas"

/** 1284 vira "1.284". */
internal fun grouped(number: Int) = number.toString().reversed().chunked(3).joinToString(".").reversed()
