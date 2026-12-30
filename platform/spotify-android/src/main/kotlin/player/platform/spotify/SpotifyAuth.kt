package player.platform.spotify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import player.core.domain.SpotifyException
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Login oficial (Authorization Code com PKCE). Não usa Client secret, e a senha nunca passa pelo app. */
internal class SpotifyAuth(private val http: OkHttpClient, private val secrets: SecretStore, private val onSignedOut: (String) -> Unit) {
    private val refreshing = Mutex()
    private var accessToken: String? = null
    private var expiresAt = 0L

    var clientId: String?
        get() = secrets["client_id"]
        set(value) {
            if (value != clientId) signOut()
            secrets["client_id"] = value
        }

    val hasClientId get() = "client_id" in secrets
    val isSignedIn get() = "refresh_token" in secrets

    /** O login atual cobre tudo o que o app usa hoje. */
    val hasFullAccess get() = FULL_ACCESS in secrets

    fun signInUrl(): String? {
        val client = clientId ?: return null
        val verifier = randomText(64)
        val state = randomText(24)
        // Guardados porque o Android pode encerrar o app enquanto a pessoa está no navegador.
        secrets["verifier"] = verifier
        secrets["state"] = state
        return "https://accounts.spotify.com/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", client)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", REDIRECT_URI)
            .addQueryParameter("scope", SCOPES)
            .addQueryParameter("state", state)
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("code_challenge", challenge(verifier))
            .build().toString()
    }

    suspend fun finishSignIn(code: String?, state: String?, error: String?) {
        val expected = secrets["state"]
        val verifier = secrets["verifier"]
        if (expected == null || verifier == null || state != expected) throw SpotifyException("Este login não começou aqui. Tente de novo.")
        secrets["state"] = null
        secrets["verifier"] = null
        if (error == "access_denied") throw SpotifyException("O acesso não foi autorizado.")
        if (code == null) throw SpotifyException("O Spotify não concluiu o login (${error ?: "sem código"}).")
        requestToken(
            "grant_type" to "authorization_code", "code" to code, "redirect_uri" to REDIRECT_URI, "code_verifier" to verifier,
        )
        secrets[FULL_ACCESS] = "sim"
    }

    /** Um token válido, renovado se preciso. [rejected] é um que a API acabou de recusar. */
    suspend fun token(rejected: String? = null): String = refreshing.withLock {
        accessToken?.takeIf { it != rejected && System.currentTimeMillis() < expiresAt }?.let { return it }
        val refresh = secrets["refresh_token"] ?: throw SpotifyException("Entre na sua conta do Spotify.")
        requestToken("grant_type" to "refresh_token", "refresh_token" to refresh)
    }

    fun signOut() {
        accessToken = null
        secrets["refresh_token"] = null
        secrets[FULL_ACCESS] = null
    }

    private suspend fun requestToken(vararg fields: Pair<String, String>): String = withContext(Dispatchers.IO) {
        val form = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }
            .add("client_id", clientId.orEmpty()).build()
        try {
            http.newCall(Request.Builder().url("https://accounts.spotify.com/api/token").post(form).build()).execute().use { response ->
                val answer = try { JSONObject(response.body?.string().orEmpty()) } catch (_: JSONException) { JSONObject() }
                if (!response.isSuccessful) {
                    when (answer.optString("error")) {
                        "invalid_grant" -> {
                            signOut()
                            val message = "O acesso ao Spotify venceu ou foi removido. Entre de novo."
                            onSignedOut(message)
                            throw SpotifyException(message)
                        }
                        "invalid_client" -> throw SpotifyException("O Spotify não reconhece este Client ID. Confira no painel.")
                        else -> throw SpotifyException("O Spotify respondeu ${response.code} ao entrar. Tente de novo.")
                    }
                }
                // O Spotify nem sempre manda um token de renovação novo. Quando manda, o antigo deixa de valer.
                answer.optString("refresh_token").ifEmpty { null }?.let { secrets["refresh_token"] = it }
                expiresAt = System.currentTimeMillis() + (answer.getLong("expires_in") - 60) * 1000
                answer.getString("access_token").also { accessToken = it }
            }
        } catch (e: IOException) {
            throw SpotifyException("Sem conexão com o Spotify.", e)
        }
    }

    companion object {
        const val REDIRECT_URI = "voltzmusic-login://callback"
        private const val SCOPES = "user-read-playback-state user-read-currently-playing user-modify-playback-state playlist-read-private user-library-read user-library-modify user-top-read user-read-recently-played"
        /** Trocar o nome quando [SCOPES] ganhar algo indispensável: quem já entrou é convidado a entrar de novo. */
        private const val FULL_ACCESS = "acesso_com_historico"
        private const val LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"

        internal fun randomText(size: Int) = SecureRandom().let { random -> String(CharArray(size) { LETTERS[random.nextInt(LETTERS.length)] }) }

        internal fun challenge(verifier: String): String = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
    }
}
