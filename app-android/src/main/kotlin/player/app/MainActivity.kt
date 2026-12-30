package player.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import player.core.domain.LibraryRepository
import player.designsystem.Appearance
import player.features.AppearanceHost
import player.features.EqualizerHost
import player.features.LibraryAccess
import player.features.PlayerApp
import player.features.PlayerServices
import player.features.Tab
import player.features.diagnostics.DiagnosticsScreen
import player.features.rememberNavigator
import player.platform.audio.AudioEngine
import player.platform.audio.Media3PlayerController
import player.platform.library.MediaStoreLibrary
import player.platform.spotify.Spotify

class MainActivity : ComponentActivity() {
    private val services: PlayerServices by inject()
    private val controller: Media3PlayerController by inject()
    private val library: LibraryRepository by inject()
    private val spotify: Spotify by inject()
    private val processScope: CoroutineScope by inject()

    private var access by mutableStateOf(LibraryAccess.NOT_ASKED)
    private var reading by mutableStateOf(false)
    private val choices by lazy { getSharedPreferences("app", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) finishSpotifySignIn(intent)
        setContent {
            val navigator = rememberNavigator { if (spotify.state.value.signedIn) Tab.HOME else Tab.DEVICE }
            BackHandler(enabled = navigator.handlesBack, onBack = navigator::back)
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) openLibrary() else access = LibraryAccess.DENIED
            }
            var showWelcome by rememberSaveable { mutableStateOf(!choices.getBoolean(WELCOMED, false)) }
            // Sem esta permissão o app do Spotify não acha o aparelho. Recusada, a tentativa segue e a tela explica o que fazer.
            val localNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { spotify.startPairing() }
            var appearance by remember { mutableStateOf(Appearance.decode(choices.getString(APPEARANCE, null))) }
            PlayerApp(
                services = services,
                navigator = navigator,
                appearance = AppearanceHost(
                    appearance,
                    change = {
                        appearance = it
                        choices.edit().putString(APPEARANCE, it.encode()).apply()
                    },
                    reduceMotion = remember { Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f },
                    setDarkBarIcons = ::setDarkBarIcons,
                ),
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
                showWelcome = showWelcome,
                onWelcomeDone = {
                    choices.edit().putBoolean(WELCOMED, true).apply()
                    showWelcome = false
                },
                pairSpotify = {
                    if (Build.VERSION.SDK_INT >= 37) localNetwork.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) else spotify.startPairing()
                },
                diagnostics = { Diagnostics(controller.engine, services.equalizer, spotify, it) },
            )
        }
    }

    /** O tema pode ser claro com o Android no escuro, então o padrão do sistema não serve. */
    private fun setDarkBarIcons(dark: Boolean) = WindowCompat.getInsetsController(window, window.decorView).run {
        isAppearanceLightStatusBars = dark
        isAppearanceLightNavigationBars = dark
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        finishSpotifySignIn(intent)
    }

    private fun finishSpotifySignIn(intent: Intent) {
        // Reaberto pelos recentes, o Android repete o endereço de um login que já terminou.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val answer = intent.data ?: return
        if (answer.toString().startsWith(spotify.redirectUri)) spotify.finishSignIn(answer)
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

    private companion object {
        const val WELCOMED = "boas_vindas"
        const val APPEARANCE = "aparencia"
    }
}

@Composable
private fun Diagnostics(engine: AudioEngine, saved: EqualizerHost, spotify: Spotify, modifier: Modifier) {
    var equalizer by remember { mutableStateOf(saved.settings) }
    var snapshot by remember { mutableStateOf(engine.snapshot()) }
    var sound by remember { mutableStateOf(spotify.soundReport()) }
    LaunchedEffect(engine) {
        while (true) {
            // Os quadros param com a tela apagada: não há ninguém para ler as medições.
            withFrameMillis { }
            snapshot = engine.snapshot()
            sound = spotify.soundReport()
            delay(250)
        }
    }
    DiagnosticsScreen(
        version = BuildConfig.VERSION_NAME,
        equalizer = equalizer,
        changeEqualizer = {
            equalizer = it
            saved.settings = it
        },
        readings = snapshot.toReadings(equalizer.enabled) + sound.toReadings(),
        resetMeter = engine::resetScreenOffMeter,
        modifier = modifier,
    )
}
