package player.features

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import player.core.domain.SpotifyCollection

sealed interface Screen {
    data object Library : Screen
    data class AlbumDetail(val id: Long) : Screen
    data class ArtistDetail(val name: String) : Screen
    data class PlaylistDetail(val id: Long) : Screen
    data class FolderDetail(val path: String) : Screen
    data object Favorites : Screen
    data object Recent : Screen
    data object MostPlayed : Screen
    data object NowPlaying : Screen
    data object Diagnostics : Screen
    data object Search : Screen
    data object Settings : Screen
    data object Appearance : Screen
    data object SpotifyHome : Screen
    data object SpotifyNews : Screen
    data object SpotifyRadio : Screen
    data object SpotifyPeople : Screen
    data object SpotifySaved : Screen
    data object SpotifySetup : Screen
    data object SpotifyPlaylists : Screen
    data object SpotifyAlbums : Screen
    data class SpotifyDetail(val collection: SpotifyCollection) : Screen
}

/** O que o player mostra acima dos botões. */
enum class PlayerSection { PLAYER, LYRICS, QUEUE, EQUALIZER, CREDITS }

/** As abas da barra de baixo. */
enum class Tab(val root: Screen) {
    HOME(Screen.SpotifyHome), NEWS(Screen.SpotifyNews), RADIO(Screen.SpotifyRadio), DEVICE(Screen.Library), SEARCH(Screen.Search);

    companion object {
        fun of(root: Screen) = entries.first { it.root == root }
    }
}

/** Pilha de telas de cada aba. [start] é a aba em que o app abre, e para onde o Voltar leva antes de sair. */
class Navigator(private val start: Tab = Tab.DEVICE, initial: List<Screen> = listOf(start.root)) {
    private val stack = mutableStateListOf<Screen>().apply { addAll(initial) }

    /** Onde cada aba ficou quando a pessoa saiu dela. */
    private val parked = HashMap<Tab, List<Screen>>()

    val current: Screen get() = stack.last()
    val depth: Int get() = stack.size

    private val player: Int get() = stack.indexOf(Screen.NowPlaying)

    /** O player cobre a tela em que a pessoa estava. */
    val playerOpen: Boolean get() = player > 0
    var section by mutableStateOf(PlayerSection.PLAYER)

    /** A tela que fica atrás do player. */
    val base: Screen get() = if (player > 0) stack[player - 1] else stack.last()
    val baseDepth: Int get() = if (player > 0) player else stack.size

    /** Há uma tela embaixo desta, na mesma aba. */
    val canGoBack: Boolean get() = stack.size > 1
    val handlesBack: Boolean get() = canGoBack || tab != start
    val tab: Tab get() = Tab.of(stack.first())

    fun open(screen: Screen) {
        if (screen == current) return
        if (screen == Screen.NowPlaying) section = PlayerSection.PLAYER
        stack.add(screen)
    }

    /** Vai para a aba, no ponto em que ela ficou. Na aba já aberta, volta ao começo dela. */
    fun openTab(next: Tab) {
        val screens = if (next == tab) listOf(next.root) else parked[next] ?: listOf(next.root)
        parked[tab] = stack.toList()
        stack.clear()
        stack.addAll(screens)
    }

    fun back() {
        // De uma seção, volta primeiro para a capa.
        if (playerOpen && section != PlayerSection.PLAYER) section = PlayerSection.PLAYER
        else if (canGoBack) stack.removeAt(stack.lastIndex) else if (tab != start) openTab(start)
    }

    /** Mostra de novo a tela em que a pessoa estava, seja qual for a seção do player. */
    fun closePlayer() {
        while (playerOpen) stack.removeAt(stack.lastIndex)
        section = PlayerSection.PLAYER
    }

    /** Abre um álbum ou artista do aparelho a partir do player, sem deixar o player embaixo. */
    fun leavePlayerTo(screen: Screen) {
        closePlayer()
        if (tab != Tab.DEVICE && tab != Tab.SEARCH) openTab(Tab.DEVICE)
        open(screen)
    }

    internal companion object {
        val Saver = listSaver<Navigator, String>(
            save = { listOf(it.start.name, it.section.name) + it.stack.map(::encode) },
            restore = { Navigator(Tab.valueOf(it[0]), it.drop(2).mapNotNull(::decode)).apply { section = PlayerSection.valueOf(it[1]) } },
        )
    }
}

@Composable
fun rememberNavigator(start: () -> Tab): Navigator = rememberSaveable(saver = Navigator.Saver) { Navigator(start()) }

private val SIMPLE = listOf(
    Screen.Library, Screen.Favorites, Screen.Recent, Screen.MostPlayed,
    Screen.NowPlaying, Screen.Diagnostics, Screen.Search, Screen.Settings, Screen.Appearance,
    Screen.SpotifyHome, Screen.SpotifyNews, Screen.SpotifyRadio, Screen.SpotifyPeople, Screen.SpotifySaved, Screen.SpotifySetup,
    Screen.SpotifyPlaylists, Screen.SpotifyAlbums,
).associateBy { it.toString() }

internal fun encode(screen: Screen): String = when (screen) {
    is Screen.AlbumDetail -> "album:${screen.id}"
    is Screen.ArtistDetail -> "artist:${screen.name}"
    is Screen.PlaylistDetail -> "playlist:${screen.id}"
    is Screen.FolderDetail -> "folder:${screen.path}"
    is Screen.SpotifyDetail -> with(screen.collection) { listOf("spotify:", uri, title, detail.orEmpty(), coverUrl.orEmpty()).joinToString(SEPARATOR) }
    else -> screen.toString()
}

internal fun decode(text: String): Screen? = SIMPLE[text] ?: when (text.substringBefore(':')) {
    "album" -> Screen.AlbumDetail(text.substringAfter(':').toLong())
    "artist" -> Screen.ArtistDetail(text.substringAfter(':'))
    "playlist" -> Screen.PlaylistDetail(text.substringAfter(':').toLong())
    "folder" -> Screen.FolderDetail(text.substringAfter(':'))
    "spotify" -> text.split(SEPARATOR).takeIf { it.size == 5 }
        ?.let { Screen.SpotifyDetail(SpotifyCollection(it[1], it[2], it[3].ifEmpty { null }, it[4].ifEmpty { null })) }
    else -> null
}

private const val SEPARATOR = "\u001F"
