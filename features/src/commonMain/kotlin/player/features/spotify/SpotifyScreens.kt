package player.features.spotify

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveable
import player.designsystem.Choices
import player.features.Hero
import player.features.HeroItem
import kotlinx.coroutines.delay
import player.core.domain.PlayerState
import player.core.domain.SpotifyCollection
import player.core.domain.SpotifyException
import player.core.domain.SpotifyEngine
import player.core.domain.SpotifyPlayer
import player.core.domain.SpotifySearch
import player.core.domain.SpotifyState
import player.core.domain.Track
import player.designsystem.DetailText
import player.designsystem.LookButton
import player.designsystem.Place
import player.designsystem.PullRefresh
import player.designsystem.Waiting
import player.designsystem.cardSurface
import player.designsystem.look
import player.features.Cover
import player.features.CoverCard
import player.features.CoverSize
import player.features.EmptyMessage
import player.features.ItemRow
import player.features.ListHeader
import player.features.MenuOption
import player.features.MoreMenu
import player.features.Navigator
import player.features.Screen
import player.features.SectionTitle
import player.features.TopBar
import player.features.TrackActions
import player.features.TrackRow
import player.features.coverShape
import player.features.listPadding
import player.features.songs

@Composable
internal fun SpotifyContent(screen: Screen, state: PlayerState, actions: TrackActions, browser: SpotifyBrowser, pair: () -> Unit) {
    val account by actions.services.spotify.state.collectAsState()
    val navigator = actions.navigator
    // Dá para navegar antes de o som estar pronto. Ao tocar, o app leva ao que falta.
    val player = rememberPlayback(actions, account)
    Column {
        when {
            // O preparo completo, aberto na primeira vez, continua na mesma tela depois do login.
            !account.signedIn && screen != Screen.SpotifySetup -> {
                TopBar("Entrar no Spotify", navigator)
                SpotifySetup(actions.services.spotify, pair, signInOnly = true, Modifier.weight(1f))
            }
            screen == Screen.SpotifySetup -> {
                TopBar("Conta e som do Spotify", navigator)
                SpotifySetup(actions.services.spotify, pair, signInOnly = false, Modifier.weight(1f))
            }
            screen is Screen.SpotifyDetail -> Detail(screen.collection, state, actions, browser, player)
            screen == Screen.SpotifySaved -> {
                TopBar("Músicas curtidas", navigator)
                // O Spotify não aceita "curtidas" como lista: vão as já carregadas, a partir da escolhida.
                Tracks(
                    browser.saved, state, actions, player,
                    playAll = { shuffle -> player.tracks(if (shuffle) browser.saved.items.shuffled() else browser.saved.items.toList(), 0) },
                    playFrom = { player.tracks(browser.saved.items.toList(), it) },
                )
            }
            screen == Screen.SpotifyPlaylists -> {
                TopBar("Suas playlists", navigator)
                Collections(browser.playlists, "Nenhuma playlist na sua conta.", navigator)
            }
            screen == Screen.SpotifyAlbums -> {
                TopBar("Seus álbuns", navigator)
                Collections(browser.albums, "Nenhum álbum salvo na sua conta.", navigator)
            }
            screen == Screen.SpotifyNews -> NewsScreen(navigator, browser)
            screen == Screen.SpotifyRadio -> RadioScreen(state, navigator, browser, player)
            screen == Screen.SpotifyPeople -> PeopleScreen(state, account, actions, browser, player)
            else -> Home(state, account, actions, browser, player)
        }
    }
}

@Composable
private fun rememberPlayback(actions: TrackActions, account: SpotifyState) = remember(actions, account.canPlay) {
    Playback(actions.services.spotifyPlayer, account.canPlay) { actions.navigator.open(Screen.SpotifySetup) }
}

