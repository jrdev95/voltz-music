package player.core.domain

/**
 * Uma música da biblioteca local ou do Spotify.
 *
 * Nas locais, [id] é nosso e não muda quando o arquivo é renomeado ou movido. Campos nulos são desconhecidos.
 */
data class Track(
    val id: Long,
    val uri: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val albumId: Long?,
    val albumArtist: String?,
    val discNumber: Int?,
    val trackNumber: Int?,
    val year: Int?,
    val durationMs: Long,
    val addedAtSeconds: Long,
    /** Só nas músicas do Spotify. As locais têm a capa no próprio arquivo. */
    val coverUrl: String? = null,
    /** Volume e pasta do arquivo, como "external_primary/Music/Rock". Só nas locais. */
    val folder: String? = null,
) {
    val isSpotify: Boolean get() = uri.startsWith("spotify:")
}

data class Album(
    val id: Long,
    val title: String,
    /** Nulo quando desconhecido. */
    val artist: String?,
    val year: Int?,
    val tracks: List<Track>,
)

data class Artist(val name: String, val tracks: List<Track>)

/** Uma pasta com músicas dentro. [parent] é o caminho até ela, vazio quando está na raiz. */
data class Folder(val path: String, val name: String, val parent: String, val tracks: List<Track>)

data class Playlist(val id: Long, val name: String, val trackCount: Int)
