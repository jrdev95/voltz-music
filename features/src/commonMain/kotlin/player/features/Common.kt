package player.features

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import player.core.domain.Track
import player.designsystem.PlayerIcons

internal const val UNKNOWN_ARTIST = "Artista desconhecido"

/** Observa um Flow criado durante a composição sem refazê-lo a cada redesenho. */
@Composable
internal fun <T> Flow<T>.collectOnce(initial: T, vararg keys: Any?): State<T> =
    remember(*keys) { this }.collectAsState(initial)

@Composable
internal fun TopBar(title: String, navigator: Navigator, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (navigator.canGoBack) IconButton(onClick = navigator::back) { Icon(PlayerIcons.Back, "Voltar") }
        Text(
            title,
            Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

class MenuOption(val label: String, val action: () -> Unit)

@Composable
internal fun MoreMenu(description: String, options: List<MenuOption>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(PlayerIcons.More, description) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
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
    trailing: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(track, Modifier.size(48.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                track.title,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(track.artist ?: UNKNOWN_ARTIST, track.album).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing()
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
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

internal fun clock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val minutes = seconds / 60
    val tail = (seconds % 60).toString().padStart(2, '0')
    return if (minutes < 60) "$minutes:$tail" else "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:$tail"
}

internal fun songs(count: Int) = if (count == 1) "1 música" else "$count músicas"
