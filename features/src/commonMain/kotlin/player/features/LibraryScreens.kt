package player.features

import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import player.core.domain.Album
import player.core.domain.Folder
import player.core.domain.LibraryIndex
import player.core.domain.PlayerState
import player.core.domain.Playlist
import player.core.domain.Track
import player.designsystem.AppTheme
import player.designsystem.Choices
import player.designsystem.DetailText
import player.designsystem.LookButton
import player.designsystem.Place
import player.designsystem.PlayerIcons
import player.designsystem.Waiting
import player.designsystem.WithContentColor
import player.designsystem.look
import player.designsystem.rowSurface

@Composable
internal fun AccessRequest(access: LibraryAccess, request: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp).padding(bottom = LocalBottomSpace.current),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text("Suas músicas", style = look.type.title)
        Text("O player precisa da sua permissão para ler as músicas deste aparelho. Ele funciona sem internet, e nada sai do celular.")
        if (access == LibraryAccess.DENIED) {
            Text("A permissão foi negada. Ative \"Músicas e áudio\" nas permissões do app.")
        }
        LookButton(if (access == LibraryAccess.DENIED) "Abrir configurações" else "Permitir acesso às músicas", request)
    }
}

private val TABS = listOf("Músicas", "Pastas", "Álbuns", "Artistas", "Playlists")

/** O título da área local, com a troca para o Spotify. */
@Composable
internal fun LibraryScreen(index: LibraryIndex, reading: Boolean, state: PlayerState, favorites: Set<Long>, actions: TrackActions) {
    val pager = rememberPagerState { TABS.size }
    val scope = rememberCoroutineScope()
    Column {
        TopBar("Celular", actions.navigator)
        Choices(
            TABS, TABS[pager.targetPage], { it }, { scope.launch { pager.animateScrollToPage(TABS.indexOf(it), animationSpec = PAGE) } },
            Modifier.padding(horizontal = look.margin).padding(bottom = 6.dp), tabs = true,
        )
        // Dá para trocar de aba arrastando para o lado.
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { TABS[it] }) { page ->
            when {
                index.tracks.isEmpty() && TABS[page] != "Playlists" ->
                    if (reading) Box(Modifier.fillMaxSize().padding(bottom = LocalBottomSpace.current), Alignment.Center) { Waiting() }
                    else EmptyMessage("Nenhuma música encontrada neste aparelho. Copie arquivos para a pasta Music, e eles aparecem aqui.")
                else -> LibraryPage(TABS[page], index, state, favorites, actions)
            }
        }
    }
}

private val PAGE = spring<Float>(1f, 320f)

@Composable
private fun LibraryPage(tab: String, index: LibraryIndex, state: PlayerState, favorites: Set<Long>, actions: TrackActions) {
    when (tab) {
        "Músicas" -> TrackList(index.tracks, state, favorites, actions) { Newest(index, actions) }
        "Pastas" -> LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
            itemsIndexed(index.folders, key = { _, folder -> folder.path }) { i, folder ->
                FolderRow(folder, Place.of(i, index.folders.size)) { actions.navigator.open(Screen.FolderDetail(folder.path)) }
            }
        }
        "Álbuns" -> LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(look.margin, 8.dp, look.margin, LocalBottomSpace.current + 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(index.albums, key = { it.id }) { album ->
                CoverCard(album.tracks.first().cover(), album.title, album.artist ?: UNKNOWN_ARTIST, Modifier) {
                    actions.navigator.open(Screen.AlbumDetail(album.id))
                }
            }
        }
        "Artistas" -> LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
            itemsIndexed(index.artists, key = { _, artist -> artist.name }) { i, artist ->
                ItemRow(
                    artist.tracks.first().cover(), CircleShape, artist.name, songs(artist.tracks.size),
                    place = Place.of(i, index.artists.size), onClick = { actions.navigator.open(Screen.ArtistDetail(artist.name)) },
                )
            }
        }
        else -> Playlists(actions)
    }
}

