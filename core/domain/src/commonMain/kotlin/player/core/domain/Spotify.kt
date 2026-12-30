package player.core.domain

import kotlinx.coroutines.flow.StateFlow

/** Quem toca o Spotify dentro do app. */
enum class SpotifyEngine {
    /** Programa oficial do Spotify. */
    SOLOIST,

    /** Programa livre, sem autorização do Spotify. */
    LIBRESPOT,
}

/** O que falta para o Spotify tocar no app, na ordem em que a pessoa resolve. */
data class SpotifyState(
    val hasClientId: Boolean = false,
    val signedIn: Boolean = false,
    /** O login é de antes de o app pedir acesso ao histórico, que a home usa. */
    val needsNewSignIn: Boolean = false,
    val engine: SpotifyEngine = SpotifyEngine.SOLOIST,
    /** Falso se o app foi compilado sem a parte que roda o motor escolhido. */
    val supported: Boolean = true,
    val installed: Boolean = false,
    val daysLeft: Int? = null,
    val keySaved: Boolean = false,
    /**
     * O motor escolhido pode entrar na conta. O Soloist, depois de escolhido uma vez no app do Spotify.
     * O librespot, depois do login do som.
     */
    val paired: Boolean = false,
    /** Esperando a pessoa escolher este aparelho no app do Spotify. */
    val pairing: Boolean = false,
    /** Esperando a pessoa autorizar o som do librespot no navegador. */
    val authorizing: Boolean = false,
    /** O Spotify recusou esse login. Resta conectar pelo app do Spotify. */
    val soundRefused: Boolean = false,
    val deviceName: String = "",
    val busy: String? = null,
    val error: String? = null,
) {
    val expired: Boolean get() = installed && (daysLeft ?: 1) <= 0

    /** O Soloist precisa ser baixado e ter chave. O librespot já vem no app. */
    val engineReady: Boolean get() = supported && (engine == SpotifyEngine.LIBRESPOT || installed && !expired && keySaved)
    val canPlay: Boolean get() = engineReady && paired

    /** O Soloist e a API oficial não contam o que os amigos ouvem. */
    val canSeeFriends: Boolean get() = canPlay && engine == SpotifyEngine.LIBRESPOT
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

    /** Troca quem toca. O que estiver tocando para. */
    fun chooseEngine(engine: SpotifyEngine)

    /** Baixa o Soloist direto do Spotify. */
    fun install()
    fun saveKey(key: String)
    fun startPairing()

    /** Página oficial que libera o som para o librespot. Nula se não deu para começar. */
    fun startSoundSignIn(): String?

    /** Desiste de esperar, tanto o app do Spotify quanto o navegador. */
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
)

/** O que alguém que a pessoa segue está ouvindo, ou ouviu por último. */
data class SpotifyFriend(
    val uri: String,
    val name: String,
    val photoUrl: String?,
    val track: Track,
    val listeningNow: Boolean,
    val minutesAgo: Int?,
)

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

    /** Só quando [SpotifyState.canSeeFriends]. Liga o motor se preciso. Falha com [SpotifyException]. */
    suspend fun friends(): List<SpotifyFriend>
}
