package player.features

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import player.core.domain.PlayerController
import player.core.domain.PlayerState
import player.core.domain.RepeatMode
import player.core.domain.Track
import player.designsystem.PlayerIcons
import player.features.spotify.rememberSpotifyLink

@Composable
internal fun NowPlayingScreen(state: PlayerState, actions: TrackActions) {
    val track = state.current
    if (track == null) {
        Column {
            TopBar("Tocando agora", actions.navigator)
            EmptyMessage("Nada na fila.")
        }
        return
    }
    val player = actions.player
    val isFavorite by actions.services.favorite.state.collectAsState()
    val openLink = rememberSpotifyLink()
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClick = actions.navigator::back) { Icon(PlayerIcons.Collapse, "Fechar o player") }
            Row {
                IconButton(onClick = { actions.navigator.open(Screen.Queue) }) { Icon(PlayerIcons.Queue, "Fila") }
                MoreMenu(
                    "Opções de ${track.title}",
                    if (track.isSpotify) listOf(MenuOption("Abrir no Spotify") { openLink(track.uri) })
                    else listOf(MenuOption("Adicionar à playlist") { actions.addToPlaylist(listOf(track)) }) + goTo(track, actions.navigator),
                )
            }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Artwork(track, Modifier.aspectRatio(1f).fillMaxSize(), corner = 16.dp, large = true)
        }
        Row(Modifier.fillMaxWidth().padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(track.artist ?: UNKNOWN_ARTIST, track.album).joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            isFavorite?.let { isFavorite -> IconButton(onClick = actions.services.favorite::toggle) {
                Icon(
                    if (isFavorite) PlayerIcons.Favorite else PlayerIcons.FavoriteOutline,
                    if (isFavorite) "Tirar das favoritas" else "Favoritar",
                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            } }
        }
        // O Spotify pede que as músicas dele tenham crédito e um caminho para o app dele.
        if (track.isSpotify) TextButton(onClick = { openLink(track.uri) }, Modifier.align(Alignment.Start)) { Text("Abrir no Spotify") }
        Progress(track, state, player)
        Row(
            Modifier.fillMaxWidth().padding(bottom = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModeButton(PlayerIcons.Shuffle, "Aleatório", if (state.shuffle) "Ligado" else "Desligado", state.shuffle) {
                player.setShuffle(!state.shuffle)
            }
            IconButton(onClick = player::previous) { Icon(PlayerIcons.Previous, "Anterior", Modifier.size(36.dp)) }
            FilledIconButton(onClick = player::togglePlayback, Modifier.size(72.dp)) {
                Icon(
                    if (state.isPlaying) PlayerIcons.Pause else PlayerIcons.Play,
                    if (state.isPlaying) "Pausar" else "Tocar",
                    Modifier.size(36.dp),
                )
            }
            IconButton(onClick = player::next) { Icon(PlayerIcons.Next, "Próxima", Modifier.size(36.dp)) }
            ModeButton(
                if (state.repeat == RepeatMode.ONE) PlayerIcons.RepeatOne else PlayerIcons.Repeat,
                "Repetir",
                when (state.repeat) {
                    RepeatMode.OFF -> "Desligado"
                    RepeatMode.ALL -> "Toda a fila"
                    RepeatMode.ONE -> "Só esta música"
                },
                state.repeat != RepeatMode.OFF,
            ) {
                player.setRepeat(
                    when (state.repeat) {
                        RepeatMode.OFF -> RepeatMode.ALL
                        RepeatMode.ALL -> RepeatMode.ONE
                        RepeatMode.ONE -> RepeatMode.OFF
                    },
                )
            }
        }
    }
}

@Composable
private fun ModeButton(icon: ImageVector, name: String, status: String, active: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, Modifier.semantics { stateDescription = status }) {
        Icon(icon, name, tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Progress(track: Track, state: PlayerState, player: PlayerController) {
    var position by remember { mutableLongStateOf(player.positionMs) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(state.queue.current?.id, state.isPlaying) {
        while (true) {
            // Os quadros param com a tela apagada, e esta leitura para junto.
            withFrameMillis { }
            position = player.positionMs
            delay(250)
        }
    }
    val duration = track.durationMs.coerceAtLeast(1).toFloat()
    Slider(
        value = dragging ?: position.toFloat().coerceIn(0f, duration),
        onValueChange = { dragging = it },
        onValueChangeFinished = {
            dragging?.let {
                player.seekTo(it.toLong())
                position = it.toLong()
            }
            dragging = null
        },
        valueRange = 0f..duration,
        modifier = Modifier.semantics {
            contentDescription = "Posição na música"
            stateDescription = "${clock(position)} de ${clock(track.durationMs)}"
        },
    )
    Row(Modifier.fillMaxWidth()) {
        Text(clock(dragging?.toLong() ?: position), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.weight(1f))
        Text(clock(track.durationMs), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun QueueScreen(state: PlayerState, actions: TrackActions) {
    val entries = state.queue.entries
    val list = rememberLazyListState(state.queue.index)
    Column {
        TopBar("Fila", actions.navigator) {
            if (entries.isNotEmpty() && state.canEditQueue) MoreMenu(
                "Opções da fila",
                listOf(MenuOption("Salvar em uma playlist") { actions.addToPlaylist(entries.map { it.track }) }),
            )
        }
        if (entries.isEmpty()) {
            EmptyMessage("Nada na fila.")
            return@Column
        }
        ReorderableList(
            items = entries,
            key = { it.id },
            onMove = actions.player::moveInQueue,
            modifier = Modifier.fillMaxSize(),
            state = list,
        ) { entry, rowModifier, handle ->
            TrackRow(entry.track, entry.id == state.queue.current?.id, { actions.player.skipTo(entry.id) }, rowModifier) {
                if (state.canEditQueue) {
                    IconButton(onClick = { actions.player.removeFromQueue(entry.id) }) {
                        Icon(PlayerIcons.Close, "Tirar ${entry.track.title} da fila")
                    }
                    DragHandle(entry.track, handle)
                }
            }
        }
    }
}
