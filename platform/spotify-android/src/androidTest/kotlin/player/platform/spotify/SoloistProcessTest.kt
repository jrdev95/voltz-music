package player.platform.spotify

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** A ponte que roda programas de Linux: arquivos, rede, threads e som. */
@RunWith(AndroidJUnit4::class)
class SoloistProcessTest {
    @Test
    fun linuxProgramRunsAndPlaysThroughTheBridge() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val log = CopyOnWriteArrayList<String>()
        val soloist = SoloistProcess(instrumentation.targetContext, OkHttpClient()) { log += it }
        assumeTrue("ponte não preparada", soloist.files.isSupported)
        val abi = android.os.Build.SUPPORTED_ABIS.first { it == "arm64-v8a" || it == "x86_64" }
        val program = File(instrumentation.targetContext.cacheDir, "prova")
        instrumentation.context.assets.open("prova/$abi/prova").use { input -> program.outputStream().use(input::copyTo) }

        val process = soloist.launch(program)
        val output = process.inputStream.bufferedReader().readText()
        assertEquals("$output\n$log", 0, process.waitFor())
        assertTrue(output, "threads: ok" in output)
        assertTrue("som tocado: ${soloist.audio.playedSeconds}", soloist.audio.playedSeconds > 1)
    }
}
