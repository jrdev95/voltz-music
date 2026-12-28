package player.features.spotify

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import player.core.domain.PlayerState
import player.core.domain.SpotifyCollection
import player.core.domain.SpotifyException
import player.core.domain.SpotifySearch
import player.core.domain.Track
import player.designsystem.PlayerIcons
import player.features.Artwork
import player.features.Cover
import player.features.EmptyMessage
import player.features.MenuOption
import player.features.MoreMenu
import player.features.Navigator
import player.features.Screen
import player.features.TopBar
import player.features.TrackActions
import player.features.TrackRow
import player.features.songs

@Composable
internal fun SpotifyContent(screen: Screen, state: PlayerState, actions: TrackActions, browser: SpotifyBrowser, pair: () -> Unit) {
    val account by actions.services.spotify.state.collectAsState()
    val player = actions.services.spotifyPlayer
    Column {
        when {
            screen == Screen.SpotifySetup || !account.isReady -> {
                TopBar(if (screen == Screen.SpotifySetup) "Conta do Spotify" else "Spotify", actions.navigator)
                SpotifySetup(actions.services.spotify, pair, Modifier.weight(1f))
            }
            screen is Screen.SpotifyDetail -> {
                val openLink = rememberSpotifyLink()
                TopBar(screen.collection.title, actions.navigator) {
                    MoreMenu("Opções da lista", listOf(MenuOption("Abrir no Spotify") { openLink(screen.collection.uri) }))
                }
                val list = browser.tracks(screen.collection)
                Tracks(
                    list, state, actions,
                    cover = Cover(screen.collection.uri, screen.collection.coverUrl),
                    detail = screen.collection.detail,
                    playAll = { shuffle -> player.playCollection(screen.collection, shuffle = shuffle) },
                    playFrom = { player.playCollection(screen.collection, list.items[it]) },
                )
            }
            screen == Screen.SpotifySaved -> {
                TopBar("Músicas curtidas", actions.navigator)
                // O Spotify não aceita "curtidas" como lista: vão as já carregadas, a partir da escolhida.
                Tracks(
                    browser.saved, state, actions, cover = null, detail = null,
                    playAll = { shuffle ->
                        if (shuffle) player.play(browser.saved.items.shuffled(), 0, shuffle = false)
                        else player.play(browser.saved.items.toList(), 0, shuffle = false)
                    },
                    playFrom = { player.play(browser.saved.items.toList(), it, shuffle = false) },
                )
            }
            else -> Home(state, account.daysLeft, actions, browser)
        }
    }
}

@Composable
private fun Home(state: PlayerState, daysLeft: Int?, actions: TrackActions, browser: SpotifyBrowser) {
    val navigator = actions.navigator
    var query by rememberSaveable { mutableStateOf("") }
    TopBar("Spotify", navigator) {
        MoreMenu(
            "Opções do Spotify",
            listOf(
                MenuOption("Atualizar") { browser.refresh() },
                MenuOption("Conta e conexão") { navigator.open(Screen.SpotifySetup) },
            ),
        )
    }
    if (daysLeft != null && daysLeft <= WARN_DAYS) {
        TextButton(onClick = { navigator.open(Screen.SpotifySetup) }) { Text("O Soloist vence em $daysLeft dias. Baixar a versão nova") }
    }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        placeholder = { Text("Buscar no Spotify") },
        singleLine = true,
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(PlayerIcons.Close, "Limpar a busca") }
        },
    )
    if (query.isNotBlank()) SearchResults(query, state, actions, browser)
    else LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                "Músicas curtidas",
                Modifier.fillMaxWidth().clickable { navigator.open(Screen.SpotifySaved) }.padding(16.dp),
            )
        }
        section("Suas playlists", browser.playlists, "Nenhuma playlist na sua conta.", navigator)
        section("Seus álbuns", browser.albums, "Nenhum álbum salvo na sua conta.", navigator)
    }
}

