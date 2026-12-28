package player.features

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import player.core.domain.LibraryIndex
import player.core.domain.PlayerState
import player.core.domain.Playlist
import player.core.domain.Track
import player.designsystem.PlayerIcons

@Composable
internal fun AccessRequest(access: LibraryAccess, request: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text("Suas músicas", style = MaterialTheme.typography.headlineMedium)
        Text("O player precisa da sua permissão para ler as músicas deste aparelho. Ele funciona sem internet, e nada sai do celular.")
        if (access == LibraryAccess.DENIED) {
            Text("A permissão foi negada. Ative \"Músicas e áudio\" nas permissões do app.")
        }
        Button(onClick = request) {
            Text(if (access == LibraryAccess.DENIED) "Abrir configurações" else "Permitir acesso às músicas")
        }
    }
}

private val TABS = listOf("Músicas", "Álbuns", "Artistas", "Playlists")

@Composable
internal fun LibraryScreen(index: LibraryIndex, reading: Boolean, state: PlayerState, favorites: Set<Long>, actions: TrackActions) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabStates = rememberSaveableStateHolder()
    Column {
        TopBar("Biblioteca", actions.navigator) {
            MoreMenu("Mais opções", listOf(MenuOption("Diagnóstico e equalizador") { actions.navigator.open(Screen.Diagnostics) }))
        }
        PrimaryTabRow(selectedTabIndex = tab) {
            TABS.forEachIndexed { i, name -> Tab(tab == i, onClick = { tab = i }, text = { Text(name, maxLines = 1) }) }
        }
        tabStates.SaveableStateProvider(tab) {
            when {
                index.tracks.isEmpty() && tab != 3 ->
                    EmptyMessage(
                        if (reading) "Lendo as músicas do aparelho…"
                        else "Nenhuma música encontrada neste aparelho. Copie arquivos para a pasta Music, e eles aparecem aqui.",
                    )
                tab == 0 -> AllTracks(index, state, favorites, actions)
                tab == 1 -> LazyColumn(Modifier.fillMaxSize()) {
                    items(index.albums, key = { it.id }) { album ->
                        CollectionRow(album.tracks.first(), album.title, album.artist ?: UNKNOWN_ARTIST) {
                            actions.navigator.open(Screen.AlbumDetail(album.id))
                        }
                    }
                }
                tab == 2 -> LazyColumn(Modifier.fillMaxSize()) {
                    items(index.artists, key = { it.name }) { artist ->
                        CollectionRow(artist.tracks.first(), artist.name, songs(artist.tracks.size)) {
                            actions.navigator.open(Screen.ArtistDetail(artist.name))
                        }
                    }
                }
                else -> Playlists(actions)
            }
        }
    }
}

@Composable
private fun AllTracks(index: LibraryIndex, state: PlayerState, favorites: Set<Long>, actions: TrackActions) {
    var query by rememberSaveable { mutableStateOf("") }
    val found = remember(index, query) { index.search(query) }
    Column {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Buscar música, artista ou álbum") },
            singleLine = true,
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(PlayerIcons.Close, "Limpar a busca") }
            },
        )
        if (found.isEmpty()) EmptyMessage("Nada encontrado para \"${query.trim()}\".")
        else TrackList(found, state, favorites, actions)
    }
}

@Composable
private fun TrackList(
    tracks: List<Track>,
    state: PlayerState,
    favorites: Set<Long>,
    actions: TrackActions,
    details: String? = null,
) {
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "header") { PlayButtons(tracks, actions, details) }
        itemsIndexed(tracks, key = { _, track -> track.id }) { i, track ->
            TrackRow(track, track.id == state.current?.id, onClick = { actions.player.play(tracks, i) }) {
                TrackMenu(track, track.id in favorites, actions)
            }
        }
    }
}

@Composable
private fun PlayButtons(tracks: List<Track>, actions: TrackActions, details: String?) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            listOfNotNull(details, songs(tracks.size), clock(tracks.sumOf { it.durationMs })).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { actions.player.play(tracks, 0, shuffle = false) }) { Text("Tocar") }
            OutlinedButton(onClick = { actions.player.play(tracks, tracks.indices.random(), shuffle = true) }) { Text("Aleatório") }
        }
    }
}

@Composable
private fun CollectionRow(cover: Track?, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(cover, Modifier.size(56.dp))
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Playlists(actions: TrackActions) {
    val playlists by actions.services.playlists.observeAll().collectOnce(null as List<Playlist>?)
    var creating by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize()) {
        item { SimpleRow("Favoritas") { actions.navigator.open(Screen.Favorites) } }
        item { SimpleRow("Tocadas recentemente") { actions.navigator.open(Screen.Recent) } }
        item { SimpleRow("Mais tocadas") { actions.navigator.open(Screen.MostPlayed) } }
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Suas playlists", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = { creating = true }) { Text("Nova playlist") }
            }
        }
        items(playlists.orEmpty(), key = { it.id }) { playlist ->
            SimpleRow(playlist.name, songs(playlist.trackCount)) { actions.navigator.open(Screen.PlaylistDetail(playlist.id)) }
        }
        if (playlists?.isEmpty() == true) item {
            Text("Você ainda não criou nenhuma.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (creating) NameDialog("Nova playlist", "", "Criar", onDismiss = { creating = false }) { name ->
        actions.run { actions.services.playlists.create(name) }
    }
}

