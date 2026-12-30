package player.platform.spotify

import android.content.Context
import android.os.Build
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** O que o player precisa de quem toca: o Soloist ou o librespot. Os testes usam um de mentira, porque os de verdade exigem conta. */
internal interface Soloist {
    interface Listener {
        fun onEvent(event: JSONObject)
        fun onStopped(expired: Boolean)
    }

    var listener: Listener?
    val deviceName: String
    val isRunning: Boolean
    fun start()
    fun stop()

    /** Falso se o controle local ainda não abriu. */
    fun send(command: String, vararg fields: Pair<String, Any>): Boolean

    /** Toca um pedido no formato da Web API, sem passar por ela. Falso se este motor depende dela para isso. */
    fun load(request: JSONObject): Boolean = false

    /** Responde ao pedido "ask", com a rádio, a letra e os créditos de uma música. */
    val canAnswer: Boolean get() = false
}

/** O player oficial do Spotify para Linux, rodando sem alteração como um processo do app. Ver docs/arquitetura.md. */
internal class SoloistProcess(context: Context, http: OkHttpClient, private val log: (String) -> Unit) : Soloist {
    val files = SoloistFiles(context)
    val audio = AudioBridge(log)
    private val net = NetBridge()
    private val http = http.newBuilder().readTimeout(0, TimeUnit.SECONDS).build()
    override val deviceName = "VoltzMusic (${Build.MODEL})"
    override var listener: Soloist.Listener? = null

    /** Muda a cada partida e parada, para ignorar o que sobrou de um processo antigo. */
    private var run: Run? = null

    private val bridges by lazy {
        audio.start()
        net.start()
    }

    override val isRunning: Boolean @Synchronized get() = run != null

    @Synchronized
    override fun start() {
        if (run == null) run = Run().also { thread(name = "soloist", block = it::live) }
    }

    @Synchronized
    override fun stop() {
        run?.stop()
    }

    override fun send(command: String, vararg fields: Pair<String, Any>): Boolean {
        val message = JSONObject().put("type", "command").put("command", command)
        fields.forEach { (name, value) -> message.put(name, value) }
        return synchronized(this) { run?.socket }?.send(message.toString()) ?: false
    }

    /** Bloqueia: usar fora da thread principal. */
    fun install(progress: (Int) -> Unit) {
        files.download(progress)
        val process = launch(files.executable, "--version")
        val answer = process.inputStream.bufferedReader().readText()
        val exit = process.waitFor()
        log("versão: ${answer.trim().lineSequence().lastOrNull().orEmpty()} (código $exit)")
        if (exit != 0) throw IOException("O Soloist não abriu neste aparelho (código $exit)")
        files.rememberBuildDate(answer)
    }

    /** A chave vai direto pela entrada do Soloist; não passa por argumentos nem pelo registro. Bloqueia. */
    fun saveKey(key: String) {
        val process = launch(files.executable, "setup-api-key", "--data-dir", files.data.path)
        process.outputStream.use { it.write((key + "\n").toByteArray()) }
        process.inputStream.bufferedReader().readText()
        val exit = process.waitFor()
        if (exit != 0) throw IOException("O Soloist não aceitou a chave (código $exit)")
    }

    fun launch(program: File, vararg arguments: String): Process {
        bridges
        files.prepare()
        val command = listOf(
            files.loader.path, "--library-path", files.bridge.path, "--preload", File(files.bridge, "libcompat.so").path,
            program.path, *arguments,
        )
        return ProcessBuilder(command).directory(files.data).redirectErrorStream(true).apply {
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
    }

    private inner class Run : WebSocketListener() {
        var socket: WebSocket? = null
        private var process: Process? = null
        private var stopping = false

        fun stop() {
            stopping = true
            process?.destroy()
        }

        fun live() {
            var exit = -1
            try {
                val port = File(files.data, "ws.port").apply { delete() }
                val started = launch(
                    files.executable, "--device-name", deviceName, "--data-dir", files.data.path,
                    "--cache-dir", files.cache.path, "--cache-size", "500", "--initial-volume", "100", "--ws", "127.0.0.1:0",
                )
                synchronized(this@SoloistProcess) {
                    process = started
                    if (stopping) started.destroy()
                }
                thread(name = "soloist-controle", isDaemon = true) { connect(started, port) }
                runCatching { started.inputStream.bufferedReader().forEachLine(log) }
                exit = started.waitFor()
                if (!stopping) log("Soloist terminou com código $exit")
            } catch (e: Exception) {
                log("Soloist não ligou: ${e.message}")
            } finally {
                synchronized(this@SoloistProcess) {
                    socket?.cancel()
                    socket = null
                    run = null
                }
                listener?.onStopped(expired = exit == EXPIRED)
            }
        }

        private fun connect(owner: Process, port: File) {
            repeat(100) {
                if (!owner.isAlive) return
                val number = runCatching { port.readText().trim().toInt() }.getOrNull()
                if (number != null) {
                    http.newWebSocket(Request.Builder().url("ws://127.0.0.1:$number/").build(), this)
                    return
                }
                Thread.sleep(100)
            }
            log("o controle local do Soloist não abriu")
            owner.destroy()
        }

        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(this@SoloistProcess) { socket = webSocket }
            send("get_auth_state")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val event = try { JSONObject(text) } catch (_: JSONException) { return }
            if (event.optString("type") == "error") log("Soloist: ${event.optString("message")}")
            listener?.onEvent(event)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = lost()
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = lost()

        /** Sem o controle local o Soloist não obedece mais: melhor desligar do que tocar sem comando. */
        private fun lost() = synchronized(this@SoloistProcess) {
            socket = null
            process?.destroy()
            Unit
        }
    }

    private companion object { const val EXPIRED = 10 }
}
