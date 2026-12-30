package player.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals

internal fun track(
    id: Long,
    title: String = "Faixa $id",
    artist: String? = null,
    album: String? = null,
    albumId: Long? = null,
    albumArtist: String? = null,
    disc: Int? = null,
    number: Int? = null,
) = Track(id, "content://$id", title, artist, album, albumId, albumArtist, disc, number, null, 1000, 0)

class LibraryIndexTest {
    @Test
    fun sortsIgnoringAccentsAndPutsSymbolsLast() {
        val index = LibraryIndex(listOf(track(1, "Zebra"), track(2, "99 Luftballons"), track(3, "Água"), track(4, "agora")))
        assertEquals(listOf("agora", "Água", "Zebra", "99 Luftballons"), index.tracks.map { it.title })
    }

    @Test
    fun albumFollowsDiscAndTrackNumber() {
        val index = LibraryIndex(
            listOf(
                track(1, album = "A", albumId = 9, disc = 2, number = 1),
                track(2, album = "A", albumId = 9, disc = 1, number = 10),
                track(3, album = "A", albumId = 9, number = 2),
            ),
        )
        assertEquals(listOf(3L, 2L, 1L), index.albums.single().tracks.map { it.id })
    }

    @Test
    fun albumArtistIsCreditedThenSharedThenVarious() {
        val index = LibraryIndex(
            listOf(
                track(1, artist = "X feat. Y", album = "A", albumId = 1, albumArtist = "X"),
                track(2, artist = "X", album = "B", albumId = 2),
                track(3, artist = "X", album = "C", albumId = 3),
                track(4, artist = "Z", album = "C", albumId = 3),
                track(5, album = "D", albumId = 4),
            ),
        )
        assertEquals(listOf("X", "X", LibraryIndex.VARIOUS_ARTISTS, null), index.albums.map { it.artist })
    }

    @Test
    fun searchIgnoresAccentsAndMatchesEveryWord() {
        val index = LibraryIndex(listOf(track(1, "Coração", artist = "Fulano"), track(2, "Coração", artist = "Outro")))
        assertEquals(listOf(1L), index.search("coracao FULANO").map { it.id })
        assertEquals(2, index.search("  ").size)
    }

    @Test
    fun tracksKeepRequestedOrderAndSkipMissing() {
        val index = LibraryIndex(listOf(track(1), track(2)))
        assertEquals(listOf(2L, 1L), index.tracks(listOf(2, 7, 1)).map { it.id })
    }

    @Test
    fun groupsTracksByTheFolderTheyAreIn() {
        val index = LibraryIndex(
            listOf(
                track(1, "B").copy(folder = "external_primary/Music/Rock"),
                track(2, "A").copy(folder = "external_primary/Music/Rock"),
                track(3).copy(folder = "external_primary/Music"),
                track(4).copy(folder = "1a2b-3c4d"),
                track(5),
            ),
        )
        assertEquals(listOf("Cartão de memória", "Music", "Rock"), index.folders.map { it.name })
        assertEquals(listOf("", "Armazenamento interno", "Armazenamento interno/Music"), index.folders.map { it.parent })
        assertEquals(listOf(2L, 1L), index.folders.last().tracks.map { it.id })
    }
}
