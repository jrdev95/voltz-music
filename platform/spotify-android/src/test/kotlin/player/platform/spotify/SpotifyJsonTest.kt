package player.platform.spotify

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import player.core.domain.SpotifyCollection

class SpotifyJsonTest {
    @Test
    fun pageSkipsRemovedAndLocalTracksButKeepsTheOffset() {
        val page = JSONObject(
            """{"items":[{"item":null},{"item":{"uri":"spotify:local:x","name":"Arquivo"}},
            {"item":{"uri":"spotify:track:1","name":"Um","duration_ms":1000,"artists":[{"name":"Ana"}],
            "album":{"name":"Disco","images":[{"url":"g","width":640},{"url":"m","width":300},{"url":"p","width":64}]}}}],
            "offset":50,"total":120,"next":"https://api.spotify.com/v1/x"}""",
        ).toPage { it.optJSONObject("item")?.toTrack() }
        assertEquals(listOf("Um"), page.items.map { it.title })
        assertEquals("m", page.items.single().coverUrl)
        assertEquals(53, page.next)
        assertEquals(120, page.total)
    }

    @Test
    fun lastPageHasNoNext() {
        assertNull(JSONObject("""{"items":[{}],"offset":0,"total":1,"next":null}""").toPage { it }.next)
        // Uma página vazia que promete outra prenderia a lista em um laço.
        assertNull(JSONObject("""{"items":[],"offset":0,"total":1,"next":"https://x"}""").toPage { it }.next)
    }

    @Test
    fun albumTracksBorrowTitleAndCoverFromTheAlbum() {
        val album = SpotifyCollection("spotify:album:a", "Disco", "Ana", "capa")
        val track = JSONObject("""{"uri":"spotify:track:1","name":"Um","artists":[{"name":"Ana"}],"duration_ms":1}""").toTrack(album)!!
        assertEquals("Disco", track.album)
        assertEquals("capa", track.coverUrl)
    }

    @Test
    fun challengeMatchesTheExampleOfRfc7636() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", SpotifyAuth.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }
}
