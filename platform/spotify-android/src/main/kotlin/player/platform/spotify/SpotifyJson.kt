package player.platform.spotify

import org.json.JSONArray
import org.json.JSONObject
import player.core.domain.CreditGroup
import player.core.domain.LyricLine
import player.core.domain.Lyrics
import player.core.domain.SpotifyCollection
import player.core.domain.SpotifyDevice
import player.core.domain.SpotifyPage
import player.core.domain.Track

/** Identidade estável e negativa, para nunca coincidir com as músicas locais, que são positivas. */
internal fun stableId(text: String): Long {
    var hash = -3750763034362895579L // FNV-1a de 64 bits
    for (c in text) hash = (hash xor c.code.toLong()) * 1099511628211L
    return hash or Long.MIN_VALUE
}

internal fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).ifEmpty { null }

internal fun JSONArray?.objects(): List<JSONObject> = this?.let { array -> (0 until array.length()).mapNotNull(array::optJSONObject) }.orEmpty()

internal fun spotifyTrack(uri: String, title: String, artist: String?, album: String?, durationMs: Long, coverUrl: String?) = Track(
    id = stableId(uri), uri = uri, title = title, artist = artist, album = album, albumId = null, albumArtist = null,
    discNumber = null, trackNumber = null, year = null, durationMs = durationMs, addedAtSeconds = 0, coverUrl = coverUrl,
)

/** As músicas de um álbum vêm sem capa nem título dele, por isso [album]. Nulo para o que não dá para tocar por endereço. */
internal fun JSONObject.toTrack(album: SpotifyCollection? = null): Track? {
    val uri = text("uri")?.takeIf { it.startsWith("spotify:track:") || it.startsWith("spotify:episode:") } ?: return null
    val source = optJSONObject("album") ?: optJSONObject("show")
    return spotifyTrack(
        uri = uri,
        title = text("name") ?: "Sem título",
        artist = artistNames() ?: source?.text("publisher"),
        album = source?.text("name") ?: album?.title,
        durationMs = optLong("duration_ms"),
        coverUrl = (source ?: this).cover() ?: album?.coverUrl,
    )
}

internal fun JSONObject.artistNames(): String? =
    optJSONArray("artists").objects().mapNotNull { it.text("name") }.joinToString(", ").ifEmpty { null }

/** A menor capa com pelo menos [width] pontos, para ficar nítida sem baixar demais. */
internal fun JSONObject.cover(width: Int = 200): String? {
    val images = optJSONArray("images").objects()
    return (images.filter { it.optInt("width") >= width }.minByOrNull { it.optInt("width") } ?: images.maxByOrNull { it.optInt("width") })?.text("url")
}

internal fun JSONObject.toAlbum(): SpotifyCollection? =
    text("uri")?.let { SpotifyCollection(it, text("name").orEmpty(), artistNames(), cover(CARD_PX)) }

/** Álbum com a data no lugar em que os outros têm só o artista. */
internal fun JSONObject.toRelease(): SpotifyCollection? = toAlbum()?.let { album ->
    val date = text("release_date")?.split('-').orEmpty().reversed().joinToString("/")
    album.copy(detail = listOfNotNull(album.detail, date.ifEmpty { null }).joinToString(" · "))
}

internal fun JSONObject.toPlaylist(): SpotifyCollection? =
    text("uri")?.let { SpotifyCollection(it, text("name").orEmpty(), optJSONObject("owner")?.text("display_name"), cover(CARD_PX)) }

internal fun JSONObject.toArtist(): SpotifyCollection? =
    text("uri")?.let { SpotifyCollection(it, text("name").orEmpty(), "Artista", cover(CARD_PX)) }

private const val CARD_PX = 600

internal fun <T> JSONObject.toPage(convert: (JSONObject) -> T?): SpotifyPage<T> {
    val received = optJSONArray("items")
    val end = optInt("offset") + (received?.length() ?: 0)
    return SpotifyPage(received.objects().mapNotNull(convert), end.takeIf { text("next") != null && (received?.length() ?: 0) > 0 }, optInt("total"))
}

/** Nulo para os que não aceitam comandos. */
internal fun JSONObject.toDevice(): SpotifyDevice? {
    val id = text("id") ?: return null
    if (optBoolean("is_restricted")) return null
    val kind = when (text("type")?.lowercase()) {
        "computer", "automobile" -> SpotifyDevice.Kind.COMPUTER
        "smartphone", "tablet" -> SpotifyDevice.Kind.PHONE
        "tv", "stb", "castvideo", "gameconsole", "game_console" -> SpotifyDevice.Kind.TV
        else -> SpotifyDevice.Kind.SPEAKER
    }
    return SpotifyDevice(id, text("name") ?: "Aparelho sem nome", kind, optBoolean("is_active"))
}

/** A letra no formato dos apps do Spotify. */
internal fun JSONObject.toLyrics(): Lyrics? {
    val lyrics = optJSONObject("lyrics") ?: return null
    // Os outros valores são por sílaba, ou sem tempo nenhum.
    val timed = lyrics.text("syncType").orEmpty().endsWith("_SYNCED")
    val lines = lyrics.optJSONArray("lines").objects().map { line ->
        LyricLine(line.text("startTimeMs")?.toLongOrNull().takeIf { timed }, line.text("words").orEmpty().trim())
    }
    return if (lines.any { it.text.isNotEmpty() }) Lyrics(lines, lyrics.text("providerDisplayName") ?: lyrics.text("provider")) else null
}

internal fun JSONObject.toCredits(): List<CreditGroup> = optJSONArray("roleCredits").objects().mapNotNull { group ->
    val people = group.optJSONArray("artists").objects().mapNotNull { it.text("name") }.distinct()
    if (people.isEmpty()) null else CreditGroup(group.text("roleTitle").let { ROLES[it?.lowercase()] ?: it ?: "Créditos" }, people)
} + optJSONArray("sourceNames").let { names ->
    val sources = (0 until (names?.length() ?: 0)).mapNotNull { names?.optString(it)?.ifBlank { null } }
    if (sources.isEmpty()) emptyList() else listOf(CreditGroup("Fonte", sources))
}

private val ROLES = mapOf(
    "performers" to "Interpretada por", "performed by" to "Interpretada por", "writers" to "Escrita por", "written by" to "Escrita por",
    "producers" to "Produzida por", "produced by" to "Produzida por",
)
