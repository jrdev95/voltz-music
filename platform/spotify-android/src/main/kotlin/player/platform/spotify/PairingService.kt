package player.platform.spotify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** O aplicativo entrega o Spotify, que pertence ao processo. */
interface SpotifyHost {
    val spotify: Spotify
}

/** Mantém o aparelho visível na rede enquanto a pessoa vai ao app do Spotify escolher este aparelho, ou o app acordado enquanto ela entra pelo navegador. */
class PairingService : Service() {
    private val scope = CoroutineScope(Job() + Dispatchers.Main.immediate)
    private var multicast: WifiManager.MulticastLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channel = NotificationChannel("spotify", "Conectar ao Spotify", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val open = packageManager.getLaunchIntentForPackage(packageName)
            ?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        val spotify = (application as SpotifyHost).spotify
        val browser = spotify.state.value.authorizing
        val notification = Notification.Builder(this, channel.id)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(if (browser) "Esperando o login do Spotify" else "Esperando o app do Spotify")
            .setContentText(if (browser) "Termine no navegador" else "Em Dispositivos, escolha ${spotify.state.value.deviceName}")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        startForeground(2, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        if (multicast == null) {
            // Sem isto o Wi-Fi descarta os pacotes com que o app do Spotify procura aparelhos.
            multicast = getSystemService(WifiManager::class.java).createMulticastLock("voltzmusic:spotify").apply { acquire() }
            scope.launch {
                withTimeoutOrNull(LIMIT_MS) { spotify.state.first { !it.pairing && !it.authorizing } }
                spotify.stopPairing()
                // Encerrar de fora, antes do startForeground acima, derrubaria o app.
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        multicast?.release()
        scope.cancel()
        super.onDestroy()
    }

    private companion object { const val LIMIT_MS = 5 * 60_000L }
}
