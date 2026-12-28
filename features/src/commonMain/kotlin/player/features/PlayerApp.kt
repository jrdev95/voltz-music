package player.features

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import player.core.domain.CurrentFavorite
import player.core.domain.FavoritesRepository
import player.core.domain.HistoryRepository
import player.core.domain.LibraryIndex
import player.core.domain.LibraryRepository
import player.core.domain.PlayerController
import player.core.domain.PlayerState
import player.core.domain.PlaylistsRepository
import player.core.domain.SpotifyAccount
import player.core.domain.SpotifyCatalog
import player.core.domain.SpotifyPlayer
import player.core.domain.Track
import player.designsystem.PlayerIcons
import player.features.spotify.SpotifyBrowser
import player.features.spotify.SpotifyContent
import player.features.spotify.WelcomeScreen

/** O que as telas usam, sem saber de onde vem. */
class PlayerServices(
    val player: PlayerController,
    val library: LibraryRepository,
    val favorites: FavoritesRepository,
    val playlists: PlaylistsRepository,
    val history: HistoryRepository,
    val artwork: ArtworkLoader,
    val favorite: CurrentFavorite,
    val spotify: SpotifyAccount,
    val spotifyCatalog: SpotifyCatalog,
    val spotifyPlayer: SpotifyPlayer,
)

enum class LibraryAccess { GRANTED, NOT_ASKED, DENIED }

/** Ações sobre músicas, iguais em todas as listas. */
internal class TrackActions(
    val services: PlayerServices,
    val navigator: Navigator,
    private val scope: CoroutineScope,
    val addToPlaylist: (List<Track>) -> Unit,
) {
    val player get() = services.player

    fun setFavorite(track: Track, favorite: Boolean) = run { services.favorites.set(track.id, favorite) }

    /** Alterações no banco terminam mesmo que a tela feche. */
    fun run(block: suspend () -> Unit) { scope.launch { block() } }
}

/**
 * [scope] precisa durar mais que a tela. [diagnostics] mostra o diagnóstico, que depende da plataforma.
 * [showWelcome] vale até a primeira escolha da pessoa. [pairSpotify] pede a permissão de rede, se preciso, e conecta.
 */
@Composable
fun PlayerApp(
    services: PlayerServices,
    navigator: Navigator,
    access: LibraryAccess,
    readingLibrary: Boolean,
    requestAccess: () -> Unit,
    scope: CoroutineScope,
    showWelcome: Boolean,
    onWelcomeDone: () -> Unit,
    pairSpotify: () -> Unit,
    diagnostics: @Composable (Modifier) -> Unit,
) {
    val index by services.library.index.collectAsState(null)
    val state by services.player.state.collectAsState()
    val favoriteIds by services.favorites.observe().collectOnce(emptyList())
    val favorites = remember(favoriteIds) { favoriteIds.toSet() }
    var choosingPlaylist by remember { mutableStateOf<List<Track>?>(null) }
    val actions = remember(services, navigator, scope) {
        TrackActions(services, navigator, scope) { choosingPlaylist = it }
    }

    val browser = remember(services, scope) { SpotifyBrowser(services.spotifyCatalog, scope) }

    if (showWelcome) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            WelcomeScreen(services.spotify, onWelcomeDone) { navigator.openRoot(Screen.SpotifyHome) }
        }
        return
    }
    CompositionLocalProvider(LocalArtworkLoader provides services.artwork) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.statusBarsPadding().navigationBarsPadding().imePadding()) {
                val screens = rememberSaveableStateHolder()
                val screen = navigator.current
                Box(Modifier.weight(1f)) {
                    // Guarda a rolagem de cada tela da pilha.
                    screens.SaveableStateProvider("${navigator.depth} ${encode(screen)}") {
                        when (screen) {
                            Screen.NowPlaying -> NowPlayingScreen(state, actions)
                            Screen.Queue -> QueueScreen(state, actions)
                            Screen.Diagnostics -> Column {
                                TopBar("Diagnóstico", navigator)
                                diagnostics(Modifier.weight(1f))
                            }
                            Screen.SpotifyHome, Screen.SpotifySaved, Screen.SpotifySetup, is Screen.SpotifyDetail ->
                                SpotifyContent(screen, state, actions, browser, pairSpotify)
                            else -> LibraryContent(screen, index, access, readingLibrary, requestAccess, state, favorites, actions)
                        }
                    }
                }
                state.error?.let { ErrorBar(it, services.player::dismissError) }
                if (screen != Screen.NowPlaying && screen != Screen.Queue) {
                    MiniPlayer(state, actions)
                    AreaBar(navigator)
                }
            }
        }
        choosingPlaylist?.let { tracks -> AddToPlaylistDialog(tracks, actions) { choosingPlaylist = null } }
    }
}

/** As músicas do aparelho e as do Spotify ficam em áreas separadas, como as regras dele pedem. */
@Composable
private fun AreaBar(navigator: Navigator) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.background, windowInsets = WindowInsets(0)) {
        listOf(
            Triple(Screen.Library, PlayerIcons.Note, "Biblioteca"),
            Triple(Screen.SpotifyHome, PlayerIcons.Cloud, "Spotify"),
        ).forEach { (screen, icon, name) ->
            NavigationBarItem(
                navigator.root == screen, { navigator.openRoot(screen) }, { Icon(icon, null) }, label = { Text(name) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }
    }
}

@Composable
private fun LibraryContent(
    screen: Screen,
    index: LibraryIndex?,
    access: LibraryAccess,
    reading: Boolean,
    requestAccess: () -> Unit,
    state: PlayerState,
    favorites: Set<Long>,
    actions: TrackActions,
) {
    when {
        access != LibraryAccess.GRANTED -> AccessRequest(access, requestAccess)
        index == null -> Unit
        screen == Screen.Library -> LibraryScreen(index, reading, state, favorites, actions)
        else -> CollectionScreen(screen, index, state, favorites, actions)
    }
}

@Composable
private fun MiniPlayer(state: PlayerState, actions: TrackActions) {
    val track = state.current ?: return
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(onClickLabel = "Abrir o player") { actions.navigator.open(Screen.NowPlaying) }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(track, Modifier.size(44.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    track.artist ?: UNKNOWN_ARTIST,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = actions.player::togglePlayback) {
                Icon(if (state.isPlaying) PlayerIcons.Pause else PlayerIcons.Play, if (state.isPlaying) "Pausar" else "Tocar")
            }
            IconButton(onClick = actions.player::next) { Icon(PlayerIcons.Next, "Próxima") }
        }
    }
}

@Composable
private fun ErrorBar(message: String, dismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            IconButton(onClick = dismiss) { Icon(PlayerIcons.Close, "Fechar o aviso") }
        }
    }
}
