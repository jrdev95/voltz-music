package player.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.media.MediaRouter2
import android.net.Uri
import android.os.Build
import player.core.domain.Track

/** Compartilha o endereço da música do Spotify ou o arquivo da música do aparelho. */
internal fun share(context: Context, track: Track) {
    val send = Intent(Intent.ACTION_SEND).apply {
        if (track.isSpotify) {
            type = "text/plain"
            val (kind, id) = track.uri.split(':').takeLast(2)
            putExtra(Intent.EXTRA_TEXT, "https://open.spotify.com/$kind/$id")
        } else {
            type = "audio/*"
            val file = Uri.parse(track.uri)
            putExtra(Intent.EXTRA_STREAM, file)
            clipData = ClipData.newRawUri(track.title, file)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    context.startActivity(Intent.createChooser(send, track.title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** A escolha de fone, caixa ou alto-falante do próprio Android. Falso se este aparelho não a oferece. */
internal fun openSoundOutput(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= 34 && MediaRouter2.getInstance(context).showSystemOutputSwitcher()) return true
    val settings = Intent("com.android.settings.panel.action.MEDIA_OUTPUT")
        .putExtra("com.android.settings.panel.extra.PACKAGE_NAME", context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(settings)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