internal class Playback(private val player: SpotifyPlayer, private val ready: Boolean, private val prepare: () -> Unit) {
    fun tracks(tracks: List<Track>, first: Int) = if (ready) player.play(tracks, first, shuffle = false) else prepare()
    fun collection(collection: SpotifyCollection, first: Track? = null, shuffle: Boolean = false) =
        if (ready) player.playCollection(collection, first, shuffle) else prepare()
    fun radio(track: Track) = if (ready) player.playRadio(track) else prepare()
    fun radioOf(artist: SpotifyCollection, browser: SpotifyBrowser) = if (ready) browser.tune(artist, player::playRadio) else prepare()
    fun queue(track: Track) = if (ready) player.addToQueue(listOf(track)) else prepare()
}

@Composable
private fun Home(state: PlayerState, account: SpotifyState, actions: TrackActions, browser: SpotifyBrowser, player: Playback) {
    val navigator = actions.navigator
    val home = browser.home
    var filter by rememberSaveable { mutableStateOf(HomeFilter.ALL) }

    TopBar("VoltzMusic", navigator, above = { DetailText(listOfNotNull("Spotify", home?.name).joinToString(" · ")) })
    if (home != null) Choices(HomeFilter.entries, filter, { it.label }, { filter = it }, Modifier.padding(horizontal = look.margin).padding(bottom = 6.dp), tabs = true)
    PullRefresh(browser.refreshing, browser::refresh) { HomeList(state, account, actions, browser, player, filter) }
}

@Composable
private fun HomeList(state: PlayerState, account: SpotifyState, actions: TrackActions, browser: SpotifyBrowser, player: Playback, filter: HomeFilter) {
    val navigator = actions.navigator
    val links = LocalUriHandler.current
    val home = browser.home
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
        val daysLeft = account.daysLeft.takeIf { account.engine == SpotifyEngine.SOLOIST }
        when {
            !account.canPlay -> item(key = "som") { Notice("Falta preparar o som para tocar aqui.", "Preparar") { navigator.open(Screen.SpotifySetup) } }
            daysLeft != null && daysLeft <= WARN_DAYS ->
                item(key = "som") { Notice("O Soloist vence em $daysLeft dias.", "Atualizar") { navigator.open(Screen.SpotifySetup) } }
        }
        if (account.needsNewSignIn) item(key = "acesso") {
            Notice("Entre de novo para ver o que você tocou e mais ouve.", "Entrar") { actions.services.spotify.signInUrl()?.let(links::openUri) }
        }
        account.error?.let { message -> item(key = "erro da conta") { Notice(message, "Fechar", actions.services.spotify::dismissError) } }
        browser.homeError?.let { message -> item(key = "erro") { Failure(message, browser::loadHome) } }
        if (home == null) {
            if (browser.homeError == null) item(key = "carregando") { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { Waiting() } }
            return@LazyColumn
        }
        val all = filter == HomeFilter.ALL
        if (all && home.recent.isNotEmpty()) item(key = "destaque") {
            SectionTitle("Tocadas recentemente")
            Hero(home.recent.take(10).map { album -> HeroItem(Cover(album.uri, album.coverUrl), album.title, album.detail) { navigator.open(Screen.SpotifyDetail(album)) } })
        }
        if (all || filter == HomeFilter.FOR_YOU) {
            carousel(home.name?.let { "Feito para $it" } ?: "Feito para você", home.madeForYou, navigator, CoverWidth.BIG)
            carousel("Álbuns com as músicas que você adora", home.lovedAlbums, navigator)
        }
        if (all || filter == HomeFilter.ARTISTS) carousel("Seus artistas mais ouvidos", home.topArtists, navigator, CoverWidth.BIG)
        if (all || filter == HomeFilter.PLAYLISTS) {
            item(key = "curtidas") { SectionTitle("Músicas curtidas", "Abrir") { navigator.open(Screen.SpotifySaved) } }
            carousel("Suas playlists", home.playlists, navigator, if (all) CoverWidth.NORMAL else CoverWidth.BIG) { navigator.open(Screen.SpotifyPlaylists) }
        }
        if (all || filter == HomeFilter.ALBUMS) carousel("Seus álbuns", home.albums, navigator, CoverWidth.BIG) { navigator.open(Screen.SpotifyAlbums) }
        if (!all && filter != HomeFilter.FOR_YOU) return@LazyColumn
        if (home.topTracks.isNotEmpty()) item(key = "mais ouvidas") { SectionTitle("Suas mais ouvidas no mês") }
        itemsIndexed(home.topTracks) { i, track ->
            SpotifyTrackRow(track, state, player, Place.of(i, home.topTracks.size)) { player.tracks(home.topTracks, i) }
        }
    }
}

