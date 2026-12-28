package player.lab.soloist

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

data class SoloistState(
    val installed: Boolean = false,
    val keySaved: Boolean = false,
    val busy: String? = null,
    val running: Boolean = false,
    val connected: Boolean = false,
    val visible: Boolean = false,
    val loggedIn: Boolean = false,
    val status: String? = null,
    val track: String? = null,
    val quality: String? = null,
    val log: List<String> = emptyList(),
)

/** Liga, desliga e comanda o Soloist, que roda como um processo separado dentro do app. */
class Soloist private constructor(private val context: Context) {
    private val files = SoloistFiles(context)
    private val audio = AudioBridge(::log)
    private val net = NetBridge()
    private val http = OkHttpClient.Builder().readTimeout(0, TimeUnit.SECONDS).build()

    private val visibility = Visibility(context, { mutable.update { it.copy(visible = true) } }, ::log)

    private var process: Process? = null
    private var webSocket: WebSocket? = null
    private var multicast: WifiManager.MulticastLock? = null
    private var wake: PowerManager.WakeLock? = null

    private val mutable = MutableStateFlow(SoloistState(installed = files.isInstalled, keySaved = File(files.data, KEY_MARK).exists()))
    val state: StateFlow<SoloistState> = mutable

    val audioDescription get() = audio.description
    val playedSeconds get() = audio.playedSeconds
    val underruns get() = audio.underruns
    val pacePercent get() = audio.pacePercent

    init {
        audio.start()
        net.start()
    }

    fun testBridge() = work("Testando a ponte") {
        val before = playedSeconds
        val exit = run(command(File(files.bridge, "prova"))).also { pump(it) }.waitFor()
        log("ponte: código $exit, ${"%.2f".format(playedSeconds.let { if (it >= before) it else 0.0 })} s tocados")
    }

    fun install() = work("Baixando do Spotify") {
        files.download { percent -> mutable.update { it.copy(busy = "Baixando do Spotify: $percent%") } }
        mutable.update { it.copy(installed = true) }
        val version = run(command(files.executable, "--version"))
        pump(version)
        log("versão: código ${version.waitFor()}")
    }

    /** A chave vai direto para o Soloist pela entrada dele; não passa por argumentos nem pelo registro. */
    fun saveKey(key: String) = work("Salvando a chave") {
        val process = run(command(files.executable, "setup-api-key", "--data-dir", files.data.path))
        process.outputStream.use { it.write((key.trim() + "\n").toByteArray()) }
        pump(process)
        val exit = process.waitFor()
        log("chave: código $exit")
        if (exit == 0) {
            File(files.data, KEY_MARK).createNewFile()
            mutable.update { it.copy(keySaved = true) }
        }
    }

    @Synchronized
    fun start() {
        if (process != null) return
        holdLocks()
        mutable.update { it.copy(running = true) }
        thread(name = "soloist") {
            try {
                files.prepare()
                File(files.data, "ws.port").delete()
                val started = run(
                    command(
                        files.executable, "--device-name", "Player (${Build.MODEL})", "--data-dir", files.data.path,
                        "--cache-dir", files.cache.path, "--cache-size", "500", "--initial-volume", "100", "--ws", "127.0.0.1:0",
                    ),
                )
                synchronized(this) { process = started }
                pump(started)
                thread(isDaemon = true) { connectWhenReady(started) }
                val exit = started.waitFor()
                log(if (exit == 10) "Esta versão do Soloist venceu. Baixe de novo." else "Soloist terminou com código $exit")
            } catch (e: Exception) {
                log("erro: ${e.message}")
            } finally {
                synchronized(this) { process = null }
                visibility.stop()
                webSocket?.cancel()
                webSocket = null
                releaseLocks()
                mutable.update { it.copy(running = false, connected = false, visible = false, loggedIn = false, status = null, track = null, quality = null) }
            }
        }
    }

    @Synchronized
    fun stop() { process?.destroy() }

    fun send(name: String) {
        webSocket?.send(JSONObject().put("type", "command").put("command", name).toString())
    }