@Composable
private fun SimpleRow(title: String, detail: String? = null, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp)) {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail != null) {
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Álbum, artista, playlist, favoritas ou histórico. */
@Composable
internal fun CollectionScreen(
    screen: Screen,
    index: LibraryIndex,
    state: PlayerState,
    favorites: Set<Long>,
    actions: TrackActions,
) {
    val services = actions.services
    Column {
        when (screen) {
            is Screen.AlbumDetail -> {
                val album = remember(index, screen) { index.albums.firstOrNull { it.id == screen.id } }
                TracksPage(
                    album?.title ?: "Álbum", album?.tracks.orEmpty(), "Este álbum não está mais no aparelho.",
                    state, favorites, actions, listOfNotNull(album?.artist ?: UNKNOWN_ARTIST, album?.year?.toString()).joinToString(" · "),
                )
            }
            is Screen.ArtistDetail -> {
                val artist = remember(index, screen) { index.artist(screen.name) }
                TracksPage(screen.name, artist?.tracks.orEmpty(), "Este artista não está mais no aparelho.", state, favorites, actions)
            }
            is Screen.PlaylistDetail -> PlaylistPage(screen.id, index, state, favorites, actions)
            Screen.Favorites -> {
                val ids by services.favorites.observe().collectOnce(null as List<Long>?)
                IdsPage("Favoritas", ids, index, "As músicas que você favoritar aparecem aqui.", state, favorites, actions)
            }
            Screen.Recent -> {
                val ids by services.history.observeRecent().collectOnce(null as List<Long>?)
                IdsPage("Tocadas recentemente", ids, index, HISTORY_EMPTY, state, favorites, actions, clearHistory(actions))
            }
            Screen.MostPlayed -> {
                val ids by services.history.observeMostPlayed().collectOnce(null as List<Long>?)
                IdsPage("Mais tocadas", ids, index, HISTORY_EMPTY, state, favorites, actions, clearHistory(actions))
            }
            else -> Unit
        }
    }
}

private const val HISTORY_EMPTY = "Uma música entra aqui depois de tocar por 30 segundos. O histórico fica só neste aparelho."

private fun clearHistory(actions: TrackActions) =
    MenuOption("Apagar histórico") { actions.run { actions.services.history.clear() } }

@Composable
private fun IdsPage(
    title: String,
    ids: List<Long>?,
    index: LibraryIndex,
    empty: String,
    state: PlayerState,
    favorites: Set<Long>,
    actions: TrackActions,
    extra: MenuOption? = null,
) {
    // Nulo é "ainda lendo": mostrar a mensagem de vazio piscaria na tela.
    val tracks = remember(ids, index) { ids?.let(index::tracks) }
    if (tracks == null) TopBar(title, actions.navigator)
    else TracksPage(title, tracks, empty, state, favorites, actions, extra = extra)
}

@Composable
private fun TracksPage(
    title: String,
    tracks: List<Track>,
    empty: String,
    state: PlayerState,
    favorites: Set<Long>,
    actions: TrackActions,
    details: String? = null,
    extra: MenuOption? = null,
) {
    TopBar(title, actions.navigator) {
        if (tracks.isNotEmpty()) MoreMenu("Opções da lista", listMenu(tracks, actions) + listOfNotNull(extra))
    }
    if (tracks.isEmpty()) EmptyMessage(empty) else TrackList(tracks, state, favorites, actions, details)
}

private fun listMenu(tracks: List<Track>, actions: TrackActions) = listOf(
    MenuOption("Tocar em seguida") { actions.player.playNext(tracks) },
    MenuOption("Adicionar à fila") { actions.player.addToQueue(tracks) },
    MenuOption("Adicionar à playlist") { actions.addToPlaylist(tracks) },
)

@Composable
private fun PlaylistPage(
    playlistId: Long,
    index: LibraryIndex,
    state: PlayerState,
    favorites: Set<Long>,
    actions: TrackActions,
) {
    val playlists = actions.services.playlists
    val all by playlists.observeAll().collectOnce(null as List<Playlist>?)
    val ids by playlists.observeTracks(playlistId).collectOnce(null as List<Long>?, playlistId)
    val name = all?.firstOrNull { it.id == playlistId }?.name.orEmpty()
    val tracks = remember(ids, index) { ids?.let(index::tracks) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    TopBar(name, actions.navigator) {
        MoreMenu(
            "Opções da playlist",
            (if (tracks.isNullOrEmpty()) emptyList() else listMenu(tracks, actions)) + listOf(
                MenuOption("Renomear") { renaming = true },
                MenuOption("Excluir playlist") { deleting = true },
            ),
        )
    }
    when {
        tracks == null -> Unit
        tracks.isEmpty() -> EmptyMessage("Playlist vazia. Use o menu de uma música para adicionar.")
        else -> ReorderableList(
            items = tracks,
            key = { it.id },
            onMove = { from, to ->
                // A posição é dada pela vizinha, porque a playlist pode ter músicas fora do aparelho agora.
                val rest = tracks.toMutableList().apply { removeAt(from) }
                actions.run { playlists.move(playlistId, tracks[from].id, rest.getOrNull(to)?.id) }
            },
            modifier = Modifier.fillMaxSize(),
            header = { PlayButtons(tracks, actions, null) },
        ) { track, rowModifier, handle ->
            TrackRow(track, track.id == state.current?.id, { actions.player.play(tracks, tracks.indexOf(track)) }, rowModifier) {
                TrackMenu(
                    track, track.id in favorites, actions,
                    listOf(MenuOption("Tirar da playlist") { actions.run { playlists.remove(playlistId, track.id) } }),
                )
                DragHandle(track, handle)
            }
        }
    }
    if (renaming) NameDialog("Renomear playlist", name, "Salvar", onDismiss = { renaming = false }) { newName ->
        actions.run { playlists.rename(playlistId, newName) }
    }
    if (deleting) ConfirmDialog(
        "Excluir \"$name\"?", "As músicas continuam no aparelho.", "Excluir", onDismiss = { deleting = false },
    ) {
        actions.navigator.back()
        actions.run { playlists.delete(playlistId) }
    }
}
