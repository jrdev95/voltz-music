package player.core.data

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

@Database(
    entities = [
        TrackEntity::class,
        FavoriteEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        PlayEntity::class,
        QueueEntity::class,
        PlaybackEntity::class,
    ],
    version = 2,
)
@ConstructedBy(PlayerDatabaseConstructor::class)
abstract class PlayerDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
    abstract fun favorites(): FavoritesDao
    abstract fun playlists(): PlaylistsDao
    abstract fun history(): HistoryDao
    abstract fun queue(): QueueDao
}

// O Room gera as implementações para cada plataforma.
@Suppress("KotlinNoActualForExpect")
expect object PlayerDatabaseConstructor : RoomDatabaseConstructor<PlayerDatabase> {
    override fun initialize(): PlayerDatabase
}

/** Músicas que sumiram do aparelho continuam aqui, com [available] falso: um cartão removido volta depois. */
@Entity(tableName = "tracks", indices = [Index("path")])
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val path: String,
    val sizeBytes: Long,
    val title: String,
    val artist: String?,
    val album: String?,
    val albumId: Long?,
    val albumArtist: String?,
    val discNumber: Int?,
    val trackNumber: Int?,
    val year: Int?,
    val durationMs: Long,
    val addedAtSeconds: Long,
    val available: Boolean = true,
)

@Entity(
    tableName = "favorites",
    foreignKeys = [ForeignKey(TrackEntity::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)],
)
data class FavoriteEntity(@PrimaryKey val trackId: Long, val addedAtMs: Long)

@Entity(tableName = "playlists")
data class PlaylistEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    indices = [Index("trackId")],
    foreignKeys = [
        ForeignKey(PlaylistEntity::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TrackEntity::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class PlaylistTrackEntity(val playlistId: Long, val trackId: Long, val position: Int)

@Entity(
    tableName = "plays",
    indices = [Index("trackId")],
    foreignKeys = [ForeignKey(TrackEntity::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)],
)
data class PlayEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val trackId: Long, val playedAtMs: Long)

@Entity(tableName = "queue")
data class QueueEntity(@PrimaryKey val position: Int, val trackId: Long, val originalOrder: Int)

/** Uma linha só. */
@Entity(tableName = "playback")
data class PlaybackEntity(
    @PrimaryKey val id: Int = 0,
    val queueIndex: Int,
    val positionMs: Long,
    val shuffled: Boolean,
    val repeat: String,
)

/** O SQLite vai junto com o app, para ter a mesma versão em todos os aparelhos. */
internal fun RoomDatabase.Builder<PlayerDatabase>.open(): PlayerDatabase =
    setDriver(BundledSQLiteDriver())
        // A versão 1 só existiu nos APKs de prova, sem nenhuma tela que gravasse nela.
        .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1)
        .build()
