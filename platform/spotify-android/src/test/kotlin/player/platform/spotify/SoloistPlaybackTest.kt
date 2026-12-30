package player.platform.spotify

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import player.core.domain.RepeatMode

class SoloistPlaybackTest {
    private fun SoloistPlayback.after(text: String) = after(JSONObject(text))

    private fun item(id: String, title: String) = """{"uri":"spotify:track:$id","entity_type":"track","decorations":{
        "identity":{"name":"$title"},
        "visual_identity":{"cover":[{"url":"https://i.scdn.co/image/p","size":"small"},{"url":"https://i.scdn.co/image/g","size":"large"}]},
        "parent":{"entity":{"uri":"spotify:album:a","decorations":{"identity":{"name":"Disco"}}}},
        "creators":[{"entity":{"decorations":{"identity":{"name":"Ana"}}}},{"entity":{"decorations":{"identity":{"name":"Bia"}}}}],
        "playback":{"duration_ms":180000}}}"""

    private val playing = SoloistPlayback().after(
        """{"type":"playback_state","status":"playing","item":${item("1", "Um")},"context":{"uri":"spotify:playlist:p"},
        "position":{"position_ms":1000,"timestamp_ms":50000,"speed":1.0},"options":{"shuffle":true,"repeat":"context"},
        "audio_quality":{"tier":"lossless","source_bit_depth":24}}""",
    )

    @Test
    fun readsEverythingTheScreensShow() {
        val track = playing.track!!
        assertEquals("Um", track.title)
        assertEquals("Ana, Bia", track.artist)
        assertEquals("Disco", track.album)
        assertEquals(180_000L, track.durationMs)
        assertEquals("https://i.scdn.co/image/g", track.coverUrl)
        assertTrue(track.isSpotify && track.id < 0)
        assertEquals("spotify:playlist:p", playing.contextUri)
        assertTrue(playing.shuffle)
        assertEquals(RepeatMode.ALL, playing.repeat)
        assertEquals("Sem perdas, 24 bits", playing.quality)
        val librespot = playing.after(JSONObject("""{"type":"track_changed","item":${item("9", "Nove")},"audio_quality":{"tier":"very_high","codec":"Ogg Vorbis","kbps":320}}"""))
        assertEquals("Muito alta, Ogg Vorbis de 320 kbps", librespot.quality)
    }

    @Test
    fun positionAdvancesOnlyWhilePlayingAndStopsAtTheEnd() {
        assertEquals(3_000L, playing.positionAt(52_000))
        assertEquals(180_000L, playing.positionAt(9_000_000))
        val paused = playing.after("""{"type":"position_sync","position":{"position_ms":4000,"timestamp_ms":53000,"speed":0.0}}""")
        assertEquals(4_000L, paused.positionAt(9_000_000))
    }

    @Test
    fun partialEventsKeepTheRest() {
        val paused = playing.after("""{"type":"playback_changed","status":"paused"}""")
        assertFalse(paused.isPlaying)
        assertEquals("Um", paused.track?.title)
        assertEquals("Dois", paused.after("""{"type":"track_changed","item":${item("2", "Dois")}}""").track?.title)
        assertEquals(RepeatMode.ONE, paused.after("""{"type":"options_changed","options":{"shuffle":false,"repeat":"track"}}""").repeat)
        assertEquals(playing, playing.after("""{"type":"command_result","ok":true}"""))
    }

    @Test
    fun queueKeepsRepeatedTracksApartAndSkipsBrokenEntries() {
        val queue = playing.after(
            """{"type":"queue_changed","upcoming":[{"uid":"a","item":${item("2", "Dois")}},{"uid":"b"},{"uid":"c","item":${item("2", "Dois")}}]}""",
        ).upcoming
        assertEquals(2, queue.size)
        assertEquals(2, queue.map { it.id }.toSet().size)
    }

    @Test
    fun emptyPlaybackClearsTheTrack() {
        assertNull(playing.after("""{"type":"playback_state","status":"idle","item":null}""").track)
    }

    @Test
    fun readsFriendsFromBothLists() {
        val now = 1_798_632_000_000L // 2026-12-30T12:00:00Z
        val list = org.json.JSONArray(
            """[{"user":{"uri":"spotify:user:ana","name":"Ana","image":"spotify:image:abc"},"playing":true,"at":"2026-12-30T11:50:00.5Z",
            "item":{"uri":"spotify:track:1","decorations":{"identity":{"name":"Nuvem"}}}},
            {"user":{"uri":"spotify:user:beto","name":null,"image":null},"playing":false,"at":${now - 7_200_000},"item":{"uri":"spotify:track:2"}},
            {"user":{"uri":"spotify:user:sem"},"playing":false}]""",
        )
        val (ana, beto) = readFriends(list, now).also { assertEquals(2, it.size) }
        assertEquals("https://i.scdn.co/image/abc", ana.photoUrl)
        assertEquals("Nuvem", ana.track.title)
        assertEquals(true, ana.listeningNow)
        assertEquals(9, ana.minutesAgo)
        assertEquals("beto", beto.name)
        assertEquals(null, beto.photoUrl)
        assertEquals(120, beto.minutesAgo)
    }
}