@Composable
private fun FolderRow(folder: Folder, place: Place, onClick: () -> Unit) {
    val look = look
    Row(
        Modifier.fillMaxWidth().rowSurface(place, active = false).clickable(onClick = onClick).heightIn(min = 72.dp)
            .padding(start = if (look.theme == AppTheme.NOTHING) 0.dp else 9.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(coverShape(CoverSize.ROW, spotify = false)).background(if (look.theme == AppTheme.MATERIAL) look.colors.second else look.colors.cardHigh), Alignment.Center) {
            Icon(PlayerIcons.FolderFilled, null, Modifier.size(26.dp), tint = if (look.theme == AppTheme.MATERIAL) look.colors.onSecond else look.colors.text)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(folder.name, style = look.type.item, maxLines = 1, overflow = TextOverflow.Ellipsis)
            DetailText(listOf(songs(folder.tracks.size), folder.parent).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 2.dp))
        }
    }
}

/** O alto da lista de músicas: a contagem em pontos, no Nothing, e os álbuns que chegaram por último. */
@Composable
private fun Newest(index: LibraryIndex, actions: TrackActions) {
    val look = look
    val newest = remember(index) {
        index.albums.sortedByDescending { album -> album.tracks.maxOf { it.addedAtSeconds } }.take(10)
    }
    fun open(album: Album) = actions.navigator.open(Screen.AlbumDetail(album.id))
    if (look.theme == AppTheme.NOTHING) {
        val count = index.tracks.size.toString()
        Text(
            count, Modifier.padding(start = 16.dp).semantics { contentDescription = songs(index.tracks.size) },
            style = look.type.dots.copy(fontSize = if (count.length > 4) 96.sp else 124.sp, lineHeight = 0.86.em), maxLines = 1, softWrap = false,
        )
    }
    if (newest.size < 2) return
    SectionTitle("Adicionados há pouco")
    if (look.theme == AppTheme.MATERIAL) return NewestCarousel(newest, ::open)
    LazyRow(contentPadding = PaddingValues(horizontal = look.margin), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(newest, key = { it.id }) { album ->
            CoverCard(album.tracks.first().cover(), album.title, album.artist, Modifier.width(if (look.theme == AppTheme.HYPER) 188.dp else 140.dp)) { open(album) }
        }
    }
}

/** O carrossel do Material: a primeira capa é grande, e as outras crescem ao chegar perto. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewestCarousel(albums: List<Album>, open: (Album) -> Unit) {
    HorizontalMultiBrowseCarousel(
        rememberCarouselState { albums.size }, preferredItemWidth = 212.dp, Modifier.fillMaxWidth().height(180.dp),
        itemSpacing = 8.dp, contentPadding = PaddingValues(horizontal = 16.dp),
    ) { i ->
        val album = albums[i]
        Column(Modifier.fillMaxSize().maskClip(RoundedCornerShape(30.dp)).background(look.colors.second).clickable(onClickLabel = album.title) { open(album) }) {
            Artwork(album.tracks.first().cover(), Modifier.fillMaxWidth().weight(1f), CoverSize.CARD, RectangleShape)
            WithContentColor(look.colors.onSecond) {
                // O nome só cabe na capa aberta.
                Column(
                    Modifier.height(60.dp).requiredWidth(200.dp).graphicsLayer {
                        val info = carouselItemDrawInfo
                        alpha = ((info.size / info.maxSize.coerceAtLeast(1f)) * 3 - 2).coerceIn(0f, 1f)
                    }.padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(album.title, style = look.type.item, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    DetailText(album.artist ?: UNKNOWN_ARTIST, color = look.colors.onSecond)
                }
            }
        }
    }
}

/** A busca nas músicas do aparelho. */
@Composable
internal fun LocalResults(query: String, index: LibraryIndex, state: PlayerState, favorites: Set<Long>, actions: TrackActions) {
    val found = remember(index, query) { if (query.isBlank()) emptyList() else index.search(query) }
    when {
        query.isBlank() -> EmptyMessage("Busque entre ${songs(index.tracks.size)} deste celular.")
        found.isEmpty() -> EmptyMessage("Nada encontrado para \"${query.trim()}\".")
        else -> TrackList(found, state, favorites, actions)
    }
}

