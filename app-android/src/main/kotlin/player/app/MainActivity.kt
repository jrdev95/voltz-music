package player.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import player.core.domain.LibraryRepository
import player.designsystem.PlayerTheme
import player.features.LibraryAccess
import player.features.PlayerApp
import player.features.PlayerServices
import player.features.diagnostics.DiagnosticsScreen
import player.features.rememberNavigator
import player.platform.audio.AudioEngine
import player.platform.audio.Media3PlayerController
import player.platform.library.MediaStoreLibrary

class MainActivity : ComponentActivity() {
    private val services: PlayerServices by inject()
    private val controller: Media3PlayerController by inject()
    private val library: LibraryRepository by inject()
    private val processScope: CoroutineScope by inject()

    private var access by mutableStateOf(LibraryAccess.NOT_ASKED)
    private var reading by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val navigator = rememberNavigator()
            BackHandler(enabled = navigator.canGoBack, onBack = navigator::back)
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) openLibrary() else access = LibraryAccess.DENIED
            }
            PlayerTheme {
                PlayerApp(
                    services = services,
                    navigator = navigator,
                    access = access,
                    readingLibrary = reading,
                    requestAccess = {
                        // Depois de duas recusas o Android não mostra mais o pedido, só as configurações resolvem.
                        if (access == LibraryAccess.DENIED && !shouldShowRequestPermissionRationale(MediaStoreLibrary.AUDIO_PERMISSION)) {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                        } else {
                            permission.launch(MediaStoreLibrary.AUDIO_PERMISSION)
                        }
                    },
                    scope = processScope,
                    diagnostics = { Diagnostics(controller.engine, it) },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (MediaStoreLibrary.hasAudioPermission(this)) openLibrary()
        else if (access == LibraryAccess.GRANTED) access = LibraryAccess.NOT_ASKED
    }

    private fun openLibrary() {
        access = LibraryAccess.GRANTED
        reading = true
        // No escopo do processo: girar a tela não pode cancelar a leitura pela metade.
        processScope.launch {
            try {
                library.refresh()
            } finally {
                reading = false
            }
        }
    }
}

@Composable
private fun Diagnostics(engine: AudioEngine, modifier: Modifier) {
    var equalizer by remember { mutableStateOf(engine.equalizerSettings) }
    var snapshot by remember { mutableStateOf(engine.snapshot()) }
    LaunchedEffect(engine) {
        while (true) {
            // Os quadros param com a tela apagada: não há ninguém para ler as medições.
            withFrameMillis { }
            snapshot = engine.snapshot()
            delay(250)
        }
    }
    DiagnosticsScreen(
        version = BuildConfig.VERSION_NAME,
        equalizer = equalizer,
        changeEqualizer = {
            equalizer = it
            engine.equalizerSettings = it
        },
        readings = snapshot.toReadings(equalizer.enabled),
        resetMeter = engine::resetScreenOffMeter,
        modifier = modifier,
    )
}
