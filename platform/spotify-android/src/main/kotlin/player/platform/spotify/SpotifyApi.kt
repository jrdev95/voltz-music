package player.platform.spotify

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import player.core.domain.SpotifyAbout
import player.core.domain.SpotifyCatalog
import player.core.domain.SpotifyCollection
import player.core.domain.SpotifyDevice
import player.core.domain.SpotifyException
import player.core.domain.SpotifyHome
import player.core.domain.SpotifyNews
import player.core.domain.SpotifyPage
import player.core.domain.SpotifySearch
import player.core.domain.Track
import java.io.IOException

/** Cliente da Web API oficial, só com o que o app usa. */
internal class SpotifyApi(private val http: OkHttpClient, private val auth: SpotifyAuth) : SpotifyCatalog {
    override suspend fun search(query: String): SpotifySearch {
        if (query.isBlank()) return SpotifySearch()
        val found = get("search", "q" to query.trim().take(250), "type" to "track,artist,album,playlist", "limit" to "10")
        fun list(name: String) = found.optJSONObject(name)?.optJSONArray("items").objects()
        return SpotifySearch(
            tracks = list("tracks").mapNotNull { it.toTrack() },
            albums = list("albums").mapNotNull { it.toAlbum() },
            playlists = list("playlists").mapNotNull { it.toPlaylist() },
            artists = list("artists").mapNotNull { it.toArtist() },
        )
    }

    override suspend fun home(): SpotifyHome = coroutineScope {
        val failures = mutableListOf<SpotifyException>()
        suspend fun part(path: String, vararg query: Pair<String, String>): JSONObject? = try {
            get(path, *query)
        } catch (e: SpotifyException) {
            synchronized(failures) { failures += e }
            null
        }
        val profile = async { part("me") }
        val recent = async { part("me/player/recently-played", "limit" to "50") }
        val tracks = async { part("me/top/tracks", "limit" to "50", "time_range" to "short_term") }
        val artists = async { part("me/top/artists", "limit" to "20", "time_range" to "medium_term") }
        val playlists = async { part("me/playlists", "limit" to "50") }
        val albums = async { part("me/albums", "limit" to "20") }
        val parts = listOf(profile, recent, tracks, artists, playlists, albums)
        if (parts.awaitAll().all { it == null }) throw failures.first()

        fun items(part: JSONObject?) = part?.optJSONArray("items").objects()
        val top = items(tracks.await())
        val (bySpotify, others) = items(playlists.await()).partition { it.optJSONObject("owner")?.text("id") == "spotify" }
        val me = profile.await()
        SpotifyHome(
            name = me?.text("display_name"),
            photoUrl = me?.cover(),
            madeForYou = bySpotify.mapNotNull { it.toPlaylist() },
            recent = items(recent.await()).mapNotNull { it.optJSONObject("track")?.optJSONObject("album")?.toAlbum() }.distinctBy { it.uri },
            topTracks = top.mapNotNull { it.toTrack() }.take(10),
            topArtists = items(artists.await()).mapNotNull { it.toArtist() },
            lovedAlbums = top.mapNotNull { it.optJSONObject("album")?.toAlbum() }.distinctBy { it.uri }.take(20),
            playlists = others.mapNotNull { it.toPlaylist() },
            albums = items(albums.await()).mapNotNull { it.optJSONObject("album")?.toAlbum() },
        )
    }

    /** O Spotify tirou da API a lista de lançamentos. Estes vêm dos artistas da pessoa e da busca por álbuns novos. */
    override suspend fun news(artists: List<SpotifyCollection>): SpotifyNews = coroutineScope {
        // Poucos pedidos por vez, para não passar do limite do Spotify.
        val turns = Semaphore(4)
        val failures = mutableListOf<SpotifyException>()
        suspend fun albums(read: suspend () -> List<JSONObject>): List<JSONObject> = turns.withPermit {
            try {
                read()
            } catch (e: SpotifyException) {
                synchronized(failures) { failures += e }
                emptyList()
            }
        }
        // Separados, porque juntos os álbuns antigos vêm antes dos singles novos.
        val mine = artists.take(NEWS_ARTISTS).flatMap { artist -> listOf("album", "single").map { artist to it } }.map { (artist, group) ->
            async {
                albums { get("artists/${artist.uri.substringAfterLast(':')}/albums", "include_groups" to group, "limit" to "3").optJSONArray("items").objects() }
            }
        }
        val all = listOf(0, 10).map { offset ->
            async { albums { get("search", "q" to "tag:new", "type" to "album", "limit" to "10", "offset" to "$offset").optJSONObject("albums")?.optJSONArray("items").objects() } }
        }
        fun List<JSONObject>.newest() = distinctBy { it.text("uri") }.sortedByDescending { it.text("release_date").orEmpty() }
        val news = SpotifyNews(mine.awaitAll().flatten().newest().take(20).mapNotNull { it.toRelease() }, all.awaitAll().flatten().distinctBy { it.text("uri") }.mapNotNull { it.toRelease() })
        if (news.forYou.isEmpty() && news.everyone.isEmpty()) failures.firstOrNull()?.let { throw it }
        news
    }

