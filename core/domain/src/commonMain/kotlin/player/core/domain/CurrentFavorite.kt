package player.core.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Se a música atual é favorita. Nulo quando não há música ou não dá para saber.
 *
 * As do Spotify ficam só na conta da pessoa, como as regras dele pedem: nada é copiado para cá.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CurrentFavorite(
    private val player: StateFlow<PlayerState>,
    private val favorites: FavoritesRepository,
    private val catalog: SpotifyCatalog,
    private val scope: CoroutineScope,
) {
    private var onSpotify = MutableStateFlow<Boolean?>(null)

    val state: StateFlow<Boolean?> = player.map { it.current }
        .distinctUntilChanged { a, b -> a?.uri == b?.uri }
        .flatMapLatest { track ->
            when {
                track == null -> flowOf(null)
                track.isSpotify -> savedOnSpotify(track.uri)
                else -> favorites.observe().map { track.id in it }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    private fun savedOnSpotify(uri: String): Flow<Boolean?> = flow {
        val saved = MutableStateFlow<Boolean?>(null)
        onSpotify = saved
        emit(null)
        try {
            saved.value = catalog.isSaved(uri)
        } catch (_: SpotifyException) {
            // Sem resposta, o botão não aparece.
        }
        emitAll(saved)
    }

    fun toggle() {
        val track = player.value.current ?: return
        val now = state.value ?: return
        val spotify = onSpotify
        scope.launch {
            if (!track.isSpotify) return@launch favorites.set(track.id, track.id !in favorites.observe().first())
            spotify.value = !now
            try {
                catalog.setSaved(track.uri, !now)
            } catch (_: SpotifyException) {
                spotify.value = now
            }
        }
    }
}
