package player.core.domain

import kotlinx.coroutines.flow.StateFlow

/** O que falta para o Spotify tocar no app, na ordem em que a pessoa resolve. */
data class SpotifyState(
    val hasClientId: Boolean = false,
    val signedIn: Boolean = false,
    /** O login é de antes de o app pedir acesso ao histórico, que a home usa. */
    val needsNewSignIn: Boolean = false,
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

/** Álbum, playlist ou artista. */
data class SpotifyCollection(val uri: String, val title: String, val detail: String?, val coverUrl: String?) {
    val isArtist: Boolean get() = uri.startsWith("spotify:artist:")
}

/** Uma parte de uma lista. [next] é onde a próxima parte começa, ou nulo no fim. */
data class SpotifyPage<T>(val items: List<T>, val next: Int?, val total: Int)

data class SpotifySearch(
    val tracks: List<Track> = emptyList(),
    val albums: List<SpotifyCollection> = emptyList(),
    val playlists: List<SpotifyCollection> = emptyList(),
    val artists: List<SpotifyCollection> = emptyList(),
)

/** A página inicial. Cada parte que o Spotify não entregar vem vazia. */
data class SpotifyHome(
    val name: String?,
    val photoUrl: String?,
    /** Playlists do próprio Spotify que a pessoa salvou, como Descobertas da Semana. */
    val madeForYou: List<SpotifyCollection>,
    val recent: List<SpotifyCollection>,
    val topTracks: List<Track>,
    val topArtists: List<SpotifyCollection>,
    val lovedAlbums: List<SpotifyCollection>,
    val playlists: List<SpotifyCollection>,
    val albums: List<SpotifyCollection>,
    val people: List<SpotifyPerson>,
)

/** Alguém de quem a pessoa salvou playlists. É o que a API oficial deixa ver dos amigos. */
data class SpotifyPerson(val uri: String, val name: String, val playlists: List<SpotifyCollection>)

/** Álbuns recentes. */
data class SpotifyNews(
    /** Dos artistas que a pessoa mais ouve, do mais novo ao mais antigo. */
    val forYou: List<SpotifyCollection>,
    /** De todo o Spotify, das últimas duas semanas. */
    val everyone: List<SpotifyCollection>,
)

/** Consultas à API oficial. Falham com [SpotifyException]. */
interface SpotifyCatalog {
    suspend fun home(): SpotifyHome
    suspend fun search(query: String): SpotifySearch

    /** [artists] são os preferidos da pessoa. */
    suspend fun news(artists: List<SpotifyCollection>): SpotifyNews

    /** A música que começa a rádio de um artista. */
    suspend fun firstSong(artist: SpotifyCollection): Track?
    suspend fun playlists(offset: Int = 0): SpotifyPage<SpotifyCollection>
    suspend fun albums(offset: Int = 0): SpotifyPage<SpotifyCollection>
    suspend fun savedTracks(offset: Int = 0): SpotifyPage<Track>

    suspend fun artistAlbums(artist: SpotifyCollection, offset: Int = 0): SpotifyPage<SpotifyCollection>

    /** Músicas de um álbum ou playlist. Vazia se o Spotify não mostra o conteúdo a outros apps; tocar ainda funciona. */
    suspend fun tracks(collection: SpotifyCollection, offset: Int = 0): SpotifyPage<Track>
    suspend fun isSaved(trackUri: String): Boolean
    suspend fun setSaved(trackUri: String, saved: Boolean)
}

/** [message] já vem pronta para a tela. */
open class SpotifyException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface SpotifyPlayer : PlayerController {
    /** Toca [collection] a partir de [first], ou do começo, na ordem do Spotify. */
    fun playCollection(collection: SpotifyCollection, first: Track? = null, shuffle: Boolean = false)

    /** Toca [first] e deixa o Spotify seguir com músicas parecidas, como ele faz quando uma lista acaba. */
    fun playRadio(first: Track)
}
