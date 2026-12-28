package player.platform.audio

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Executors

/** Capas para a notificação e a tela de bloqueio, tiradas do arquivo da música pelo próprio Android, ou baixadas do Spotify. */
@OptIn(UnstableApi::class)
internal class ArtworkBitmapLoader(private val context: Context) : BitmapLoader {
    private val executor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
    private val decoder = DataSourceBitmapLoader.Builder(context).build()

    override fun supportsMimeType(mimeType: String) = decoder.supportsMimeType(mimeType)
    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = decoder.decodeBitmap(data)

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        if (uri.scheme == "https") decoder.loadBitmap(uri)
        else executor.submit<Bitmap> { context.contentResolver.loadThumbnail(uri, Size(SIZE_PX, SIZE_PX), null) }

    private companion object { const val SIZE_PX = 640 }
}
