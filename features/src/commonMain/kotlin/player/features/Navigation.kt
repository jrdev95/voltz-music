package player.features

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import player.core.domain.SpotifyCollection

sealed interface Screen {
    data object Library : Screen
    data class AlbumDetail(val id: Long) : Screen
    data class ArtistDetail(val name: String) : Screen
    data class PlaylistDetail(val id: Long) : Screen
    data object Favorites : Screen
    data object Recent : Screen
    data object MostPlayed : Screen
    data object NowPlaying : Screen
    data object Queue : Screen
    data object Diagnostics : Screen
    data object SpotifyHome : Screen
    data object SpotifySaved : Screen
    data object SpotifySetup : Screen
    data class SpotifyDetail(val collection: SpotifyCollection) : Screen
}

/** Pilha de telas. Embaixo está sempre uma das áreas: a biblioteca ou o Spotify. */
class Navigator(initial: List<Screen> = listOf(Screen.Library)) {
    private val stack = mutableStateListOf<Screen>().apply { addAll(initial) }

    val current: Screen get() = stack.last()
    val depth: Int get() = stack.size
    val canGoBack: Boolean get() = stack.size > 1

    fun open(screen: Screen) {
        if (screen != current) stack.add(screen)
    }

    val root: Screen get() = stack.first()

    /** Troca de área e volta ao começo dela. */
    fun openRoot(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }

    fun back() {
        if (canGoBack) stack.removeAt(stack.lastIndex)
    }

    /** Abre um álbum ou artista a partir do player, sem deixar o player embaixo. */
    fun replaceOverlay(screen: Screen) {
        while (current == Screen.NowPlaying || current == Screen.Queue) back()
        open(screen)
    }

    internal companion object {
        val Saver = listSaver<Navigator, String>(
            save = { it.stack.map(::encode) },
            restore = { Navigator(it.mapNotNull(::decode)) },
        )
    }
}

@Composable
fun rememberNavigator(): Navigator = rememberSaveable(saver = Navigator.Saver) { Navigator() }

private val SIMPLE = listOf(
    Screen.Library, Screen.Favorites, Screen.Recent, Screen.MostPlayed,
    Screen.NowPlaying, Screen.Queue, Screen.Diagnostics,
    Screen.SpotifyHome, Screen.SpotifySaved, Screen.SpotifySetup,
).associateBy { it.toString() }

internal fun encode(screen: Screen): String = when (screen) {
    is Screen.AlbumDetail -> "album:${screen.id}"
    is Screen.ArtistDetail -> "artist:${screen.name}"
    is Screen.PlaylistDetail -> "playlist:${screen.id}"
    is Screen.SpotifyDetail -> with(screen.collection) { listOf("spotify:", uri, title, detail.orEmpty(), coverUrl.orEmpty()).joinToString(SEPARATOR) }
    else -> screen.toString()
}

internal fun decode(text: String): Screen? = SIMPLE[text] ?: when (text.substringBefore(':')) {
    "album" -> Screen.AlbumDetail(text.substringAfter(':').toLong())
    "artist" -> Screen.ArtistDetail(text.substringAfter(':'))
    "playlist" -> Screen.PlaylistDetail(text.substringAfter(':').toLong())
    "spotify" -> text.split(SEPARATOR).takeIf { it.size == 5 }
        ?.let { Screen.SpotifyDetail(SpotifyCollection(it[1], it[2], it[3].ifEmpty { null }, it[4].ifEmpty { null })) }
    else -> null
}

private const val SEPARATOR = "\u001F"
