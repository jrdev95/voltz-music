package player.platform.spotify

import org.json.JSONArray
import org.json.JSONObject
import player.core.domain.QueueEntry
import player.core.domain.RepeatMode
import player.core.domain.SpotifyFriend
import player.core.domain.Track
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/** O que o Soloist contou até agora. Cada mensagem dele produz um retrato novo. */
internal data class SoloistPlayback(
    /** Nulo até ele responder. */
    val loggedIn: Boolean? = null,
    val status: String = "idle",
    val track: Track? = null,
    val contextUri: String? = null,
    val upcoming: List<QueueEntry> = emptyList(),
    val anchorMs: Long = 0,
    val anchorAt: Long = 0,
    val speed: Double = 0.0,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    val quality: String? = null,
) {
    val isPlaying get() = status == "playing" || status == "buffering"

    fun positionAt(now: Long): Long {
        val position = anchorMs + ((now - anchorAt) * speed).toLong()
        return position.coerceIn(0, track?.durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE)
    }

    fun after(event: JSONObject): SoloistPlayback = when (event.optString("type")) {
        "auth_state" -> copy(loggedIn = event.optBoolean("logged_in"))
        "playback_state" -> copy(
            status = event.text("status") ?: status,
            track = if (event.has("item")) event.optJSONObject("item")?.entity() else track,
            contextUri = if (event.has("context")) event.optJSONObject("context")?.text("uri") else contextUri,
            quality = event.optJSONObject("audio_quality")?.let(::describeQuality) ?: quality,
        ).withOptions(event.optJSONObject("options")).withPosition(event.optJSONObject("position"))
        "position_sync" -> withPosition(event.optJSONObject("position"))
        "track_changed" -> copy(
            track = event.optJSONObject("item")?.entity(),
            quality = event.optJSONObject("audio_quality")?.let(::describeQuality) ?: quality,
        )
        "playback_changed" -> copy(status = event.text("status") ?: status)
        "context_changed" -> copy(contextUri = event.optJSONObject("context")?.text("uri"))
        "options_changed" -> withOptions(event.optJSONObject("options"))
        "queue_changed" -> copy(
            upcoming = event.optJSONArray("upcoming").objects().mapIndexedNotNull { i, entry ->
                val track = entry.optJSONObject("item")?.entity() ?: return@mapIndexedNotNull null
                QueueEntry(stableId(entry.text("uid") ?: "$i ${track.uri}"), track, i + 1)
            }.distinctBy { it.id },
        )
        else -> this
    }

    private fun withPosition(position: JSONObject?) = if (position == null) this else copy(
        anchorMs = position.optLong("position_ms"),
        anchorAt = position.optLong("timestamp_ms"),
        speed = position.optDouble("speed", 0.0),
    )

    private fun withOptions(options: JSONObject?) = if (options == null) this else copy(
        shuffle = options.optBoolean("shuffle", shuffle),
        repeat = when (options.text("repeat")) {
            "off" -> RepeatMode.OFF
            "context" -> RepeatMode.ALL
            "track" -> RepeatMode.ONE
            else -> repeat
        },
    )

    private fun describeQuality(quality: JSONObject): String? {
        val tier = quality.text("tier")?.takeIf { it != "unknown" } ?: return null
        val name = mapOf("low" to "Baixa", "normal" to "Normal", "high" to "Alta", "very_high" to "Muito alta", "lossless" to "Sem perdas")[tier] ?: tier
        val bits = quality.optInt("source_bit_depth")
        val kbps = quality.optInt("kbps")
        return when {
            bits > 0 -> "$name, $bits bits"
            kbps > 0 -> "$name, ${quality.text("codec")} de $kbps kbps"
            else -> name
        }
    }
}

/** As datas chegam em milissegundos ou por extenso, conforme de onde o Spotify tirou a lista. */
internal fun readFriends(list: JSONArray, now: Long): List<SpotifyFriend> = list.objects().mapNotNull { entry ->
    val user = entry.optJSONObject("user")
    val uri = user?.text("uri") ?: return@mapNotNull null
    val track = entry.optJSONObject("item")?.entity() ?: return@mapNotNull null
    val at = when (val value = entry.opt("at")) {
        is Number -> value.toLong()
        is String -> try { OffsetDateTime.parse(value).toInstant().toEpochMilli() } catch (_: DateTimeParseException) { null }
        else -> null
    }
    SpotifyFriend(
        uri = uri,
        name = user.text("name") ?: uri.substringAfterLast(':'),
        photoUrl = user.text("image")?.replace("spotify:image:", "https://i.scdn.co/image/")?.takeIf { it.startsWith("https://") },
        track = track,
        listeningNow = entry.optBoolean("playing"),
        minutesAgo = at?.let { ((now - it) / 60_000).coerceIn(0, Int.MAX_VALUE.toLong()).toInt() },
    )
}

private fun JSONObject.entity(): Track? {
    val uri = text("uri") ?: return null
    val decorations = optJSONObject("decorations")
    val artists = decorations?.optJSONArray("creators").objects().mapNotNull { (it.optJSONObject("entity") ?: it).entityName() }
    val album = decorations?.optJSONObject("parent")?.optJSONObject("entity")
    val covers = decorations?.optJSONObject("visual_identity")?.optJSONArray("cover").objects()
    return spotifyTrack(
        uri = uri,
        title = entityName() ?: if (optString("entity_type") == "ad") "Anúncio" else "Sem título",
        artist = artists.joinToString(", ").ifEmpty { null },
        album = album?.entityName(),
        durationMs = decorations?.optJSONObject("playback")?.optLong("duration_ms") ?: 0,
        coverUrl = SIZES.firstNotNullOfOrNull { size -> covers.firstOrNull { it.text("size") == size }?.text("url") }
            ?.replace("spotify:image:", "https://i.scdn.co/image/"),
    )
}

private fun JSONObject.entityName() = optJSONObject("decorations")?.optJSONObject("identity")?.text("name")

private val SIZES = listOf("xlarge", "large", "default", "small")