    private fun connectWhenReady(owner: Process) {
        val port = File(files.data, "ws.port")
        repeat(100) {
            if (!owner.isAlive) return
            val number = runCatching { port.readText().trim().toInt() }.getOrNull()
            if (number != null) {
                webSocket = http.newWebSocket(Request.Builder().url("ws://127.0.0.1:$number/").build(), Events())
                return
            }
            Thread.sleep(100)
        }
        log("o controle local não abriu")
    }

    private inner class Events : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            mutable.update { it.copy(connected = true) }
            visibility.start()
            send("get_auth_state")
            send("get_state")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            mutable.update { it.copy(connected = false) }
            if (state.value.running) log("controle local: ${t.message}")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val event = JSONObject(text)
            when (event.optString("type")) {
                "auth_state" -> mutable.update { it.copy(loggedIn = event.optBoolean("logged_in")) }
                "playback_state" -> mutable.update {
                    val quality = event.optJSONObject("audio_quality")
                    val bits = quality?.optInt("source_bit_depth") ?: 0
                    it.copy(
                        status = event.optString("status"),
                        track = describe(event.optJSONObject("item")) ?: it.track,
                        quality = quality?.optString("tier")?.plus(if (bits > 0) " $bits bits" else ""),
                    )
                }
                "playback_changed" -> mutable.update { it.copy(status = event.optString("status")) }
                "track_changed" -> mutable.update { it.copy(track = describe(event.optJSONObject("item"))) }
                "error" -> log("Soloist: ${event.optString("message")}")
            }
        }
    }

    private fun describe(item: JSONObject?): String? {
        val decorations = item?.optJSONObject("decorations") ?: return null
        val name = decorations.optJSONObject("identity")?.optString("name").orEmpty()
        val artist = decorations.optJSONArray("creators")?.optJSONObject(0)?.optJSONObject("entity")
            ?.optJSONObject("decorations")?.optJSONObject("identity")?.optString("name")
        return listOfNotNull(name.ifEmpty { null }, artist).joinToString(", ").ifEmpty { null }
    }

    private fun command(program: File, vararg arguments: String) = listOf(
        files.loader.path, "--library-path", files.bridge.path, "--preload", File(files.bridge, "libcompat.so").path,
        program.path, *arguments,
    )

    private fun run(command: List<String>): Process = ProcessBuilder(command).directory(files.data).redirectErrorStream(true).apply {
        environment().apply {
            clear()
            put("HOME", files.data.path)
            put("TMPDIR", files.cache.path)
            put("LANG", "C.UTF-8")
            put("SSL_CERT_FILE", files.certificates.path)
            put("PLAYER_AUDIO_SOCKET", audio.socketName)
            put("PLAYER_NET_SOCKET", net.socketName)
        }
    }.start()

    private fun pump(process: Process) = thread(isDaemon = true) {
        runCatching { process.inputStream.bufferedReader().forEachLine(::log) }
    }

    private fun work(label: String, action: () -> Unit) {
        if (state.value.busy != null) return
        mutable.update { it.copy(busy = label) }
        thread {
            try {
                files.prepare()
                action()
            } catch (e: Exception) {
                log("erro: ${e.message}")
            } finally {
                mutable.update { it.copy(busy = null) }
            }
        }
    }

    private fun log(line: String) = mutable.update { it.copy(log = (it.log + line.replace(ACCOUNT, "logged in").take(400)).takeLast(300)) }

    /** Sem isto o Wi-Fi descarta os pacotes com que o app do Spotify procura aparelhos. */
    private fun holdLocks() {
        multicast = context.getSystemService(WifiManager::class.java).createMulticastLock("soloist").apply { acquire() }
        wake = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "player:soloist").apply { acquire(4 * 60 * 60 * 1000L) }
    }

    private fun releaseLocks() {
        multicast?.takeIf { it.isHeld }?.release()
        wake?.takeIf { it.isHeld }?.release()
    }

    companion object {
        private const val KEY_MARK = "chave-salva"

        /** O registro foi feito para ser enviado a outra pessoa: o nome da conta não entra nele. */
        private val ACCOUNT = Regex("logged in as .*")
        @Volatile private var instance: Soloist? = null
        fun get(context: Context): Soloist = instance ?: synchronized(this) {
            instance ?: Soloist(context.applicationContext).also { instance = it }
        }
    }
}
