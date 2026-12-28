package player.core.domain

import kotlinx.coroutines.flow.Flow

interface LibraryRepository {
    val index: Flow<LibraryIndex>

    /** Compara o aparelho com o banco. Só chamar com a permissão de áudio concedida. */
    suspend fun refresh()
}

/** O índice de músicas do sistema. */
interface DeviceLibrary {
    /** Avisa que algo mudou no aparelho. */
    val changes: Flow<Unit>

    /** Todas as músicas, ou nulo se nada mudou desde a última leitura entregue ou se a leitura falhou. */
    suspend fun scan(): List<ScannedTrack>?
}

data class ScannedTrack(
    val uri: String,
    /** Volume, pasta e nome do arquivo. Reconhece a mesma música entre leituras. */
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
)
