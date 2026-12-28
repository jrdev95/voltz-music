package player.core.data

import androidx.room.Room
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import player.core.domain.DeviceLibrary
import player.core.domain.PlayQueue
import player.core.domain.RepeatMode
import player.core.domain.ScannedTrack

class DatabaseTest {
    private val file = File.createTempFile("player", ".db").apply { delete() }
    private var database = open()

    private fun open() = Room.databaseBuilder<PlayerDatabase>(file.absolutePath).open()

    private fun reopen() {
        database.close()
        database = open()
    }

    @AfterTest
    fun cleanUp() {
        database.close()
        listOf("", "-wal", "-shm", ".lck").forEach { File(file.path + it).delete() }
    }

    private fun song(path: String, size: Long = path.hashCode().toLong(), uri: String = path) =
        ScannedTrack(uri, path, size, path, null, null, null, null, null, null, null, 1000, 0)

    /** Sincroniza e devolve os ids pelo caminho. */
    private suspend fun sync(vararg songs: ScannedTrack): Map<String, Long> {
        val (added, changed) = reconcile(database.library().all(), songs.toList())
        database.library().apply(added, changed)
        return database.library().observeAvailable().first().associate { it.path to it.id }
    }

    @Test
    fun movedAndReindexedFilesKeepIdentity() = runTest {
        val before = sync(song("a", 1), song("b", 2))
        val after = sync(song("pasta/a", 1, uri = "outro"), song("b", 2, uri = "novo"))
        assertEquals(before["a"], after["pasta/a"])
        assertEquals(before["b"], after["b"])
        assertEquals("novo", database.library().all().single { it.path == "b" }.uri)
    }

    @Test
    fun editedTagsKeepIdentityByPath() = runTest {
        assertEquals(sync(song("a", 1)), sync(song("a", 99)))
    }

    @Test
    fun ambiguousMoveIsNotGuessed() = runTest {
        val before = sync(song("a", 1), song("b", 1))
        val after = sync(song("c", 1), song("d", 1))
        assertEquals(emptySet(), before.values.toSet() intersect after.values.toSet())
    }

    @Test
    fun unchangedLibraryWritesNothing() = runTest {
        sync(song("a"), song("b"))
        val changes = reconcile(database.library().all(), listOf(song("a"), song("b")))
        assertEquals(LibraryChanges(emptyList(), emptyList()), changes)
    }

    @Test
    fun removedCardComesBackWithFavoritesAndPlaylists() = runTest {
        val id = sync(song("a")).getValue("a")
        val favorites = RoomFavoritesRepository(database.favorites())
        val playlists = RoomPlaylistsRepository(database.playlists())
        favorites.set(id, true)
        val playlist = playlists.create("Lista")
        playlists.add(playlist, listOf(id))

        assertEquals(emptyMap(), sync())
        assertEquals(0, playlists.observeAll().first().single().trackCount)
        assertEquals(id, sync(song("a")).getValue("a"))
        assertEquals(listOf(id), favorites.observe().first())
        assertEquals(1, playlists.observeAll().first().single().trackCount)
    }

    @Test
    fun failedScanChangesNothing() = runTest {
        sync(song("a"))
        val broken = object : DeviceLibrary {
            override val changes = emptyFlow<Unit>()
            override suspend fun scan(): List<ScannedTrack>? = null
        }
        LocalLibraryRepository(database.library(), broken, backgroundScope).refresh()
        assertEquals(1, database.library().observeAvailable().first().size)
    }

    @Test
    fun favoritesAreUniqueAndSurviveReopening() = runTest {
        val ids = sync(song("a"), song("b")).values.toList()
        RoomFavoritesRepository(database.favorites()).run {
            set(ids[0], true)
            set(ids[0], true)
            set(ids[1], true)
            set(ids[1], false)
        }
        reopen()
        assertEquals(listOf(ids[0]), database.favorites().observe().first())
    }

    @Test
    fun playlistAddsOnceMovesAndRemoves() = runTest {
        val (a, b, c) = sync(song("a"), song("b"), song("c")).toSortedMap().values.toList()
        val playlists = RoomPlaylistsRepository(database.playlists())
        val list = playlists.create("Lista")
        assertEquals(2, playlists.add(list, listOf(a, b, a)))
        assertEquals(1, playlists.add(list, listOf(b, c)))
        playlists.move(list, c, beforeTrackId = a)
        assertEquals(listOf(c, a, b), playlists.observeTracks(list).first())
        playlists.move(list, c, beforeTrackId = null)
        assertEquals(listOf(a, b, c), playlists.observeTracks(list).first())
        playlists.remove(list, b)
        assertEquals(listOf(a, c), playlists.observeTracks(list).first())
        playlists.delete(list)
        assertEquals(emptyList(), playlists.observeAll().first())
        assertEquals(3, database.library().all().size)
    }

    @Test
    fun historyListsRecentAndMostPlayed() = runTest {
        val (a, b) = sync(song("a"), song("b")).toSortedMap().values.toList()
        val history = RoomHistoryRepository(database.history())
        listOf(a, a, b).forEach { history.record(it) }
        assertEquals(listOf(b, a), history.observeRecent().first())
        assertEquals(listOf(a, b), history.observeMostPlayed().first())
        history.clear()
        assertEquals(emptyList(), history.observeRecent().first())
    }

    private fun store() = RoomQueueStore(database.queue(), database.library())

    private suspend fun queueOf(vararg names: String, index: Int): PlayQueue {
        sync(*names.map { song(it) }.toTypedArray())
        return PlayQueue.of(database.library().all().sortedBy { it.path }.map { it.toTrack() }, index)
    }

    @Test
    fun queueResumesAfterReopening() = runTest {
        assertNull(store().load())
        val queue = queueOf("a", "b", "c", index = 0).shuffle().copy(index = 1)
        store().save(queue, 5, RepeatMode.ALL)
        store().savePosition(2, 42_000)
        reopen()
        val saved = store().load()!!
        assertEquals(queue.entries.map { it.track }, saved.queue.entries.map { it.track })
        assertEquals(listOf("a", "b", "c"), saved.queue.unshuffle().entries.map { it.track.title })
        assertEquals(2, saved.queue.index)
        assertEquals(42_000, saved.positionMs)
        assertEquals(RepeatMode.ALL, saved.repeat)
        assertEquals(true, saved.queue.shuffled)
    }

    @Test
    fun queueSkipsTracksThatDisappeared() = runTest {
        store().save(queueOf("a", "b", "c", index = 1), 9_000, RepeatMode.OFF)
        sync(song("b"), song("c"))
        store().load()!!.let {
            assertEquals("b", it.queue.current?.track?.title)
            assertEquals(9_000, it.positionMs)
        }
        sync(song("a"), song("c"))
        store().load()!!.let {
            assertEquals("c", it.queue.current?.track?.title)
            assertEquals(0, it.positionMs)
        }
        sync()
        assertNull(store().load())
    }
}
