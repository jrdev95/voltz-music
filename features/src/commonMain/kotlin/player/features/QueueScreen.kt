package player.features

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import player.core.domain.PlayerState
import player.designsystem.PlayerIcons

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
            contentPadding = listPadding(),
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