    override suspend fun firstSong(artist: SpotifyCollection): Track? =
        get("search", "q" to "artist:\"${artist.title.replace("\"", "")}\"", "type" to "track", "limit" to "10").optJSONObject("tracks")?.optJSONArray("items").objects()
            .let { songs -> songs.filter { song -> song.optJSONArray("artists").objects().any { it.text("uri") == artist.uri } }.ifEmpty { songs } }
            .randomOrNull()?.toTrack()

    override suspend fun artistAlbums(artist: SpotifyCollection, offset: Int) = get(
        "artists/${artist.uri.substringAfterLast(':')}/albums", "include_groups" to "album,single", "limit" to "10", "offset" to "$offset",
    ).toPage { it.toAlbum() }

    override suspend fun playlists(offset: Int) = get("me/playlists", *paging(offset)).toPage { it.toPlaylist() }

    override suspend fun albums(offset: Int) = get("me/albums", *paging(offset)).toPage { it.optJSONObject("album")?.toAlbum() }

    override suspend fun savedTracks(offset: Int) = get("me/tracks", *paging(offset)).toPage { it.optJSONObject("track")?.toTrack() }

    override suspend fun tracks(collection: SpotifyCollection, offset: Int): SpotifyPage<Track> {
        val id = collection.uri.substringAfterLast(':')
        return if (collection.uri.startsWith("spotify:album:")) {
            get("albums/$id/tracks", *paging(offset)).toPage { it.toTrack(collection) }
        } else try {
            get("playlists/$id/items", *paging(offset)).toPage { (it.optJSONObject("item") ?: it.optJSONObject("track"))?.toTrack() }
        } catch (_: Hidden) {
            SpotifyPage(emptyList(), null, 0)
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

    override suspend fun devices(): List<SpotifyDevice> = get("me/player/devices").optJSONArray("devices").objects().mapNotNull { it.toDevice() }

    /** O que a conta está tocando e onde. Nulo quando nada. */
    suspend fun playing(): JSONObject? = call("GET", "me/player", listOf("additional_types" to "track,episode")).ifBlank { null }?.let { parse { JSONObject(it) } }

    suspend fun transfer(deviceId: String, play: Boolean) {
        call("PUT", "me/player", body = JSONObject().put("device_ids", JSONArray(listOf(deviceId))).put("play", play))
    }

    /** Comanda um aparelho distante. [path] é a ação, como "pause". */
    suspend fun command(method: String, path: String, deviceId: String, vararg query: Pair<String, String>) {
        call(method, "me/player/$path", listOf("device_id" to deviceId) + query)
    }

    override suspend fun about(track: Track): SpotifyAbout {
        val album = get("tracks/${track.uri.substringAfterLast(':')}").optJSONObject("album")
        // Gravadora e direitos só vêm com o álbum inteiro. Sem eles, o resto ainda serve.
        val whole = album?.text("id")?.let { id -> try { get("albums/$id") } catch (_: SpotifyException) { null } }
        return SpotifyAbout(
            album = album?.text("name") ?: track.album,
            released = album?.text("release_date")?.split('-')?.reversed()?.joinToString("/"),
            label = whole?.text("label"),
            copyright = whole?.optJSONArray("copyrights").objects().firstNotNullOfOrNull { it.text("text") },
        )
    }

    override suspend fun similar(track: Track): List<Track> = coroutineScope {
        val artists = track.artist.orEmpty().split(", ").filter { it.isNotBlank() }.take(3)
        val pages = if (artists.size > 1) listOf(0, 10) else listOf(0, 10, 20)
        val found = artists.map { artist ->
            pages.map { offset ->
                async {
                    try {
                        get("search", "q" to "artist:\"${artist.replace("\"", "")}\"", "type" to "track", "limit" to "10", "offset" to "$offset")
                            .optJSONObject("tracks")?.optJSONArray("items").objects().mapNotNull { it.toTrack() }
                    } catch (_: SpotifyException) {
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }
        // Os artistas se alternam, sem versões repetidas da mesma música.
        found.flatMap { list -> list.withIndex().toList() }.sortedBy { it.index }.map { it.value }
            .distinctBy { it.title.lowercase() }.filter { it.title.lowercase() != track.title.lowercase() }
    }

    /** As próximas, já com nome e capa. O Spotify repete a última quando a lista acaba. */
    suspend fun queue(): List<Track> = get("me/player/queue").optJSONArray("queue").objects().mapNotNull { it.toTrack() }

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
            method == "PUT" || method == "POST" -> ByteArray(0).toRequestBody(null)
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
            if (path.startsWith("playlists/") && (status == 403 || status == 404)) throw Hidden()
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

    /** Playlists do Spotify e as de outras pessoas podem ter o conteúdo escondido. */
    private class Hidden : SpotifyException("O Spotify não mostra o conteúdo desta playlist.")

    private companion object {
        val JSON = "application/json".toMediaType()
        const val NEWS_ARTISTS = 8
    }
}