@Composable
private fun TrackList(
    tracks: List<Track>,
    state: PlayerState,
    favorites: Set<Long>,
    actions: TrackActions,
    details: String? = null,
    cover: Cover? = null,
    top: (@Composable () -> Unit)? = null,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
        if (top != null) item(key = "top") { Column { top() } }
        item(key = "header") { PlayButtons(tracks, actions, details, cover) }
        itemsIndexed(tracks, key = { _, track -> track.id }) { i, track ->
            TrackRow(track, track.id == state.current?.id, { actions.player.play(tracks, i) }, place = Place.of(i, tracks.size)) {
                TrackMenu(track, track.id in favorites, actions)
            }
        }
    }
}

@Composable
private fun PlayButtons(tracks: List<Track>, actions: TrackActions, details: String?, cover: Cover? = null) =
    ListHeader(cover, listOfNotNull(details, songs(tracks.size), clock(tracks.sumOf { it.durationMs })).joinToString(" · ")) { shuffle ->
        actions.player.play(tracks, if (shuffle) tracks.indices.random() else 0, shuffle)
    }

/** Capa, contagem e os botões de tocar, no começo das listas. */
@Composable
internal fun ListHeader(cover: Cover?, detail: String, play: ((shuffle: Boolean) -> Unit)?) {
    val look = look
    Row(
        Modifier.fillMaxWidth().padding(horizontal = look.margin, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (cover != null) Artwork(cover, Modifier.size(124.dp), CoverSize.CARD)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DetailText(detail, maxLines = 3)
            if (play != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LookButton("Tocar", { play(false) }, icon = PlayerIcons.Play)
                LookButton("Aleatório", { play(true) }, main = false, icon = PlayerIcons.Shuffle)
            }
        }
    }
}

@Composable
private fun Playlists(actions: TrackActions) {
    val playlists by actions.services.playlists.observeAll().collectOnce(null as List<Playlist>?)
    var creating by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
        val own = listOf(
            Triple("Favoritas", Screen.Favorites, 0), Triple("Tocadas recentemente", Screen.Recent, 1), Triple("Mais tocadas", Screen.MostPlayed, 2),
        )
        items(own, key = { it.first }) { (name, screen, i) -> SimpleRow(name, place = Place.of(i, own.size)) { actions.navigator.open(screen) } }
        item { SectionTitle("Suas playlists", "Nova playlist") { creating = true } }
        itemsIndexed(playlists.orEmpty(), key = { _, it -> it.id }) { i, playlist ->
            SimpleRow(playlist.name, songs(playlist.trackCount), Place.of(i, playlists.orEmpty().size)) { actions.navigator.open(Screen.PlaylistDetail(playlist.id)) }
        }
        if (playlists?.isEmpty() == true) item {
            Text("Você ainda não criou nenhuma.", Modifier.padding(horizontal = look.margin + 2.dp), color = look.colors.muted)
        }
    }
    if (creating) NameDialog("Nova playlist", "", "Criar", onDismiss = { creating = false }) { name ->
        actions.run { actions.services.playlists.create(name) }
    }
}

@Composable
internal fun SimpleRow(title: String, detail: String? = null, place: Place = Place.MIDDLE, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().rowSurface(place, active = false).clickable(onClick = onClick).heightIn(min = 60.dp)
            .padding(horizontal = if (look.theme == AppTheme.NOTHING) 0.dp else 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = look.type.item, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail != null) DetailText(detail, Modifier.padding(top = 2.dp))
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
                    cover = album?.tracks?.firstOrNull()?.cover(),
                )
            }
            is Screen.ArtistDetail -> {
                val artist = remember(index, screen) { index.artist(screen.name) }
                TracksPage(screen.name, artist?.tracks.orEmpty(), "Este artista não está mais no aparelho.", state, favorites, actions)
            }
            is Screen.FolderDetail -> {
                val folder = remember(index, screen) { index.folders.firstOrNull { it.path == screen.path } }
                TracksPage(folder?.name ?: "Pasta", folder?.tracks.orEmpty(), "Esta pasta não tem mais músicas.", state, favorites, actions)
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
    cover: Cover? = null,
) {
    TopBar(title, actions.navigator) {
        if (tracks.isNotEmpty()) MoreMenu("Opções da lista", listMenu(tracks, actions) + listOfNotNull(extra))
    }
    if (tracks.isEmpty()) EmptyMessage(empty) else TrackList(tracks, state, favorites, actions, details, cover)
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
            contentPadding = listPadding(),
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
