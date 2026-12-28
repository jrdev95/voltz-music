package player.core.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import player.core.domain.FavoritesRepository
import player.core.domain.HistoryRepository
import player.core.domain.PlayQueue
import player.core.domain.Playlist
import player.core.domain.PlaylistsRepository
import player.core.domain.QueueEntry
import player.core.domain.QueueStore
import player.core.domain.RepeatMode
import player.core.domain.SavedQueue
import kotlin.time.Clock

private const val HISTORY_LIMIT = 100

private fun nowMs() = Clock.System.now().toEpochMilliseconds()

class RoomFavoritesRepository(private val dao: FavoritesDao) : FavoritesRepository {
    override fun observe() = dao.observe()

    override suspend fun set(trackId: Long, favorite: Boolean) {
        if (favorite) dao.add(FavoriteEntity(trackId, nowMs())) else dao.remove(trackId)
    }
}

class RoomPlaylistsRepository(private val dao: PlaylistsDao) : PlaylistsRepository {
    override fun observeAll(): Flow<List<Playlist>> =
        dao.observeAll().map { rows -> rows.map { Playlist(it.id, it.name, it.trackCount) } }

    override fun observeTracks(playlistId: Long) = dao.observeTracks(playlistId)
    override suspend fun create(name: String) = dao.create(PlaylistEntity(name = name))
    override suspend fun rename(playlistId: Long, name: String) = dao.rename(playlistId, name)
    override suspend fun delete(playlistId: Long) = dao.delete(playlistId)
    override suspend fun add(playlistId: Long, trackIds: List<Long>) = dao.add(playlistId, trackIds)
    override suspend fun remove(playlistId: Long, trackId: Long) = dao.remove(playlistId, trackId)
    override suspend fun move(playlistId: Long, trackId: Long, beforeTrackId: Long?) =
        dao.move(playlistId, trackId, beforeTrackId)
}

class RoomHistoryRepository(private val dao: HistoryDao) : HistoryRepository {
    override fun observeRecent() = dao.observeRecent(HISTORY_LIMIT)
    override fun observeMostPlayed() = dao.observeMostPlayed(HISTORY_LIMIT)
    override suspend fun record(trackId: Long) = dao.add(PlayEntity(trackId = trackId, playedAtMs = nowMs()))
    override suspend fun clear() = dao.clear()
}

class RoomQueueStore(private val queue: QueueDao, private val library: LibraryDao) : QueueStore {
    override suspend fun save(queue: PlayQueue, positionMs: Long, repeat: RepeatMode) = this.queue.replace(
        queue.entries.mapIndexed { i, entry -> QueueEntity(i, entry.track.id, entry.order) },
        PlaybackEntity(queueIndex = queue.index, positionMs = positionMs, shuffled = queue.shuffled, repeat = repeat.name),
    )

    override suspend fun savePosition(index: Int, positionMs: Long) = queue.updatePosition(index, positionMs)

    override suspend fun load(): SavedQueue? {
        val playback = queue.playback() ?: return null
        val tracks = library.all().filter { it.available }.associateBy { it.id }
        val saved = queue.entries()
        val entries = saved.mapNotNull { row ->
            tracks[row.trackId]?.let { QueueEntry(row.position + 1L, it.toTrack(), row.originalOrder) }
        }
        if (entries.isEmpty()) return null
        // Músicas que sumiram antes da atual deslocam o índice. Se a própria atual sumiu, toca a seguinte do início.
        val index = entries.count { it.id <= playback.queueIndex }.coerceAtMost(entries.lastIndex)
        val sameTrack = entries[index].id == playback.queueIndex + 1L
        return SavedQueue(
            queue = PlayQueue(entries, index, playback.shuffled),
            positionMs = if (sameTrack) playback.positionMs else 0,
            repeat = RepeatMode.entries.firstOrNull { it.name == playback.repeat } ?: RepeatMode.OFF,
        )
    }
}
