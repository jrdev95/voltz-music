package player.platform.spotify

import android.content.Context
import android.os.Build
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * O librespot, um player livre que imita o protocolo do Spotify sem autorização dele. Fala como o Soloist, por
 * linhas de JSON na entrada e na saída do processo. O código dele está em nativo/librespot.
 */
internal class LibrespotProcess(
    private val context: Context,
    private val secrets: SecretStore,
    private val audio: AudioBridge,
    private val log: (String) -> Unit,
) : Soloist {
    private val program = File(context.applicationInfo.nativeLibraryDir, "liblibrespot.so")
    override val deviceName = "VoltzMusic (${Build.MODEL})"
    override var listener: Soloist.Listener? = null
    override val canAnswer get() = true

    private var run: Run? = null

    /** O último processo, que pode ainda estar se despedindo do Spotify. */
    @Volatile
    private var last: Process? = null

    val isSupported get() = program.exists()
    private val saved = context.getSharedPreferences("spotify", Context.MODE_PRIVATE)

    /** Já entrou uma vez e guarda a própria credencial. */
    val isPaired get() = CREDENTIALS in secrets

    /** O último login do navegador não serviu. Vale até um novo. */
    val wasRefused get() = saved.getBoolean(REFUSED, false)

    override val isRunning: Boolean @Synchronized get() = run != null

    @Synchronized
    override fun start() {
        if (run == null) run = Run().also { thread(name = "librespot", block = it::live) }
    }

    /** Vale na hora: o processo termina sozinho logo depois, e o próximo espera por ele. */
    @Synchronized
    override fun stop() {
        val current = run ?: return
        run = null
        current.stop()
        listener?.onStopped(expired = false)
    }

    override fun send(command: String, vararg fields: Pair<String, Any>): Boolean {
        val message = JSONObject().put("command", command)
        fields.forEach { (name, value) -> message.put(name, value) }
        return synchronized(this) { run }?.write(message) ?: false
    }

    override fun load(request: JSONObject): Boolean = send("load", *request.keys().asSequence().map { it to request.get(it) }.toList().toTypedArray())

    /** Um login do navegador ainda não usado. Só na memória: a entrada devolve uma credencial própria, que dura. */
    private var token: String? = null

    /** Entra com um login novo do navegador, no lugar do anterior. */
    fun enter(token: String) {
        forget()
        synchronized(this) { this.token = token }
        start()
    }

    /** Esquece a conta. */
    fun forget() {
        stop()
        secrets[CREDENTIALS] = null
        saved.edit().remove(REFUSED).apply()
    }

    /** O Spotify reconhece o aparelho por este número, que não identifica a pessoa. */
    private fun deviceId(): String = saved.getString(DEVICE, null)
        ?: UUID.randomUUID().toString().replace("-", "").also { saved.edit().putString(DEVICE, it).apply() }

    private inner class Run {
        private var process: Process? = null
        private var usedSignIn = false
        @Volatile
        private var stopping = false

        /** Fechar a entrada pede para sair. Quem não sai em alguns segundos é encerrado. */
        fun stop() {
            stopping = true
            process?.let(::end)
        }

        private fun end(process: Process) = thread(name = "librespot-fim", isDaemon = true) {
            runCatching { process.outputStream.close() }
            if (!process.waitFor(LEAVE_SECONDS, TimeUnit.SECONDS)) process.destroyForcibly()
        }

        /** Entregue à entrada do processo, que guarda os pedidos feitos antes de ele se conectar. */
        fun write(message: JSONObject): Boolean {
            val output = synchronized(this@LibrespotProcess) { process }?.outputStream ?: return false
            return try {
                synchronized(output) {
                    output.write("$message\n".toByteArray())
                    output.flush()
                }
                true
            } catch (_: IOException) {
                false
            }
        }

        fun live() {
            try {
                audio.start()
                // Os dois juntos seriam o mesmo aparelho para o Spotify, e a saída de um derrubaria o outro.
                last?.waitFor()
                val credentials = secrets[CREDENTIALS]
                val token = synchronized(this@LibrespotProcess) { token.also { token = null } }.takeIf { credentials == null }
                usedSignIn = token != null
                val setup = JSONObject()
                    .put("name", deviceName)
                    .put("device_id", deviceId())
                    .put("audio_socket", audio.socketName)
                    .put("temp", context.cacheDir.path)
                    .put("credentials", credentials?.let(::JSONObject))
                    .put("access_token", token)
                val started = ProcessBuilder(program.path).directory(context.cacheDir).start()
                // Antes de qualquer pedido: a primeira linha é a configuração.
                started.outputStream.run {
                    write("$setup\n".toByteArray())
                    flush()
                }
                synchronized(this@LibrespotProcess) {
                    process = started
                    last = started
                    if (stopping) end(started)
                }
                thread(name = "librespot-registro", isDaemon = true) { runCatching { started.errorStream.bufferedReader().forEachLine(log) } }
                runCatching { started.inputStream.bufferedReader().forEachLine(::received) }
                val exit = started.waitFor()
                if (!stopping) log("librespot terminou com código $exit")
            } catch (e: Exception) {
                log("librespot não ligou: ${e.message}")
            } finally {
                val alone = synchronized(this@LibrespotProcess) { (run === this).also { if (it) run = null } }
                if (alone) listener?.onStopped(expired = false)
            }
        }

        private fun received(line: String) {
            val event = try { JSONObject(line) } catch (_: JSONException) { return }
            when (event.optString("type")) {
                // Ficam só aqui, cifradas: nem o player nem o registro as veem.
                "credentials" -> if (!stopping) secrets[CREDENTIALS] = event.optJSONObject("value")?.toString()
                "credentials_refused" -> {
                    if (stopping) return
                    secrets[CREDENTIALS] = null
                    // Uma credencial antiga que venceu não é defeito do login.
                    if (usedSignIn) saved.edit().putBoolean(REFUSED, true).apply()
                    val reason = if (event.optBoolean("premium")) "premium" else "login"
                    listener?.onEvent(JSONObject().put("type", "playback_failed").put("reason", reason))
                }
                else -> if (!stopping) listener?.onEvent(event)
            }
        }
    }

    private companion object {
        const val CREDENTIALS = "librespot"
        const val DEVICE = "librespot_aparelho"
        // Nome novo na 0.6.2: a recusa guardada antes era de outro login.
        const val REFUSED = "librespot_login_recusado"
        const val LEAVE_SECONDS = 4L
    }
}
