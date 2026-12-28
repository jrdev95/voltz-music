package player.lab.soloist

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.net.NetworkInterface

/** Procura o Soloist na rede do mesmo jeito que o app do Spotify faz, para saber se ele aparece. */
@Suppress("DEPRECATION")
internal class Visibility(context: Context, private val onFound: () -> Unit, private val log: (String) -> Unit) {
    private val manager = context.getSystemService(NsdManager::class.java)
    private var active: NsdManager.DiscoveryListener? = null

    @Synchronized
    fun start() {
        if (active != null) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(service: NsdServiceInfo) = manager.resolveService(service, resolver())
            override fun onServiceLost(service: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, code: Int) = log("procura na rede falhou: $code")
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
        }
        active = listener
        manager.discoverServices("_spotify-connect._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
    }

    @Synchronized
    fun stop() {
        active?.let { runCatching { manager.stopServiceDiscovery(it) } }
        active = null
    }

    private fun resolver() = object : NsdManager.ResolveListener {
        override fun onResolveFailed(service: NsdServiceInfo, code: Int) = log("aparelho na rede sem resposta: $code")
        override fun onServiceResolved(service: NsdServiceInfo) {
            val own = NetworkInterface.getNetworkInterfaces().asSequence()
                .flatMap { it.inetAddresses.asSequence() }.map { it.hostAddress?.substringBefore('%') }.toSet()
            if (service.host?.hostAddress?.substringBefore('%') in own) onFound()
        }
    }
}
