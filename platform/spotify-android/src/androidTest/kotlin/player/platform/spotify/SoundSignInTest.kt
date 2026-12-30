package player.platform.spotify

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import player.core.domain.SpotifyException
import java.net.Socket

/** O navegador é de mentira; a porta e a conversa com ela são as de verdade. */
@RunWith(AndroidJUnit4::class)
class SoundSignInTest {
    private var sent: Map<String, String> = emptyMap()
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val form = chain.request().body as FormBody
        sent = (0 until form.size).associate { form.name(it) to form.value(it) }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("x")
            .body("""{"access_token":"novo"}""".toResponseBody()).build()
    }.build()
    private val signIn = SoundSignIn(http)

    @After
    fun close() = signIn.close()

    /** Na thread principal, como no app. */
    private fun open(): okhttp3.HttpUrl {
        var page: Result<String>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { page = runCatching { signIn.open() } }
        return page!!.getOrThrow().toHttpUrl()
    }

    private fun visit(path: String) = Socket("127.0.0.1", 5588).use {
        it.getOutputStream().write("GET $path HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
        it.getInputStream().bufferedReader().readText()
    }

    @Test
    fun onlyTheAnswerToThisSignInCounts() = runBlocking {
        val page = open()
        val state = page.queryParameter("state")!!
        assertEquals("http://127.0.0.1:5588/login", page.queryParameter("redirect_uri"))
        val token = async(Dispatchers.IO) { signIn.await() }
        Socket("127.0.0.1", 5588).close()
        assertTrue(visit("/favicon.ico").startsWith("HTTP/1.1 404"))
        assertTrue(visit("/login?code=falso&state=outro").startsWith("HTTP/1.1 404"))
        val answer = visit("/login?code=certo&state=$state")
        assertTrue(answer, answer.startsWith("HTTP/1.1 200") && "voltzmusic-login://callback?som=1" in answer)
        assertTrue("o código não pode ir na página", "certo" !in answer)
        assertEquals("novo", token.await())
        assertEquals("certo", sent["code"])
        assertEquals(page.queryParameter("code_challenge"), SpotifyAuth.challenge(sent.getValue("code_verifier")))
    }

    @Test
    fun refusalAndCancelEndTheWait() = runBlocking {
        val state = open().queryParameter("state")
        val refused = async(Dispatchers.IO) { runCatching { signIn.await() } }
        visit("/login?error=access_denied&state=$state")
        assertTrue(refused.await().exceptionOrNull() is SpotifyException)
        // A porta fica livre para a próxima tentativa.
        open()
        val cancelled = async(Dispatchers.IO) { runCatching { signIn.await() } }
        signIn.close()
        assertTrue(cancelled.await().exceptionOrNull() is CancellationException)
    }
}
