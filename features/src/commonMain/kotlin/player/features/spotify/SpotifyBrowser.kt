package player.features.spotify

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import player.core.domain.SpotifyCatalog
import player.core.domain.SpotifyCollection
import player.core.domain.SpotifyException
import player.core.domain.SpotifyHome
import player.core.domain.SpotifyPage
import player.core.domain.Track

/** Listas já baixadas, para voltar a uma tela sem pedir tudo de novo ao Spotify. Só na memória. */
internal class SpotifyBrowser(val catalog: SpotifyCatalog, private val scope: CoroutineScope) {
    val playlists = PagedList(scope) { catalog.playlists(it) }
    val albums = PagedList(scope) { catalog.albums(it) }
    val saved = PagedList(scope) { catalog.savedTracks(it) }
    var home by mutableStateOf<SpotifyHome?>(null)
        private set
    var homeError by mutableStateOf<String?>(null)
        private set

    /** A pessoa pediu para atualizar e a resposta ainda não chegou. */
    var refreshing by mutableStateOf(false)
        private set
    private var loadingHome: Job? = null
    private val artists = HashMap<String, PagedList<SpotifyCollection>>()
    private val collections = HashMap<String, PagedList<Track>>()

    fun tracks(collection: SpotifyCollection) =
        collections.getOrPut(collection.uri) { PagedList(scope) { catalog.tracks(collection, it) } }

    fun albumsOf(artist: SpotifyCollection) =
        artists.getOrPut(artist.uri) { PagedList(scope) { catalog.artistAlbums(artist, it) } }

    fun loadHome() {
        if (loadingHome?.isActive == true) return
        homeError = null
        loadingHome = scope.launch {
            try {
                home = catalog.home()
            } catch (e: SpotifyException) {
                homeError = e.message
            } finally {
                refreshing = false
            }
        }
    }

    fun refresh() {
        refreshing = true
        collections.clear()
        artists.clear()
        listOf(playlists, albums, saved).forEach { it.reset() }
        loadHome()
    }
}

internal class PagedList<T>(private val scope: CoroutineScope, private val load: suspend (Int) -> SpotifyPage<T>) {
    val items = mutableStateListOf<T>()
    var error by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var total by mutableStateOf<Int?>(null)
        private set
    private var next: Int? = 0

    /** A lista chegou ao fim. */
    val complete: Boolean get() = total != null && next == null

    fun more() {
        val offset = next ?: return
        if (loading) return
        loading = true
        error = null
        scope.launch {
            try {
                val page = load(offset)
                if (offset == 0) items.clear()
                items += page.items
                next = page.next
                total = page.total
            } catch (e: SpotifyException) {
                error = e.message
            } finally {
                loading = false
            }
        }
    }

    /** Esquece o que baixou. A lista recarrega quando voltar à tela. */
    fun reset() {
        next = 0
        total = null
    }
}

/** O endereço web abre o app do Spotify quando ele está instalado, e o site quando não está. */
@Composable
internal fun rememberSpotifyLink(): (uri: String) -> Unit {
    val links = LocalUriHandler.current
    return remember(links) {
        { uri -> uri.split(':').takeIf { it.size >= 3 }?.let { links.openUri("https://open.spotify.com/${it[1]}/${it[2]}") } }
    }
}
