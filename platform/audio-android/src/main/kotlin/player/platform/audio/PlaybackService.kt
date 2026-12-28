package player.platform.audio

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaButtonReceiver
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import player.core.domain.FavoritesRepository

/** O aplicativo entrega ao serviço o player, que pertence ao processo. */
interface PlaybackHost {
    val playerController: Media3PlayerController
    val favorites: FavoritesRepository
}

/** Mantém a música tocando com a tela apagada e publica os controles do sistema. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val host get() = application as PlaybackHost
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val session = MediaSession.Builder(this, ExternalControls(host.playerController))
            .setCallback(Callback())
            .setBitmapLoader(CacheBitmapLoader(ArtworkBitmapLoader(this)))
            .apply { openAppIntent()?.let(::setSessionActivity) }
            .build()
        this.session = session
        scope.launch {
            combine(host.playerController.state, host.favorites.observe()) { state, favorites ->
                state.current?.let { it.id in favorites }
            }.distinctUntilChanged().collect { isFavorite ->
                session.setMediaButtonPreferences(listOfNotNull(isFavorite?.let(::favoriteButton)))
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Fechar o app nos recentes não para a música. Pausada, não há por que manter a notificação.
        // isPlaybackOngoing não serve aqui: continua verdadeiro por 10 minutos depois da pausa.
        if (host.playerController.state.value.isPlaying) return
        host.playerController.releaseService()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.release()
        session = null
        host.playerController.releaseService()
        super.onDestroy()
    }

    private fun openAppIntent(): PendingIntent? = packageManager.getLaunchIntentForPackage(packageName)?.let {
        PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun favoriteButton(isFavorite: Boolean) =
        CommandButton.Builder(if (isFavorite) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName(if (isFavorite) "Tirar das favoritas" else "Favoritar")
            .setSessionCommand(TOGGLE_FAVORITE)
            .build()

    private inner class Callback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            // A fila só muda pelo app, que a guarda no banco junto com a ordem original.
            val player = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                .removeAll(Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS, Player.COMMAND_SET_SHUFFLE_MODE)
                .build()
            val session = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(TOGGLE_FAVORITE).build()
            return MediaSession.ConnectionResult.accept(session, player)
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            val track = host.playerController.state.value.current
            if (customCommand == TOGGLE_FAVORITE && track != null) scope.launch {
                host.favorites.set(track.id, track.id !in host.favorites.observe().first())
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /** O play de um fone com o app fechado chega aqui. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            val result = SettableFuture.create<MediaItemsWithStartPosition>()
            scope.launch {
                val player = host.playerController
                val items = player.resumableItems()
                if (items == null) result.setException(UnsupportedOperationException("Nenhuma fila salva"))
                else result.set(MediaItemsWithStartPosition(items, player.state.value.queue.index, player.positionMs))
            }
            return result
        }

        /** Anota as teclas de fones e relógios, que o Media3 depois entrega como se viessem do próprio app. */
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent,
        ): Boolean {
            val key = intent.mediaKey()
            if (key?.action == KeyEvent.ACTION_DOWN) {
                val name = KeyEvent.keyCodeToString(key.keyCode).removePrefix("KEYCODE_")
                host.playerController.engine.screenOffMeter.log("tecla $name, enviada por ${controllerInfo.packageName}")
            }
            return false
        }
    }

    /** O que chega da notificação, dos fones, do relógio e de outros apps passa por aqui. */
    private inner class ExternalControls(private val controller: Media3PlayerController) :
        ForwardingPlayer(controller.engine.player) {
        override fun pause() {
            logPause()
            super.pause()
        }

        override fun setPlayWhenReady(playWhenReady: Boolean) {
            if (!playWhenReady) logPause()
            super.setPlayWhenReady(playWhenReady)
        }

        private fun logPause() = controller.engine.screenOffMeter
            .log("pausa enviada por ${session?.controllerForCurrentRequest?.packageName ?: "origem desconhecida"}")
    }

    private companion object {
        val TOGGLE_FAVORITE = SessionCommand("player.TOGGLE_FAVORITE", Bundle.EMPTY)
    }
}

/** Acorda o app fechado quando o fone manda tocar. */
@OptIn(UnstableApi::class)
class HeadsetReceiver : MediaButtonReceiver() {
    /** Só o play acorda o app: um serviço iniciado sem nada para tocar é derrubado pelo Android. */
    override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean = when (intent.mediaKey()?.keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> true
        else -> false
    }
}

@Suppress("DEPRECATION") // A versão nova só existe a partir do Android 13.
private fun Intent.mediaKey(): KeyEvent? = getParcelableExtra(Intent.EXTRA_KEY_EVENT)
