package player.platform.spotify

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import player.core.domain.SpotifyAccount
import player.core.domain.SpotifyCatalog
import player.core.domain.SpotifyException
import player.core.domain.SpotifyPlayer
import player.core.domain.SpotifyState
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class SoundReport(val format: String?, val quality: String?, val playedSeconds: Double, val faults: Int, val pacePercent: Int?, val log: List<String>)

/**
 * Tudo do Spotify: conta, consultas e o player. Nada acontece na rede antes de a pessoa entrar.
 * Usar na thread principal, da qual [scope] é.
 */
class Spotify(private val context: Context, private val scope: CoroutineScope, keepAlive: () -> Unit) : SpotifyAccount {
    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private val pictures by lazy { http.newBuilder().cache(Cache(File(context.cacheDir, "capas"), 50L * 1024 * 1024)).build() }
    private val saved = context.getSharedPreferences("spotify", Context.MODE_PRIVATE)

    @Volatile private var log = emptyList<String>()
    private val soloist = SoloistProcess(context, http.newBuilder().callTimeout(0, TimeUnit.SECONDS).build(), ::log)
    private val auth = SpotifyAuth(http, SecretStore(context)) { reason -> mutable.update { it.copy(signedIn = false, error = reason) } }
    private val api = SpotifyApi(http, auth)

    private val mutable: MutableStateFlow<SpotifyState> = MutableStateFlow(
        SpotifyState(
            supported = soloist.files.isSupported,
            installed = soloist.files.isInstalled,
            daysLeft = soloist.files.daysLeft,
            keySaved = saved.getBoolean(KEY_SAVED, false),
            paired = saved.getBoolean(PAIRED, false),
            deviceName = soloist.deviceName,
        ),
    )
    override val state: StateFlow<SpotifyState> = mutable.asStateFlow()
    override val redirectUri = SpotifyAuth.REDIRECT_URI

    private val controller = SoloistPlayerController(context, soloist, api, scope, keepAlive, ::loginChanged) {
        mutable.update { it.copy(daysLeft = 0) }
    }
    val player: SpotifyPlayer get() = controller
    val sessionPlayer: Player get() = controller.sessionPlayer
    val catalog: SpotifyCatalog get() = api

    init {
        mutable.update { it.copy(hasClientId = auth.hasClientId, signedIn = auth.isSignedIn, needsNewSignIn = !auth.hasFullAccess) }
    }

    override fun saveClientId(clientId: String) {
        val id = clientId.trim()
        if (!CLIENT_ID.matches(id)) return fail("O Client ID tem 32 letras e números. Copie do painel do Spotify.")
        auth.clientId = id
        mutable.update { it.copy(hasClientId = true, signedIn = auth.isSignedIn, error = null) }
    }

    override fun signInUrl(): String? = auth.signInUrl()

    /** Chamado quando o navegador devolve a pessoa ao app. */
    fun finishSignIn(answer: Uri) = work("Entrando no Spotify") {
        auth.finishSignIn(answer.getQueryParameter("code"), answer.getQueryParameter("state"), answer.getQueryParameter("error"))
        mutable.update { it.copy(signedIn = true, needsNewSignIn = false) }
    }

    override fun signOut() {
        controller.release()
        auth.signOut()
        mutable.update { it.copy(signedIn = false) }
    }

    override fun install() = work("Baixando do Spotify") {
        controller.release()
        withContext(Dispatchers.IO) {
            soloist.install { percent -> mutable.update { it.copy(busy = "Baixando do Spotify: $percent%") } }
        }
        mutable.update { it.copy(installed = true, daysLeft = soloist.files.daysLeft) }
    }

    override fun saveKey(key: String) {
        val clean = key.trim()
        if (clean.isEmpty() || clean.any { it !in '!'..'~' }) return fail("A chave não pode ter espaços nem acentos.")
        work("Salvando a chave") {
            controller.release()
            withContext(Dispatchers.IO) { soloist.saveKey(clean) }
            saved.edit().putBoolean(KEY_SAVED, true).apply()
            mutable.update { it.copy(keySaved = true) }
        }
    }

    override fun startPairing() {
        if (controller.isLoggedIn) return mutable.update { it.copy(paired = true, error = null) }
        mutable.update { it.copy(pairing = true, error = null) }
        context.startForegroundService(Intent(context, PairingService::class.java))
        soloist.start()
    }

    override fun stopPairing() {
        if (!state.value.pairing) return
        mutable.update { it.copy(pairing = false) }
        if (!state.value.paired) soloist.stop()
    }

    override fun dismissError() = mutable.update { it.copy(error = null) }

    /** Desliga o Soloist. Chamado quando o app fecha sem música. */
    fun release() = controller.release()

    fun soundReport() = SoundReport(
        soloist.audio.description, controller.quality, soloist.audio.playedSeconds, soloist.audio.underruns, soloist.audio.pacePercent, log,
    )

    /** Capa oficial, guardada em disco pelo tempo que o Spotify permite. Nula se não der para baixar. */
    suspend fun picture(url: String): Bitmap? = withContext(Dispatchers.IO) {
        try {
            pictures.newCall(Request.Builder().url(url).build()).execute().use { response ->
                ensureActive()
                response.takeIf { it.isSuccessful }?.body?.byteStream()?.use(BitmapFactory::decodeStream)
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null // Endereço em formato inesperado.
        }
    }

    private fun loginChanged(loggedIn: Boolean) {
        // Ao ligar, ele diz "fora da conta" por um instante antes de restaurar a sessão. Só a entrada é definitiva.
        if (!loggedIn) return
        saved.edit().putBoolean(PAIRED, true).apply()
        mutable.update { it.copy(paired = true) }
        stopPairing()
    }

    private fun fail(message: String?) = mutable.update { it.copy(error = message) }

    private fun work(label: String, action: suspend () -> Unit) {
        if (state.value.busy != null) return
        mutable.update { it.copy(busy = label, error = null) }
        scope.launch {
            try {
                action()
            } catch (e: SpotifyException) {
                fail(e.message)
            } catch (e: IOException) {
                log("$label: ${e.message}")
                fail(e.message ?: "Não deu certo. Confira a internet.")
            } finally {
                mutable.update { it.copy(busy = null) }
            }
        }
    }

    /** O registro pode ser enviado a outra pessoa: o nome da conta não entra nele. */
    @Synchronized
    private fun log(line: String) {
        log = (log + line.replace(ACCOUNT, "logged in").take(300)).takeLast(80)
    }

    private companion object {
        const val KEY_SAVED = "chave_salva"
        const val PAIRED = "pareado"
        val CLIENT_ID = Regex("[0-9a-zA-Z]{32}")
        val ACCOUNT = Regex("logged in as .*")
    }
}
