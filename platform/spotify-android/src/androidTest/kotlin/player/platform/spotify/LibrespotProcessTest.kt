package player.platform.spotify

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** O motor de verdade, até onde dá para ir sem uma conta: som, rede, partida e parada. */
@RunWith(AndroidJUnit4::class)
class LibrespotProcessTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val log = CopyOnWriteArrayList<String>()

    @Test
    fun soundGoesThroughTheBridgeInRealTime() {
        val program = File(context.applicationInfo.nativeLibraryDir, "libprovasom.so")
        assumeTrue("prova não compilada", program.exists())
        val audio = AudioBridge { log += it }.apply { start() }
        val process = ProcessBuilder(program.path, audio.socketName).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals("$output\n$log", 0, process.waitFor())
        fun time(name: String) = Regex("$name ms: (\\d+)").find(output)!!.groupValues[1].toLong()
        assertTrue("dois segundos de som: $output", time("tocar") in 1_800..3_200)
        assertTrue("pausa na hora: $output", time("pausar") < 200)
    }

    @Test
    fun appearsOnTheNetworkAndLeavesWhenAsked() {
        val librespot = LibrespotProcess(context, SecretStore(context), AudioBridge { log += it }) { log += it }
        assumeTrue("librespot não compilado", librespot.isSupported)
        val events = LinkedBlockingQueue<String>()
        librespot.listener = object : Soloist.Listener {
            override fun onEvent(event: JSONObject) { events += event.toString() }
            override fun onStopped(expired: Boolean) { events += "parou" }
        }
        val multicast = context.getSystemService(WifiManager::class.java).createMulticastLock("teste").apply { acquire() }
        try {
            librespot.start()
            val first = events.poll(10, TimeUnit.SECONDS)
            assertEquals("$log", false, JSONObject(first!!).getBoolean("logged_in"))
            val info = find(librespot.deviceName)
            assertEquals("$log", librespot.deviceName, info.getString("remoteName"))
            // Parar e religar em seguida não pode travar nem deixar dois ao mesmo tempo.
            librespot.stop()
            assertEquals("parou", events.poll(1, TimeUnit.SECONDS))
            assertFalse(librespot.isRunning)
            librespot.start()
            assertTrue("$log", "auth_state" in events.poll(10, TimeUnit.SECONDS).orEmpty())
        } finally {
            librespot.stop()
            multicast.release()
        }
        assertEquals("parou", events.poll(1, TimeUnit.SECONDS))
        assertTrue("sobrou evento: $events", events.poll(5, TimeUnit.SECONDS) == null)
    }

    /** Procura como o app do Spotify faz e pergunta quem é. */
    @Suppress("DEPRECATION")
    private fun find(name: String): JSONObject {
        val nsd = context.getSystemService(NsdManager::class.java)
        val found = LinkedBlockingQueue<NsdServiceInfo>()
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(service: NsdServiceInfo) {
                nsd.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onServiceResolved(info: NsdServiceInfo) { found += info }
                    override fun onResolveFailed(info: NsdServiceInfo, code: Int) { log += "não resolveu: $code" }
                })
            }
            override fun onServiceLost(service: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, code: Int) { log += "não procurou: $code" }
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
        }
        nsd.discoverServices("_spotify-connect._tcp", NsdManager.PROTOCOL_DNS_SD, discovery)
        try {
            while (true) {
                val service = found.poll(20, TimeUnit.SECONDS) ?: throw AssertionError("não apareceu na rede: $log")
                log += "achou ${service.serviceName} em ${service.host}:${service.port}"
                // Outros aparelhos da rede não têm nada com o teste.
                if (NetworkInterface.getByInetAddress(service.host) == null) continue
                val answer = Socket(service.host, service.port).use { socket ->
                    socket.getOutputStream().write("GET /?action=getInfo HTTP/1.1\r\nHost: teste\r\nConnection: close\r\n\r\n".toByteArray())
                    socket.getInputStream().bufferedReader().readText()
                }
                val info = JSONObject(answer.substring(answer.indexOf('{'), answer.lastIndexOf('}') + 1))
                if (info.optString("remoteName") == name) return info
            }
        } finally {
            nsd.stopServiceDiscovery(discovery)
        }
    }
}
