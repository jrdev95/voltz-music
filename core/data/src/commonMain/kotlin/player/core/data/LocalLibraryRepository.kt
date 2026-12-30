package player.core.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import player.core.domain.DeviceLibrary
import player.core.domain.LibraryIndex
import player.core.domain.LibraryRepository
import player.core.domain.ScannedTrack
import player.core.domain.Track

class LocalLibraryRepository(
    private val dao: LibraryDao,
    private val device: DeviceLibrary,
    scope: CoroutineScope,
) : LibraryRepository {
    private val refreshing = Mutex()

    override val index: Flow<LibraryIndex> = dao.observeAvailable()
        .map { rows -> LibraryIndex(rows.map { it.toTrack() }) }
        .flowOn(Dispatchers.Default)
        .shareIn(scope, SharingStarted.Lazily, replay = 1)

    override suspend fun refresh() = refreshing.withLock {
        val scanned = device.scan() ?: return@withLock
        val (added, changed) = reconcile(dao.all(), scanned)
        if (added.isNotEmpty() || changed.isNotEmpty()) dao.apply(added, changed)
    }
}

internal data class LibraryChanges(val added: List<TrackEntity>, val changed: List<TrackEntity>)

/**
 * Decide o que mudou sem perder a identidade das músicas, da qual dependem favoritas e playlists.
 *
 * O id do Android não serve de identidade: ele muda quando o sistema refaz o índice. A música é
 * reconhecida pelo caminho e, se foi movida ou renomeada, pelo tamanho com a duração, desde que
 * só haja uma candidata.
 */
internal fun reconcile(known: List<TrackEntity>, scanned: List<ScannedTrack>): LibraryChanges {
    val byPath = known.groupBy { it.path }.mapValues { (_, same) -> same.maxBy { it.available } }
    val matches = HashMap<ScannedTrack, TrackEntity>()
    for (track in scanned) byPath[track.path]?.let { matches[track] = it }

    val used = matches.values.mapTo(HashSet()) { it.id }
    val missing = known.filter { it.id !in used }.groupBy { it.sizeBytes to it.durationMs }
    val newcomers = scanned.filter { it !in matches }.groupBy { it.sizeBytes to it.durationMs }
    for ((fingerprint, tracks) in newcomers) {
        val candidates = missing[fingerprint].orEmpty()
        if (tracks.size == 1 && candidates.size == 1) matches[tracks.single()] = candidates.single()
    }

    val kept = matches.values.mapTo(HashSet()) { it.id }
    val updated = matches.mapNotNull { (track, old) -> track.toEntity(old.id).takeIf { it != old } }
    val gone = known.filter { it.id !in kept && it.available }.map { it.copy(available = false) }
    return LibraryChanges(scanned.filter { it !in matches }.map { it.toEntity(0) }, updated + gone)
}

private fun ScannedTrack.toEntity(id: Long) = TrackEntity(
    id, uri, path, sizeBytes, title, artist, album, albumId, albumArtist,
    discNumber, trackNumber, year, durationMs, addedAtSeconds,
)

internal fun TrackEntity.toTrack() = Track(
    id, uri, title, artist, album, albumId, albumArtist, discNumber, trackNumber, year, durationMs, addedAtSeconds,
    folder = path.substringBeforeLast('/', "").ifEmpty { null },
)
