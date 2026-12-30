package player.platform.spotify

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import player.core.domain.Lyrics
import player.core.domain.RepeatMode
import player.core.domain.SpotifyCollection
import player.core.domain.SpotifyDevice
import player.core.domain.SpotifyException

/** Login, API e player contra um Spotify de mentira, porque o de verdade exige conta Premium. */
@RunWith(AndroidJUnit4::class)
class SoloistPlayerControllerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val scope = CoroutineScope(Job() + Dispatchers.Main.immediate)

    private class FakeSoloist : Soloist {
        override var listener: Soloist.Listener? = null
        override val deviceName = "Teste"
        override var isRunning = false
        /** Como o librespot, que toca sem passar pela Web API. */
        var direct = false
        override val canAnswer get() = direct
        override fun load(request: JSONObject): Boolean {
            if (direct) sent += "load $request"
            return direct
        }
        val sent = mutableListOf<String>()
        override fun start() {
            isRunning = true
            event("""{"type":"auth_state","logged_in":false}""")
            event("""{"type":"auth_state","logged_in":true}""")
        }
        override fun stop() {
            if (!isRunning) return
            isRunning = false
            listener?.onStopped(false)
        }
        override fun send(command: String, vararg fields: Pair<String, Any>): Boolean {
            if (isRunning) sent += (listOf(command) + fields.map { it.second }).joinToString(" ")
            return isRunning
        }
        fun event(text: String) = listener!!.onEvent(JSONObject(text))
        fun state(status: String, id: String, positionMs: Long = 0) = event(
            """{"type":"playback_state","status":"$status","item":{"uri":"spotify:track:$id","decorations":{"identity":{"name":"Musica $id"},"playback":{"duration_ms":200000}}},
            "context":{"uri":"spotify:playlist:p"},"position":{"position_ms":$positionMs,"timestamp_ms":${System.currentTimeMillis()},"speed":0}}""",
        )
    }

    private val requests = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()
    private var refreshAnswer = 200 to """{"access_token":"novo","expires_in":3600}"""
    private var accepted = "novo"
    private val answers = mutableMapOf<String, Pair<Int, String>>()
    private val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val request = chain.request()
        val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
        requests += "${request.method} ${request.url.encodedPath}" to body.ifEmpty { request.url.query.orEmpty() }
        val (code, text) = when {
            request.url.host == "accounts.spotify.com" -> refreshAnswer
            request.header("Authorization") != "Bearer $accepted" -> 401 to "{}"
            request.url.encodedPath in answers -> answers.getValue(request.url.encodedPath)
            request.url.encodedPath.endsWith("/devices") -> 200 to """{"devices":[{"id":null,"name":"Teste"},{"id":"certo","name":"Teste"}]}"""
            request.url.encodedPath.endsWith("/contains") -> 200 to "[true]"
            else -> 204 to ""
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .body(text.toResponseBody("application/json".toMediaType())).build()
    }).build()

    private val soloist = FakeSoloist()
    private val secrets = SecretStore(context)
    private var signedOut: String? = null
    private val auth = SpotifyAuth(http, secrets) { signedOut = it }
    private val api = SpotifyApi(http, auth)
    private lateinit var player: SoloistPlayerController
    private val playlist = SpotifyCollection("spotify:playlist:p", "Lista", null, null)
    private val second = spotifyTrack("spotify:track:2", "Musica 2", null, null, 200_000, null)

    private fun <T> main(action: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(action) }
        return result!!.getOrThrow()
    }

    private fun await(what: String, condition: () -> Boolean) {
        repeat(100) {
            if (main(condition)) return
            Thread.sleep(50)
        }
        throw AssertionError("não aconteceu: $what. Estado ${main { player.state.value }}, enviados ${soloist.sent}, pedidos $requests")
    }

    @Before
    fun open() {
        secrets["client_id"] = "cliente"
        secrets["refresh_token"] = "guardado"
        player = main { SoloistPlayerController(context, soloist, api, scope, {}, {}, {}) }
    }

    @After
    fun close() {
        main { player.release() }
        scope.cancel()
        context.getSharedPreferences("spotify_seguro", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun playSecond() {
        main { player.playCollection(playlist, second) }
        // A tela mostra a escolhida na hora, antes de o Soloist responder.
        assertTrue(main { player.state.value.isPlaying && player.state.value.current?.uri == second.uri })
        await("pedido de tocar") { requests.any { it.first == "PUT /v1/me/player/play" } }
        main { soloist.state("playing", "2", 5_000) }
    }

    @Test
    fun playsTheChosenTrackInsideTheCollection() {
        main { soloist.start(); soloist.state("paused", "1") }
        playSecond()
        val body = JSONObject(requests.last { it.first.startsWith("PUT") }.second)
        assertEquals("spotify:playlist:p", body.getString("context_uri"))
        assertEquals("spotify:track:2", body.getJSONObject("offset").getString("uri"))
        assertEquals("Musica 2", main { player.state.value.current?.title })
        assertNull(main { player.state.value.error })
    }

    @Test
    fun oldTrackArrivingLateDoesNotReplaceTheChosenOne() {
        main { soloist.start(); soloist.state("playing", "1") }
        main { player.playCollection(playlist, second) }
        main { soloist.state("playing", "1") }
        assertEquals(second.uri, main { player.state.value.current?.uri })
        await("pedido de tocar") { requests.any { it.first == "PUT /v1/me/player/play" } }
        main { soloist.state("playing", "2") }
        main { soloist.state("playing", "3") }
        assertEquals("spotify:track:3", main { player.state.value.current?.uri })
    }

    @Test
    fun controlsGoStraightToSoloist() {
        playSecond()
        main {
            soloist.sent.clear()
            soloist.event("""{"type":"queue_changed","upcoming":[{"uid":"a","item":{"uri":"spotify:track:3"}},{"uid":"b","item":{"uri":"spotify:track:4"}}]}""")
            player.skipTo(player.state.value.queue.entries[2].id)
            player.setRepeat(RepeatMode.ONE)
            player.seekTo(9_000)
            player.togglePlayback()
        }
        assertEquals(
            listOf("skip_next", "skip_next", "set_repeat_context false", "set_repeat_track true", "seek 9000", "pause"),
            soloist.sent,
        )
        assertFalse(main { player.state.value.isPlaying })
        assertEquals(9_000L, main { player.positionMs })
    }

    @Test
    fun resumesFromTheSamePointAfterSoloistStops() {
        playSecond()
        main { player.togglePlayback(); soloist.state("paused", "2", 42_000); soloist.stop() }
        await("parada") { !player.state.value.isPlaying && player.state.value.current?.uri == second.uri }
        requests.clear()
        main { player.togglePlayback() }
        await("retomada") { requests.any { it.first == "PUT /v1/me/player/play" } }
        val body = JSONObject(requests.last().second)
        assertEquals(42_000, body.getInt("position_ms"))
        assertEquals("spotify:track:2", body.getJSONObject("offset").getString("uri"))
    }

    @Test
    fun soloistDyingWhilePlayingShowsAnError() {
        playSecond()
        main { soloist.stop() }
        await("erro") { player.state.value.error != null && !player.state.value.isPlaying }
    }

    @Test
    fun closingWhilePlayingIsNotAnError() {
        playSecond()
        main { player.release() }
        await("parada") { !player.state.value.isPlaying }
        assertNull(main { player.state.value.error })
    }

    @Test
    fun librespotPlaysWithoutTheWebApiAndBringsTheQueue() {
        soloist.direct = true
        answers["/v1/me/player/queue"] = 200 to """{"queue":[{"uri":"spotify:track:3","name":"Três"},{"uri":"spotify:track:4","name":"Quatro"}]}"""
        main { player.playCollection(playlist, second) }
        await("pedido de tocar") { soloist.sent.any { it.startsWith("load ") } }
        val request = JSONObject(main { soloist.sent.last { it.startsWith("load ") } }.removePrefix("load "))
        assertEquals("spotify:playlist:p", request.getString("context_uri"))
        assertEquals(second.uri, request.getJSONObject("offset").getString("uri"))
        main { soloist.state("playing", "2"); repeat(3) { soloist.event("""{"type":"queue_stale"}""") } }
        await("fila") { player.state.value.queue.entries.map { it.track.title } == listOf("Musica 2", "Três", "Quatro") }
        assertEquals(1, requests.count { it.first == "GET /v1/me/player/queue" })
        assertTrue(requests.none { it.first == "PUT /v1/me/player/play" })
    }

    @Test
    fun librespotTellsTheNewOrderAtOnce() {
        soloist.direct = true
        playSecondDirectly()
        fun order(vararg ids: String) = soloist.event("""{"type":"queue_changed","upcoming":[${ids.joinToString { """{"uid":"$it#1","item":{"uri":"spotify:track:$it"}}""" }}]}""")
        fun shown() = player.state.value.queue.entries.drop(1).map { it.track.uri.substringAfterLast(':') }
        main { order("3", "4", "5") }
        await("em ordem") { shown() == listOf("3", "4", "5") }
        val ids = main { player.state.value.queue.entries.drop(1).associate { it.track.uri to it.id } }
        main { player.setShuffle(true) }
        await("aleatório pedido") { "set_shuffle true" in soloist.sent }
        main { soloist.event("""{"type":"queue_stale"}"""); order("5", "3", "4") }
        await("fora de ordem") { shown() == listOf("5", "3", "4") }
        // A mesma música mantém o número, para a lista mostrar que ela só mudou de lugar.
        assertEquals(ids, main { player.state.value.queue.entries.drop(1).associate { it.track.uri to it.id } })
        Thread.sleep(1_800)
        assertTrue(requests.none { it.first == "GET /v1/me/player/queue" })
    }

    private fun loaded() = JSONObject(main { soloist.sent.last { it.startsWith("load ") } }.removePrefix("load "))

    private fun JSONObject.uris() = getJSONArray("uris").let { list -> (0 until list.length()).map(list::getString) }

    @Test
    fun radioOfThePlayingSongKeepsThePointAndBringsOthers() {
        soloist.direct = true
        playSecondDirectly()
        main { soloist.state("playing", "2", 30_000); player.setRepeat(RepeatMode.ONE); soloist.sent.clear(); player.playRadio(second) }
        assertEquals("Musica 2", main { player.state.value.radioOf })
        await("pergunta") { soloist.sent.any { it.startsWith("ask ") } }
        val id = main { soloist.sent.first { it.startsWith("ask ") } }.split(' ')
        assertEquals(listOf("radio", second.uri), id.drop(2))
        main { soloist.event("""{"type":"answer","id":${id[1]},"value":{"uris":["spotify:track:2","spotify:track:8","spotify:track:9"]}}""") }
        await("rádio") { soloist.sent.any { it.startsWith("load ") } }
        assertEquals(listOf("spotify:track:2", "spotify:track:8", "spotify:track:9"), loaded().uris())
        assertEquals(30_000, loaded().getInt("position_ms"))
        // Repetindo uma música, a rádio nunca sairia do lugar.
        assertEquals(RepeatMode.OFF, main { player.state.value.repeat })
        assertTrue("set_repeat_track false" in soloist.sent)
    }

    @Test
    fun soloistBuildsTheRadioFromTheSameArtists() {
        main { soloist.start() }
        answers["/v1/search"] = 200 to """{"tracks":{"items":[{"uri":"spotify:track:7","name":"Sete"},{"uri":"spotify:track:2b","name":"Musica 2"},{"uri":"spotify:track:8","name":"Oito"}]}}"""
        main { player.playRadio(second.copy(artist = "Ana")) }
        await("rádio") { requests.any { it.first == "PUT /v1/me/player/play" } }
        assertEquals(listOf("spotify:track:2", "spotify:track:7", "spotify:track:8"), JSONObject(requests.last { it.first.endsWith("/play") }.second).uris())
    }

    @Test
    fun shuffleAndRepeatChosenWithTheEngineOffHoldWhenItStarts() {
        soloist.direct = true
        main { player.setShuffle(true); player.setRepeat(RepeatMode.ALL) }
        assertTrue(main { player.state.value.shuffle && player.state.value.repeat == RepeatMode.ALL })
        assertTrue(soloist.sent.isEmpty())
        val list = (1..40).map { second.copy(uri = "spotify:track:$it") }
        main { player.play(list, 4, player.state.value.shuffle) }
        await("pedido de tocar") { soloist.sent.any { it.startsWith("load ") } }
        val before = main { soloist.sent.takeWhile { !it.startsWith("load ") } }
        assertTrue("$before", before.containsAll(listOf("set_shuffle true", "set_repeat_context true")))
        // As músicas de antes da escolhida também entram no aleatório.
        assertEquals("spotify:track:1", loaded().uris().first())
        assertEquals("spotify:track:5", loaded().getJSONObject("offset").getString("uri"))
        // O motor que esqueceu a escolha ao começar a ouve de novo.
        main { soloist.sent.clear(); soloist.event("""{"type":"options_changed","options":{"shuffle":false,"repeat":"off"}}"""); soloist.state("playing", "5") }
        await("nova escolha") { soloist.sent.containsAll(listOf("set_shuffle true", "set_repeat_context true")) }
        main { soloist.event("""{"type":"options_changed","options":{"shuffle":true,"repeat":"context"}}""") }
        assertTrue(main { player.state.value.shuffle && player.state.value.repeat == RepeatMode.ALL })
    }

    @Test
    fun anotherDeviceTakesOverAndObeysTheButtons() {
        soloist.direct = true
        playSecondDirectly()
        main { soloist.state("playing", "2") }
        answers["/v1/me/player"] = 200 to """{"device":{"id":"tv","name":"Sala","type":"TV"},"is_playing":true,"shuffle_state":true,"repeat_state":"track","progress_ms":5000,"item":{"uri":"spotify:track:2","name":"Musica 2"}}"""
        runBlocking(Dispatchers.Main) { player.moveTo(SpotifyDevice("tv", "Sala", SpotifyDevice.Kind.TV, false)) }
        assertEquals("Sala", main { player.state.value.remoteDevice })
        assertTrue(main { player.state.value.isPlaying && player.state.value.shuffle && player.state.value.repeat == RepeatMode.ONE })
        // O motor daqui para, e isso não muda o que a tela mostra.
        main { soloist.state("paused", "2"); soloist.sent.clear(); player.next(); player.setRepeat(RepeatMode.OFF) }
        assertTrue(main { player.state.value.isPlaying })
        await("botões") { requests.any { it.first == "POST /v1/me/player/next" && it.second == "device_id=tv" } && requests.any { it.first == "PUT /v1/me/player/repeat" && "state=off" in it.second } }
        assertTrue(soloist.sent.isEmpty())
        // De volta para cá, uma resposta atrasada sobre a TV não pode levar o som de novo.
        val late = scope.launch { player.refreshRemote() }
        runBlocking(Dispatchers.Main) { player.moveTo(SpotifyDevice("", "Teste", SpotifyDevice.Kind.PHONE, false)); late.join() }
        assertNull(main { player.state.value.remoteDevice })
        assertTrue(requests.any { it.first == "PUT /v1/me/player" && "certo" in it.second })
        runBlocking(Dispatchers.Main) { player.moveTo(SpotifyDevice("tv", "Sala", SpotifyDevice.Kind.TV, false)) }
        answers["/v1/me/player"] = 200 to """{"device":{"id":"certo","name":"Teste"},"is_playing":true}"""
        runBlocking(Dispatchers.Main) { player.refreshRemote() }
        assertNull(main { player.state.value.remoteDevice })
    }

    @Test
    fun lyricsMayBeMissingOrFail() {
        soloist.direct = true
        fun asked(answer: String): Result<Lyrics?> {
            main { soloist.sent.clear() }
            var result: Result<Lyrics?>? = null
            main { scope.launch { result = runCatching { player.lyrics(second) } } }
            await("pergunta") { soloist.sent.any { it.startsWith("ask ") } }
            val id = main { soloist.sent.first { it.startsWith("ask ") } }.split(' ')[1]
            main { soloist.event("""{"type":"answer","id":$id,$answer}""") }
            await("resposta") { result != null }
            return result!!
        }
        assertEquals("Oi", asked(""""value":{"lyrics":{"syncType":"LINE_SYNCED","lines":[{"startTimeMs":"10","words":"Oi"}]}}""").getOrThrow()!!.lines.single().text)
        assertNull(asked(""""value":null""").getOrThrow())
        assertTrue(asked(""""failed":true""").exceptionOrNull() is SpotifyException)
    }

    @Test
    fun accountRefusedByLibrespotPointsToSoloist() {
        soloist.direct = true
        playSecondDirectly()
        main { soloist.event("""{"type":"playback_failed","reason":"key"}""") }
        await("aviso") { "Soloist" in player.state.value.error.orEmpty() && !player.state.value.isPlaying }
    }

    private fun playSecondDirectly() {
        main { player.playCollection(playlist, second) }
        await("pedido de tocar") { soloist.sent.any { it.startsWith("load ") } }
        main { soloist.state("buffering", "2") }
    }

    @Test
    fun anotherAppTakingTheSoundPauses() {
        playSecond()
        val manager = context.getSystemService(AudioManager::class.java)
        val other = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setOnAudioFocusChangeListener { }.build()
        main { manager.requestAudioFocus(other) }
        await("pausa") { !player.state.value.isPlaying && "pause" in soloist.sent }
        manager.abandonAudioFocusRequest(other)
    }

    @Test
    fun notificationPlayerMirrorsAndCommands() {
        playSecond()
        main {
            val session = player.sessionPlayer
            assertEquals("Musica 2", session.mediaMetadata.title)
            assertEquals(200_000L, session.duration)
            assertTrue(session.isPlaying)
            assertTrue(session.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
            session.seekToNext()
            session.seekTo(7_000)
            session.pause()
        }
        assertTrue(soloist.sent.containsAll(listOf("skip_next", "seek 7000", "pause")))
    }

    @Test
    fun closingHidesTheNotificationAndPlayingBringsItBack() {
        playSecond()
        main { player.togglePlayback(); player.release() }
        await("parada") { player.sessionPlayer.playbackState == Player.STATE_IDLE }
        assertEquals("Musica 2", main { player.sessionPlayer.mediaMetadata.title })
        main { player.sessionPlayer.play() }
        await("volta") { player.sessionPlayer.playbackState == Player.STATE_READY && player.sessionPlayer.playWhenReady }
    }

    @Test
    fun refusedTokenIsRenewedOnceAndRevokedAccessSignsOut() = runBlocking {
        assertTrue(api.isSaved("spotify:track:1"))
        accepted = "outro"
        refreshAnswer = 200 to """{"access_token":"outro","expires_in":3600,"refresh_token":"trocado"}"""
        assertTrue(api.isSaved("spotify:track:1"))
        assertEquals("trocado", secrets["refresh_token"])
        accepted = "nenhum"
        refreshAnswer = 503 to ""
        assertTrue(runCatching { api.isSaved("spotify:track:1") }.exceptionOrNull() is SpotifyException)
        assertTrue("falha do servidor não desconecta", auth.isSignedIn)
        refreshAnswer = 400 to """{"error":"invalid_grant"}"""
        assertTrue(runCatching { api.isSaved("spotify:track:1") }.exceptionOrNull() is SpotifyException)
        assertFalse(auth.isSignedIn)
        assertTrue(signedOut != null)
    }

    @Test
    fun homeShowsWhatArrivedAndOnlyFailsWithNothing() = runBlocking {
        val album = """{"uri":"spotify:album:a","name":"Disco","artists":[{"name":"Ana"}]}"""
        val track = """{"uri":"spotify:track:1","name":"Um","album":$album}"""
        listOf("me", "me/player/recently-played", "me/top/tracks", "me/top/artists", "me/playlists", "me/albums").forEach { answers["/v1/$it"] = 403 to "{}" }
        assertTrue(runCatching { api.home() }.exceptionOrNull() is SpotifyException)
        answers["/v1/me"] = 200 to """{"display_name":"Dell"}"""
        answers["/v1/me/player/recently-played"] = 200 to """{"items":[{"track":$track},{"track":$track}]}"""
        answers["/v1/me/playlists"] = 200 to """{"items":[{"uri":"spotify:playlist:1","name":"Descobertas","owner":{"id":"spotify"}},{"uri":"spotify:playlist:2","name":"Minha","owner":{"id":"eu"}},null]}"""
        val home = api.home()
        assertEquals("Dell", home.name)
        assertEquals(listOf("Disco"), home.recent.map { it.title })
        assertEquals(listOf("Descobertas"), home.madeForYou.map { it.title })
        assertEquals(listOf("Minha"), home.playlists.map { it.title })
        assertTrue(home.topTracks.isEmpty())
    }

    @Test
    fun hiddenPlaylistIsEmptyInsteadOfAnError() = runBlocking {
        answers["/v1/playlists/p/items"] = 404 to "{}"
        assertEquals(0, api.tracks(playlist, 0).items.size)
    }

    @Test
    fun oldSignInAsksForTheNewAccess() = runBlocking {
        assertFalse(auth.hasFullAccess)
        auth.signInUrl()
        refreshAnswer = 200 to """{"access_token":"a","expires_in":3600,"refresh_token":"r2"}"""
        auth.finishSignIn("codigo", secrets["state"], null)
        assertTrue(auth.hasFullAccess)
        auth.signOut()
        assertFalse(auth.hasFullAccess)
    }

    @Test
    fun signInRejectsAnAnswerItDidNotAskFor() = runBlocking {
        auth.signInUrl()
        assertTrue(runCatching { auth.finishSignIn("codigo", "falso", null) }.isFailure)
        assertTrue(requests.isEmpty())
        refreshAnswer = 200 to """{"access_token":"a","expires_in":3600,"refresh_token":"r2"}"""
        auth.finishSignIn("codigo", secrets["state"], null)
        assertEquals("r2", secrets["refresh_token"])
        assertTrue("code_verifier=" in requests.single().second)
    }

    @Test
    fun secretsAreNotStoredInPlainText() {
        val stored = context.getSharedPreferences("spotify_seguro", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse("guardado" in stored)
        assertEquals("guardado", SecretStore(context)["refresh_token"])
    }

    @Test
    fun askingForFriendsStartsTheEngineWithoutPlaying() {
        var answer: Result<List<player.core.domain.SpotifyFriend>>? = null
        fun ask() = main { answer = null; scope.launch { answer = runCatching { player.friends() } }; Unit }
        ask()
        await("pedido de amigos") { "friends" in soloist.sent }
        main { soloist.event("""{"type":"friends","friends":[{"user":{"uri":"spotify:user:ana","name":"Ana"},"item":{"uri":"spotify:track:9"},"playing":true}]}""") }
        await("resposta") { answer != null }
        assertEquals("Ana", answer!!.getOrThrow().single().name)
        assertEquals(false, main { player.state.value.isPlaying })

        main { soloist.sent.clear() }
        ask()
        await("segundo pedido") { "friends" in soloist.sent }
        main { soloist.event("""{"type":"friends"}""") }
        await("falha") { answer != null }
        assertTrue(answer!!.exceptionOrNull() is player.core.domain.SpotifyException)
    }
}
