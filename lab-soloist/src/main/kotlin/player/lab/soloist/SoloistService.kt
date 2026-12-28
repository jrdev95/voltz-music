package player.lab.soloist

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder

/** Mantém o Soloist ligado enquanto você usa o app do Spotify para escolher este aparelho. */
class SoloistService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("soloist", "Soloist ligado", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, SoloistActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, "soloist")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Soloist ligado")
            .setContentText("Toque para abrir a prova")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        Soloist.get(this).start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Soloist.get(this).stop()
        super.onDestroy()
    }
}
