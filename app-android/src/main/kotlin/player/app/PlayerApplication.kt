package player.app

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.bind
import org.koin.dsl.module
import player.core.data.LocalLibraryRepository
import player.core.data.PlayerDatabase
import player.core.data.RoomFavoritesRepository
import player.core.data.RoomHistoryRepository
import player.core.data.RoomPlaylistsRepository
import player.core.data.RoomQueueStore
import player.core.data.createPlayerDatabase
import player.core.domain.CurrentFavorite
import player.core.domain.DeviceLibrary
import player.core.domain.FavoritesRepository
import player.core.domain.HistoryRepository
import player.core.domain.LibraryRepository
import player.core.domain.PlayerController
import player.core.domain.PlaylistsRepository
import player.core.domain.QueueStore
import player.core.domain.SwitchingPlayer
import player.features.ArtworkLoader
import player.features.EqualizerHost
import player.features.PlayerServices
import player.platform.audio.Media3PlayerController
import player.platform.audio.PlaybackHost
import player.platform.library.MediaStoreLibrary
import player.platform.spotify.Spotify
import player.platform.spotify.SpotifyHost

class PlayerApplication : Application(), PlaybackHost, SpotifyHost {
    override val localPlayer: Media3PlayerController by inject()
    override val player: SwitchingPlayer by inject()
    override val favorite: CurrentFavorite by inject()
    override val spotify: Spotify by inject()
    override val spotifySessionPlayer: Player get() = spotify.sessionPlayer

    override fun releasePlayers() {
        localPlayer.releaseService()
        spotify.release()
    }

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@PlayerApplication)
            modules(appModule)
        }
        get<CoroutineScope>().launch {
            // Copiar um álbum gera dezenas de avisos seguidos.
            get<DeviceLibrary>().changes.debounce(1_000).collect { get<LibraryRepository>().refresh() }
        }
    }
}

private val appModule = module {
    /** Dura enquanto o processo existir. O player exige a thread principal. */
    single {
        CoroutineScope(
            SupervisorJob() + Dispatchers.Main.immediate +
                CoroutineExceptionHandler { _, error -> Log.e("Player", "Uma tarefa em segundo plano falhou", error) },
        )
    }
    single<PlayerDatabase> { createPlayerDatabase(get()) }
    single<FavoritesRepository> { RoomFavoritesRepository(get<PlayerDatabase>().favorites()) }
    single<PlaylistsRepository> { RoomPlaylistsRepository(get<PlayerDatabase>().playlists()) }
    single<HistoryRepository> { RoomHistoryRepository(get<PlayerDatabase>().history()) }
    single<QueueStore> { get<PlayerDatabase>().let { RoomQueueStore(it.queue(), it.library()) } }
    single<DeviceLibrary> { MediaStoreLibrary(get()) }
    single<LibraryRepository> { LocalLibraryRepository(get<PlayerDatabase>().library(), get(), get()) }
    single { Media3PlayerController(get<Context>(), get(), get(), get()) }
    single<EqualizerHost>(createdAtStart = true) { SavedEqualizer(get(), get<Media3PlayerController>().engine) }
    single { Spotify(get<Context>(), get(), keepAlive = get<Media3PlayerController>()::keepAlive) }
    single { SwitchingPlayer(get<Media3PlayerController>(), get<Spotify>().player, get()) } bind PlayerController::class
    single { CurrentFavorite(get<PlayerController>().state, get(), get<Spotify>().catalog, get()) }
    single<ArtworkLoader> { ThumbnailArtworkLoader(get(), get<Spotify>()::picture) }
    single {
        val spotify = get<Spotify>()
        val local = get<Media3PlayerController>()
        val context = get<Context>()
        PlayerServices(
            get(), get(), get(), get(), get(), get(), get(), spotify, spotify.catalog, spotify.player,
            quality = { local.engine.snapshot().format() }, spotifyQuality = spotify::quality, notes = local::notes, equalizer = get(),
            share = { share(context, it) }, openSoundOutput = { openSoundOutput(context) },
        )
    }
}
