package player.features

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import player.core.domain.LibraryIndex
import player.core.domain.PlayerState
import player.designsystem.Choices
import player.designsystem.SearchBox
import player.designsystem.look
import player.features.spotify.SpotifyBrowser
import player.features.spotify.SpotifyResults

private const val SPOTIFY = "Spotify"
private const val DEVICE = "Celular"

/** Uma busca só, com a origem escolhida pela pessoa: as regras do Spotify não permitem misturar os resultados. */
@Composable
internal fun SearchScreen(
    signedIn: Boolean,
    index: LibraryIndex?,
    access: LibraryAccess,
    requestAccess: () -> Unit,
    state: PlayerState,
    favorites: Set<Long>,
    actions: TrackActions,
    browser: SpotifyBrowser,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf(SPOTIFY) }
    val source = if (signedIn) chosen else DEVICE
    Column {
        TopBar("Buscar", actions.navigator)
        SearchBox(
            query, { query = it }, if (source == SPOTIFY) "Música, artista, álbum ou playlist" else "Música, artista ou álbum",
            Modifier.padding(horizontal = look.margin).padding(bottom = 10.dp),
        )
        if (signedIn) Choices(listOf(SPOTIFY, DEVICE), source, { it }, { chosen = it }, Modifier.padding(horizontal = look.margin).padding(bottom = 6.dp))
        when {
            source == SPOTIFY -> SpotifyResults(query, state, actions, browser)
            access != LibraryAccess.GRANTED -> AccessRequest(access, requestAccess)
            index != null -> LocalResults(query, index, state, favorites, actions)
        }
    }
}
