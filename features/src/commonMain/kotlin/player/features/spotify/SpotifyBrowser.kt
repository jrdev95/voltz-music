package player.features.spotify

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import player.core.domain.SpotifyCatalog
import player.core.domain.SpotifyCollection
import player.core.domain.SpotifyException
import player.core.domain.SpotifyPage
import player.core.domain.Track

/** Listas já baixadas, para voltar a uma tela sem pedir tudo de novo ao Spotify. Só na memória. */
internal class SpotifyBrowser(val catalog: SpotifyCatalog, private val scope: CoroutineScope) {
    var playlists = PagedList(scope) { catalog.playlists(it) }
        private set
    var albums = PagedList(scope) { catalog.albums(it) }
        private set
    var saved = PagedList(scope) { catalog.savedTracks(it) }
        private set
    private val collections = HashMap<String, PagedList<Track>>()

    fun tracks(collection: SpotifyCollection) =
        collections.getOrPut(collection.uri) { PagedList(scope) { catalog.tracks(collection, it) } }

    fun refresh() {
        collections.clear()
        listOf(playlists, albums, saved).forEach { it.restart() }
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

    fun restart() {
        next = 0
        total = null
        more()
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