private enum class HomeFilter(val label: String) { ALL("Tudo"), FOR_YOU("Para você"), ARTISTS("Artistas"), PLAYLISTS("Playlists"), ALBUMS("Álbuns") }

internal enum class CoverWidth(val size: Dp) { NORMAL(172.dp), BIG(224.dp) }

internal fun LazyListScope.carousel(title: String, items: List<SpotifyCollection>, navigator: Navigator, width: CoverWidth = CoverWidth.NORMAL, all: (() -> Unit)? = null) {
    if (items.isEmpty()) return
    item(key = title) { SectionTitle(title, "Ver tudo".takeIf { all != null }, all ?: {}) }
    carouselRow("$title capas", items, navigator, width)
}

internal fun LazyListScope.carouselRow(key: String, items: List<SpotifyCollection>, navigator: Navigator, width: CoverWidth) {
    item(key = key) {
        LazyRow(contentPadding = PaddingValues(horizontal = look.margin), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.uri }) { collection ->
                CoverCard(Cover(collection.uri, collection.coverUrl), collection.title, collection.detail?.takeIf { !collection.isArtist }, Modifier.width(width.size)) {
                    navigator.open(Screen.SpotifyDetail(collection))
                }
            }
        }
    }
}

@Composable
private fun Detail(collection: SpotifyCollection, state: PlayerState, actions: TrackActions, browser: SpotifyBrowser, player: Playback) {
    val openLink = rememberSpotifyLink()
    TopBar(collection.title, actions.navigator) {
        MoreMenu("Opções da lista", listOf(MenuOption("Abrir no Spotify") { openLink(collection.uri) }))
    }
    if (collection.isArtist) return Collections(browser.albumsOf(collection), "Nenhum álbum encontrado.", actions.navigator) {
        Header(collection, collection.detail) { player.collection(collection, shuffle = it) }
    }
    val list = browser.tracks(collection)
    Tracks(
        list, state, actions, player, collection,
        playAll = { player.collection(collection, shuffle = it) },
        playFrom = { player.collection(collection, list.items[it]) },
    )
}

@Composable
private fun Header(collection: SpotifyCollection?, detail: String?, play: ((shuffle: Boolean) -> Unit)?) = ListHeader(
    collection?.coverUrl?.let { Cover(collection.uri, it) }, listOfNotNull(detail, "Spotify").distinct().joinToString(" · "), play,
)

@Composable
private fun Collections(list: PagedList<SpotifyCollection>, empty: String, navigator: Navigator, header: @Composable () -> Unit = {}) {
    LaunchedEffect(list) { if (list.total == null) list.more() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
        item(key = "topo") { header() }
        itemsIndexed(list.items) { i, collection ->
            if (i == list.items.lastIndex) LaunchedEffect(list.items.size) { list.more() }
            CollectionRow(collection, navigator, Place.of(i, list.items.size))
        }
        item(key = "fim") {
            ListStatus(list)
            if (list.complete && list.items.isEmpty()) EmptyMessage(empty)
        }
    }
}

@Composable
private fun Notice(message: String, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = look.margin, vertical = 4.dp).cardSurface().padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f).padding(vertical = 12.dp))
        TextButton(onClick = onClick) { Text(action) }
    }
}

