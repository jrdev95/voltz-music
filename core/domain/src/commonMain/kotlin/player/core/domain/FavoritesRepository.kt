package player.core.domain

import kotlinx.coroutines.flow.Flow

interface FavoritesRepository {
    /** Da mais recente à mais antiga. */
    fun observe(): Flow<List<Long>>
    suspend fun set(trackId: Long, favorite: Boolean)
}

interface PlaylistsRepository {
    fun observeAll(): Flow<List<Playlist>>
    fun observeTracks(playlistId: Long): Flow<List<Long>>
    suspend fun create(name: String): Long
    suspend fun rename(playlistId: Long, name: String)
    suspend fun delete(playlistId: Long)

    /** Ignora as que já estão na playlist e devolve quantas entraram. */
    suspend fun add(playlistId: Long, trackIds: List<Long>): Int
    suspend fun remove(playlistId: Long, trackId: Long)

    /** Coloca [trackId] logo antes de [beforeTrackId], ou no fim se for nulo. */
    suspend fun move(playlistId: Long, trackId: Long, beforeTrackId: Long?)
}

interface HistoryRepository {
    /** Cada música uma vez, da mais recente à mais antiga. */
    fun observeRecent(): Flow<List<Long>>
    fun observeMostPlayed(): Flow<List<Long>>
    suspend fun record(trackId: Long)
    suspend fun clear()
}
