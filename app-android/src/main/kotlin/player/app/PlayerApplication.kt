package player.app

import android.app.Application
import android.content.Context
import android.util.Log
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
import player.core.domain.DeviceLibrary
import player.core.domain.FavoritesRepository
import player.core.domain.HistoryRepository
import player.core.domain.LibraryRepository
import player.core.domain.PlayerController
import player.core.domain.PlaylistsRepository
import player.core.domain.QueueStore
import player.features.ArtworkLoader
import player.features.PlayerServices
import player.platform.audio.Media3PlayerController
import player.platform.audio.PlaybackHost
import player.platform.library.MediaStoreLibrary

class PlayerApplication : Application(), PlaybackHost {
    override val playerController: Media3PlayerController by inject()
    override val favorites: FavoritesRepository by inject()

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
    single { Media3PlayerController(get<Context>(), get(), get(), get()) } bind PlayerController::class
    single<ArtworkLoader> { ThumbnailArtworkLoader(get()) }
    single { PlayerServices(get(), get(), get(), get(), get(), get()) }
}
