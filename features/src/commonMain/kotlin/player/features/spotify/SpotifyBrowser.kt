package player.features.spotify

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import player.core.domain.SpotifyCatalog
import player.core.domain.SpotifyCollection
import player.core.domain.SpotifyException
import player.core.domain.SpotifyFriend
import player.core.domain.SpotifyHome
import player.core.domain.SpotifyNews
import player.core.domain.SpotifyPage
import player.core.domain.Track
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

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

    var news by mutableStateOf<SpotifyNews?>(null)
        private set
    var newsError by mutableStateOf<String?>(null)
        private set
    var refreshingNews by mutableStateOf(false)
        private set
    private var loadingNews: Job? = null

    /** O que os amigos ouvem, da última consulta. */
    var friends by mutableStateOf<List<SpotifyFriend>?>(null)
        private set
    var friendsError by mutableStateOf<String?>(null)
        private set
    private var friendsRead: TimeMark? = null

    /** O artista de quem se procura a primeira música da rádio. */
    var tuning by mutableStateOf<String?>(null)
        private set
    var radioError by mutableStateOf<String?>(null)
        private set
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

    fun loadNews() {
        if (loadingNews?.isActive == true) return
        newsError = null
        loadingNews = scope.launch {
            try {
                news = catalog.news(home?.topArtists.orEmpty())
            } catch (e: SpotifyException) {
                newsError = e.message
            } finally {
                refreshingNews = false
            }
        }
    }

    /** Consulta agora e a cada minuto, só enquanto a tela está aberta e visível. */
    suspend fun watchFriends(read: suspend () -> List<SpotifyFriend>) {
        while (true) {
            // Quem sai e volta logo não provoca outra consulta.
            friendsRead?.let { delay(FRIENDS_EVERY - it.elapsedNow()) }
            // Com o app em segundo plano não há quadros, então a espera para aqui.
            withFrameNanos { }
            try {
                friends = read()
                friendsError = null
            } catch (e: SpotifyException) {
                friendsError = e.message
            }
            friendsRead = TimeSource.Monotonic.markNow()
        }
    }

    fun refreshNews() {
        refreshingNews = true
        loadNews()
    }

    fun tune(artist: SpotifyCollection, play: (Track) -> Unit) {
        if (tuning != null) return
        tuning = artist.uri
        radioError = null
        scope.launch {
            try {
                catalog.firstSong(artist)?.let(play) ?: run { radioError = "Nenhuma música de ${artist.title} encontrada." }
            } catch (e: SpotifyException) {
                radioError = e.message
            } finally {
                tuning = null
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

private val FRIENDS_EVERY = 60.seconds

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
