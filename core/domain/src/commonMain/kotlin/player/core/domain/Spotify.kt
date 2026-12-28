package player.core.domain

import kotlinx.coroutines.flow.StateFlow

/** O que falta para o Spotify tocar no app, na ordem em que a pessoa resolve. */
data class SpotifyState(
    val hasClientId: Boolean = false,
    val signedIn: Boolean = false,
    /** Falso se o app foi compilado sem a ponte que roda o Soloist. */
    val supported: Boolean = true,
    val installed: Boolean = false,
    val daysLeft: Int? = null,
    val keySaved: Boolean = false,
    /** O Soloist guarda a conta dele à parte, depois de escolhido uma vez no app do Spotify. */
    val paired: Boolean = false,
    /** Esperando a pessoa escolher este aparelho no app do Spotify. */
    val pairing: Boolean = false,
    val deviceName: String = "",
    val busy: String? = null,
    val error: String? = null,
) {
    val expired: Boolean get() = installed && (daysLeft ?: 1) <= 0
    val canPlay: Boolean get() = supported && installed && !expired && keySaved && paired
    val isReady: Boolean get() = signedIn && canPlay
}

/** Conta e preparo do Spotify. As chaves ficam só no aparelho. */
interface SpotifyAccount {
    val state: StateFlow<SpotifyState>

    /** Endereço que a pessoa cadastra no painel do Spotify. */
    val redirectUri: String

    fun saveClientId(clientId: String)

    /** Página oficial de login, para abrir no navegador. */
    fun signInUrl(): String?
    fun signOut()

    /** Baixa o Soloist direto do Spotify. */
    fun install()
    fun saveKey(key: String)
    fun startPairing()
    fun stopPairing()
    fun dismissError()
}

data class SpotifyCollection(val uri: String, val title: String, val detail: String?, val coverUrl: String?)

/** Uma parte de uma lista. [next] é onde a próxima parte começa, ou nulo no fim. */
data class SpotifyPage<T>(val items: List<T>, val next: Int?, val total: Int)

data class SpotifySearch(
    val tracks: List<Track> = emptyList(),
    val albums: List<SpotifyCollection> = emptyList(),
    val playlists: List<SpotifyCollection> = emptyList(),
)

/** Consultas à API oficial. Falham com [SpotifyException]. */
interface SpotifyCatalog {
    suspend fun search(query: String): SpotifySearch
    suspend fun playlists(offset: Int = 0): SpotifyPage<SpotifyCollection>
    suspend fun albums(offset: Int = 0): SpotifyPage<SpotifyCollection>
    suspend fun savedTracks(offset: Int = 0): SpotifyPage<Track>

    /** Músicas de um álbum ou playlist, pelo endereço dele. */
    suspend fun tracks(collection: SpotifyCollection, offset: Int = 0): SpotifyPage<Track>
    suspend fun isSaved(trackUri: String): Boolean
    suspend fun setSaved(trackUri: String, saved: Boolean)
}

/** [message] já vem pronta para a tela. */
class SpotifyException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface SpotifyPlayer : PlayerController {
    /** Toca [collection] a partir de [first], ou do começo, na ordem do Spotify. */
    fun playCollection(collection: SpotifyCollection, first: Track? = null, shuffle: Boolean = false)
}
