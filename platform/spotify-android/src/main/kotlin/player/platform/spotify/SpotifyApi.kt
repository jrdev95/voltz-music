package player.platform.spotify

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import player.core.domain.SpotifyCatalog
import player.core.domain.SpotifyCollection
import player.core.domain.SpotifyException
import player.core.domain.SpotifyPage
import player.core.domain.SpotifySearch
import player.core.domain.Track
import java.io.IOException

/** Cliente da Web API oficial, só com o que o app usa. */
internal class SpotifyApi(private val http: OkHttpClient, private val auth: SpotifyAuth) : SpotifyCatalog {
    override suspend fun search(query: String): SpotifySearch {
        if (query.isBlank()) return SpotifySearch()
        val found = get("search", "q" to query.trim().take(250), "type" to "track,album,playlist", "limit" to "10")
        fun list(name: String) = found.optJSONObject(name)?.optJSONArray("items").objects()
        return SpotifySearch(
            tracks = list("tracks").mapNotNull { it.toTrack() },
            albums = list("albums").mapNotNull { it.toAlbum() },
            playlists = list("playlists").mapNotNull { it.toPlaylist() },
        )
    }

    override suspend fun playlists(offset: Int) = get("me/playlists", *paging(offset)).toPage { it.toPlaylist() }

    override suspend fun albums(offset: Int) = get("me/albums", *paging(offset)).toPage { it.optJSONObject("album")?.toAlbum() }

    override suspend fun savedTracks(offset: Int) = get("me/tracks", *paging(offset)).toPage { it.optJSONObject("track")?.toTrack() }

    override suspend fun tracks(collection: SpotifyCollection, offset: Int): SpotifyPage<Track> {
        val id = collection.uri.substringAfterLast(':')
        return if (collection.uri.startsWith("spotify:album:")) {
            get("albums/$id/tracks", *paging(offset)).toPage { it.toTrack(collection) }
        } else {
            get("playlists/$id/items", *paging(offset)).toPage { (it.optJSONObject("item") ?: it.optJSONObject("track"))?.toTrack() }
        }
    }

    override suspend fun isSaved(trackUri: String): Boolean = parse { JSONArray(call("GET", "me/library/contains", listOf("uris" to trackUri))) }.optBoolean(0)

    override suspend fun setSaved(trackUri: String, saved: Boolean) {
        call(if (saved) "PUT" else "DELETE", "me/library", listOf("uris" to trackUri))
    }

    /** O Spotify pode trocar o id de um aparelho, por isso ele é procurado pelo nome. */
    suspend fun deviceId(name: String): String? = get("me/player/devices").optJSONArray("devices").objects()
        .filter { it.text("name") == name && !it.optBoolean("is_restricted") }.firstNotNullOfOrNull { it.text("id") }

    suspend fun play(deviceId: String, request: JSONObject) {
        call("PUT", "me/player/play", listOf("device_id" to deviceId), request)
    }

    private fun paging(offset: Int) = arrayOf("limit" to "50", "offset" to "$offset")

    private suspend fun get(path: String, vararg query: Pair<String, String>) = parse { JSONObject(call("GET", path, query.toList())) }

    private inline fun <T> parse(read: () -> T): T = try {
        read()
    } catch (e: JSONException) {
        throw SpotifyException("O Spotify respondeu algo que o app não entendeu.", e)
    }

    private suspend fun call(method: String, path: String, query: List<Pair<String, String>> = emptyList(), body: JSONObject? = null): String {
        val url = "https://api.spotify.com/v1/$path".toHttpUrl().newBuilder()
            .apply { query.forEach { (name, value) -> addQueryParameter(name, value) } }.build()
        val content = when {
            body != null -> body.toString().toRequestBody(JSON)
            method == "PUT" -> ByteArray(0).toRequestBody(null)
            else -> null
        }
        var token = auth.token()
        for (attempt in 1..2) {
            val (status, text) = try {
                runInterruptible(Dispatchers.IO) {
                    http.newCall(Request.Builder().url(url).header("Authorization", "Bearer $token").method(method, content).build())
                        .execute().use { it.code to it.body?.string().orEmpty() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                throw SpotifyException("Sem conexão com o Spotify.", e)
            }
            if (status in 200..299) return text
            if (status == 401 && attempt == 1) {
                token = auth.token(rejected = token)
                continue
            }
            throw SpotifyException(
                when (status) {
                    401 -> "O Spotify recusou o acesso. Entre de novo."
                    403 -> "O Spotify não permitiu isso. A conta precisa ser Premium e estar liberada no seu painel de desenvolvedor."
                    404 -> "O Spotify não encontrou isso ou não libera para apps como este."
                    429 -> "Muitos pedidos ao Spotify em pouco tempo. Espere um pouco."
                    else -> "O Spotify está com problema (código $status). Tente mais tarde."
                },
            )
        }
        error("inalcançável")
    }

    private companion object { val JSON = "application/json".toMediaType() }
}
