package player.platform.spotify

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import player.core.domain.SpotifyException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * O login que libera o som para o librespot. Um Client ID do painel serve para a API, mas os servidores de música o
 * recusam. Por isso este usa o identificador do Spotify de computador, como o próprio librespot faz. Ele só aceita
 * voltar para um endereço do próprio aparelho, onde esta classe espera a resposta do navegador.
 */
internal class SoundSignIn(private val http: OkHttpClient, private val port: Int = PORT) {
    private var door: ServerSocket? = null
    private var state = ""
    private var verifier = ""

    /** Começa a esperar e devolve a página de login. Falha com [IOException] se outro app ocupa a porta. */
    @Synchronized
    fun open(): String {
        close()
        // Só este aparelho alcança o endereço: nada fica aberto para a rede.
        door = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port))
            soTimeout = WAIT_MS
        }
        state = SpotifyAuth.randomText(24)
        verifier = SpotifyAuth.randomText(64)
        return "https://accounts.spotify.com/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", CLIENT_ID)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", REDIRECT_URI)
            .addQueryParameter("scope", "streaming")
            .addQueryParameter("state", state)
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("code_challenge", SpotifyAuth.challenge(verifier))
            .build().toString()
    }

    /** Espera a pessoa terminar no navegador e devolve um token de uso único. */
    suspend fun await(): String = withContext(Dispatchers.IO) {
        val waiting = synchronized(this@SoundSignIn) { door } ?: throw CancellationException()
        val code = try {
            readCode(waiting)
        } finally {
            waiting.close()
        }
        exchange(code)
    }

    @Synchronized
    fun close() {
        door?.close()
        door = null
    }

    private fun readCode(waiting: ServerSocket): String {
        while (true) {
            val visitor = try {
                waiting.accept()
            } catch (_: SocketTimeoutException) {
                throw SpotifyException("O login no navegador demorou demais. Tente de novo.")
            } catch (_: IOException) {
                throw CancellationException("login cancelado")
            }
            // O navegador também abre conexões vazias e pede o ícone da página: essas não contam.
            val answer = try { visitor.use(::receive) } catch (_: IOException) { null } ?: continue
            answer.first?.let { return it }
            throw SpotifyException(if (answer.second == "access_denied") "O acesso ao som não foi autorizado." else "O Spotify não concluiu o login (${answer.second ?: "sem código"}).")
        }
    }

    /** O código ou o erro. Nulo se o pedido não é a volta deste login. */
    private fun receive(visitor: Socket): Pair<String?, String?>? {
        visitor.soTimeout = READ_MS
        val path = visitor.getInputStream().bufferedReader().readLine()?.split(' ')?.getOrNull(1) ?: return null
        val url = "http://127.0.0.1$path".toHttpUrl()
        val ours = url.encodedPath == "/login" && url.queryParameter("state") == state
        val body = (if (ours) PAGE else "").toByteArray()
        visitor.getOutputStream().run {
            write("HTTP/1.1 ${if (ours) "200 OK" else "404 Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
            write(body)
            flush()
        }
        return if (ours) url.queryParameter("code") to url.queryParameter("error") else null
    }

    private fun exchange(code: String): String {
        val form = FormBody.Builder().add("grant_type", "authorization_code").add("code", code).add("redirect_uri", REDIRECT_URI)
            .add("client_id", CLIENT_ID).add("code_verifier", verifier).build()
        try {
            http.newCall(Request.Builder().url("https://accounts.spotify.com/api/token").post(form).build()).execute().use { response ->
                if (!response.isSuccessful) throw SpotifyException("O Spotify respondeu ${response.code} ao autorizar o som. Tente de novo.")
                return JSONObject(response.body?.string().orEmpty()).getString("access_token")
            }
        } catch (e: IOException) {
            throw SpotifyException("Sem conexão com o Spotify.", e)
        } catch (e: JSONException) {
            throw SpotifyException("O Spotify respondeu de um jeito inesperado. Tente de novo.", e)
        }
    }

    companion object {
        private const val CLIENT_ID = "65b708073fc0480ea92a077233ca87bd"

        /** O endereço cadastrado para este identificador: não dá para escolher outro. */
        private const val PORT = 5588
        private const val REDIRECT_URI = "http://127.0.0.1:$PORT/login"
        private const val WAIT_MS = 5 * 60_000
        private const val READ_MS = 3_000

        /** Traz o app de volta para a frente. O código do login não vai neste endereço. */
        const val DONE = "som"
        private const val BACK = "${SpotifyAuth.REDIRECT_URI}?$DONE=1"
        private const val PAGE = "<!doctype html><html lang=pt-BR><meta name=viewport content='width=device-width'><meta http-equiv=refresh content='0;url=$BACK'>" +
            "<title>VoltzMusic</title><body style='font:18px sans-serif;background:#0a1c20;color:#fff;text-align:center;padding:30vh 24px'>" +
            "<p>Som autorizado.<p><a style='color:#fff' href='$BACK'>Voltar ao VoltzMusic</a>"
    }
}