/** A busca no Spotify. */
@Composable
internal fun SpotifyResults(query: String, state: PlayerState, actions: TrackActions, browser: SpotifyBrowser) {
    if (query.isBlank()) return EmptyMessage("Busque qualquer música do Spotify.")
    val account by actions.services.spotify.state.collectAsState()
    val player = rememberPlayback(actions, account)
    var found by remember { mutableStateOf<SpotifySearch?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(query, attempt) {
        // Espera a pessoa parar de digitar, para não gastar a cota de pedidos.
        delay(450)
        error = null
        try {
            found = browser.catalog.search(query)
        } catch (e: SpotifyException) {
            error = e.message
        }
    }
    val result = found
    when {
        error != null -> Failure(error.orEmpty()) { attempt++ }
        result == null -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { Waiting() }
        result == SpotifySearch() -> EmptyMessage("Nada encontrado para \"${query.trim()}\".")
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
            if (result.tracks.isNotEmpty()) item { SectionTitle("Músicas") }
            itemsIndexed(result.tracks) { i, track ->
                SpotifyTrackRow(track, state, player, Place.of(i, result.tracks.size)) { player.tracks(result.tracks, i) }
            }
            if (result.artists.isNotEmpty()) item { SectionTitle("Artistas") }
            itemsIndexed(result.artists) { i, artist -> CollectionRow(artist, actions.navigator, Place.of(i, result.artists.size)) }
            if (result.albums.isNotEmpty()) item { SectionTitle("Álbuns") }
            itemsIndexed(result.albums) { i, album -> CollectionRow(album, actions.navigator, Place.of(i, result.albums.size)) }
            if (result.playlists.isNotEmpty()) item { SectionTitle("Playlists") }
            itemsIndexed(result.playlists) { i, playlist -> CollectionRow(playlist, actions.navigator, Place.of(i, result.playlists.size)) }
        }
    }
}

@Composable
private fun Tracks(
    list: PagedList<Track>,
    state: PlayerState,
    actions: TrackActions,
    player: Playback,
    collection: SpotifyCollection? = null,
    playAll: (shuffle: Boolean) -> Unit,
    playFrom: (Int) -> Unit,
) {
    LaunchedEffect(list) { if (list.total == null) list.more() }
    val nothing = list.complete && list.items.isEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
        item(key = "topo") {
            val total = list.total?.takeIf { it > 0 }?.let(::songs)
            Header(collection, listOfNotNull(collection?.detail, total).joinToString(" · ").ifEmpty { null }, playAll.takeIf { collection != null || list.items.isNotEmpty() })
        }
        itemsIndexed(list.items) { i, track ->
            if (i == list.items.lastIndex - 10 || i == list.items.lastIndex) LaunchedEffect(list.items.size) { list.more() }
            SpotifyTrackRow(track, state, player, Place.of(i, list.items.size)) { playFrom(i) }
        }
        item(key = "fim") {
            ListStatus(list)
            if (nothing) EmptyMessage(
                if (collection == null) "Nenhuma música curtida ainda."
                else "O Spotify não mostra as músicas desta lista a outros apps. Toque em Tocar para ouvi-la.",
            )
        }
    }
}

@Composable
internal fun SpotifyTrackRow(track: Track, state: PlayerState, player: Playback, place: Place, onClick: () -> Unit) {
    val openLink = rememberSpotifyLink()
    TrackRow(track, track.uri == state.current?.uri, onClick, place = place) {
        MoreMenu(
            "Opções de ${track.title}",
            listOf(
                MenuOption("Adicionar à fila") { player.queue(track) },
                MenuOption("Começar uma rádio") { player.radio(track) },
                MenuOption("Abrir no Spotify") { openLink(track.uri) },
            ),
        )
    }
}

@Composable
private fun CollectionRow(collection: SpotifyCollection, navigator: Navigator, place: Place) = ItemRow(
    Cover(collection.uri, collection.coverUrl), coverShape(CoverSize.ROW, spotify = true), collection.title, collection.detail,
    place = place, onClick = { navigator.open(Screen.SpotifyDetail(collection)) },
)

@Composable
private fun ListStatus(list: PagedList<*>) {
    list.error?.let { Failure(it, list::more) }
    if (list.loading) Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { Waiting() }
}

@Composable
internal fun Failure(message: String, retry: (() -> Unit)?) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, color = MaterialTheme.colorScheme.error)
        if (retry != null) LookButton("Tentar de novo", retry, main = false)
    }
}

private const val WARN_DAYS = 14