private fun LazyListScope.section(title: String, list: PagedList<SpotifyCollection>, empty: String, navigator: Navigator) {
    item(key = title) { SectionTitle(title) }
    itemsIndexed(list.items) { _, collection -> CollectionRow(collection, navigator) }
    item(key = "$title fim") {
        LaunchedEffect(list) { if (list.total == null) list.more() }
        when {
            list.error != null || list.loading -> ListStatus(list)
            list.complete && list.items.isEmpty() -> Text(empty, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            !list.complete -> TextButton(onClick = list::more, Modifier.padding(horizontal = 8.dp)) { Text("Mostrar mais") }
        }
    }
}

@Composable
private fun SearchResults(query: String, state: PlayerState, actions: TrackActions, browser: SpotifyBrowser) {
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
        result == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
        result.tracks.isEmpty() && result.albums.isEmpty() && result.playlists.isEmpty() -> EmptyMessage("Nada encontrado para \"${query.trim()}\".")
        else -> LazyColumn(Modifier.fillMaxSize()) {
            if (result.tracks.isNotEmpty()) item { SectionTitle("Músicas") }
            itemsIndexed(result.tracks) { i, track ->
                SpotifyTrackRow(track, state, actions) { actions.services.spotifyPlayer.play(result.tracks, i, shuffle = false) }
            }
            if (result.albums.isNotEmpty()) item { SectionTitle("Álbuns") }
            itemsIndexed(result.albums) { _, album -> CollectionRow(album, actions.navigator) }
            if (result.playlists.isNotEmpty()) item { SectionTitle("Playlists") }
            itemsIndexed(result.playlists) { _, playlist -> CollectionRow(playlist, actions.navigator) }
        }
    }
}

@Composable
private fun Tracks(
    list: PagedList<Track>,
    state: PlayerState,
    actions: TrackActions,
    cover: Cover?,
    detail: String?,
    playAll: (shuffle: Boolean) -> Unit,
    playFrom: (Int) -> Unit,
) {
    LaunchedEffect(list) { if (list.total == null) list.more() }
    if (list.complete && list.items.isEmpty()) return EmptyMessage("Nenhuma música aqui.")
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "topo") {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (cover?.url != null) Artwork(cover, Modifier.size(112.dp), 4.dp)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        listOfNotNull(detail, list.total?.let(::songs), "Spotify").joinToString(" · "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (list.items.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { playAll(false) }) { Text("Tocar") }
                        OutlinedButton(onClick = { playAll(true) }) { Text("Aleatório") }
                    }
                }
            }
        }
        itemsIndexed(list.items) { i, track ->
            if (i == list.items.lastIndex - 10 || i == list.items.lastIndex) LaunchedEffect(list.items.size) { list.more() }
            SpotifyTrackRow(track, state, actions) { playFrom(i) }
        }
        item(key = "fim") { ListStatus(list) }
    }
}

@Composable
private fun SpotifyTrackRow(track: Track, state: PlayerState, actions: TrackActions, onClick: () -> Unit) {
    val openLink = rememberSpotifyLink()
    TrackRow(track, track.uri == state.current?.uri, onClick) {
        MoreMenu(
            "Opções de ${track.title}",
            listOf(
                MenuOption("Adicionar à fila") { actions.services.spotifyPlayer.addToQueue(listOf(track)) },
                MenuOption("Abrir no Spotify") { openLink(track.uri) },
            ),
        )
    }
}

@Composable
private fun CollectionRow(collection: SpotifyCollection, navigator: Navigator) {
    Row(
        Modifier.fillMaxWidth().clickable { navigator.open(Screen.SpotifyDetail(collection)) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(Cover(collection.uri, collection.coverUrl), Modifier.size(56.dp), 4.dp)
        Column(Modifier.padding(start = 12.dp)) {
            Text(collection.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            collection.detail?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) = Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)

@Composable
private fun ListStatus(list: PagedList<*>) {
    list.error?.let { Failure(it, list::more) }
    if (list.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
}

@Composable
private fun Failure(message: String, retry: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = retry) { Text("Tentar de novo") }
    }
}

private const val WARN_DAYS = 14
