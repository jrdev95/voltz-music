package player.core.domain

/**
 * Uma música da biblioteca local.
 *
 * [id] é nosso e não muda quando o arquivo é renomeado ou movido. Campos nulos são desconhecidos.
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
)

data class Album(
    val id: Long,
    val title: String,
    /** Nulo quando desconhecido. */
    val artist: String?,
    val year: Int?,
    val tracks: List<Track>,
)

data class Artist(val name: String, val tracks: List<Track>)

data class Playlist(val id: Long, val name: String, val trackCount: Int)
