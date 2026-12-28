package player.core.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Query("SELECT * FROM tracks WHERE available = 1")
    fun observeAvailable(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks")
    suspend fun all(): List<TrackEntity>

    @Insert
    suspend fun insert(tracks: List<TrackEntity>)

    @Update
    suspend fun update(tracks: List<TrackEntity>)

    @Transaction
    suspend fun apply(added: List<TrackEntity>, changed: List<TrackEntity>) {
        insert(added)
        update(changed)
    }
}

@Dao
interface FavoritesDao {
    @Query("SELECT trackId FROM favorites ORDER BY addedAtMs DESC, trackId DESC")
    fun observe(): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE trackId = :trackId")
    suspend fun remove(trackId: Long)
}

data class PlaylistRow(val id: Long, val name: String, val trackCount: Int)

@Dao
interface PlaylistsDao {
    @Query(
        """SELECT p.id, p.name, COUNT(t.id) AS trackCount FROM playlists p
        LEFT JOIN playlist_tracks e ON e.playlistId = p.id
        LEFT JOIN tracks t ON t.id = e.trackId AND t.available = 1
        GROUP BY p.id ORDER BY p.name COLLATE NOCASE, p.id""",
    )
    fun observeAll(): Flow<List<PlaylistRow>>

    @Query("SELECT trackId FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position")
    fun observeTracks(playlistId: Long): Flow<List<Long>>

    @Query("SELECT trackId FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position")
    suspend fun trackIds(playlistId: Long): List<Long>

    @Insert
    suspend fun create(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :playlistId")
    suspend fun rename(playlistId: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun delete(playlistId: Long)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun remove(playlistId: Long, trackId: Long)

    @Upsert
    suspend fun put(tracks: List<PlaylistTrackEntity>)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun nextPosition(playlistId: Long): Int

    @Transaction
    suspend fun add(playlistId: Long, trackIds: List<Long>): Int {
        val new = trackIds.distinct() - trackIds(playlistId).toSet()
        val first = nextPosition(playlistId)
        put(new.mapIndexed { i, id -> PlaylistTrackEntity(playlistId, id, first + i) })
        return new.size
    }

    @Transaction
    suspend fun move(playlistId: Long, trackId: Long, beforeTrackId: Long?) {
        val ids = trackIds(playlistId).toMutableList()
        if (trackId == beforeTrackId || !ids.remove(trackId)) return
        val at = ids.indexOf(beforeTrackId).takeIf { it >= 0 } ?: ids.size
        ids.add(at, trackId)
        put(ids.mapIndexed { i, id -> PlaylistTrackEntity(playlistId, id, i) })
    }
}

@Dao
interface HistoryDao {
    @Query("SELECT trackId FROM plays GROUP BY trackId ORDER BY MAX(id) DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<Long>>

    @Query("SELECT trackId FROM plays GROUP BY trackId ORDER BY COUNT(*) DESC, MAX(id) DESC LIMIT :limit")
    fun observeMostPlayed(limit: Int): Flow<List<Long>>

    @Insert
    suspend fun add(play: PlayEntity)

    @Query("DELETE FROM plays")
    suspend fun clear()
}

@Dao
interface QueueDao {
    @Query("SELECT * FROM queue ORDER BY position")
    suspend fun entries(): List<QueueEntity>

    @Query("SELECT * FROM playback")
    suspend fun playback(): PlaybackEntity?

    @Query("DELETE FROM queue")
    suspend fun clear()

    @Insert
    suspend fun insert(entries: List<QueueEntity>)

    @Upsert
    suspend fun put(playback: PlaybackEntity)

    @Query("UPDATE playback SET queueIndex = :index, positionMs = :positionMs")
    suspend fun updatePosition(index: Int, positionMs: Long)

    @Transaction
    suspend fun replace(entries: List<QueueEntity>, playback: PlaybackEntity) {
        clear()
        insert(entries)
        put(playback)
    }
}
