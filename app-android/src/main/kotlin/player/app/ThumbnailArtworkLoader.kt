package player.app

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import player.features.ArtworkLoader
import player.features.Cover
import java.io.IOException

/** Capas tiradas do arquivo da música pelo próprio Android, que as guarda em disco, ou baixadas por [download]. */
class ThumbnailArtworkLoader(private val context: Context, private val download: suspend (url: String) -> Bitmap?) : ArtworkLoader {
    private val dispatcher = Dispatchers.IO.limitedParallelism(4)
    private val memory = object : LruCache<String, ImageBitmap>(MEMORY_KB) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    override fun cached(cover: Cover, large: Boolean): ImageBitmap? =
        memory[key(cover, large)] ?: if (large) memory[key(cover, false)] else null

    override suspend fun load(cover: Cover, large: Boolean): ImageBitmap? {
        val key = key(cover, large)
        memory[key]?.let { return it }
        cover.url?.let { url -> return download(if (large) url.replace(MEDIUM, LARGE) else url)?.asImageBitmap()?.also { memory.put(key, it) } }
        return withContext(dispatcher) {
            val side = if (large) LARGE_PX else SMALL_PX
            try {
                context.contentResolver.loadThumbnail(Uri.parse(cover.uri), Size(side, side), null)
                    .asImageBitmap()
                    .also { memory.put(key, it) }
            } catch (_: IOException) {
                null // Sem capa, ou o arquivo saiu do aparelho.
            } catch (_: SecurityException) {
                null
            }
        }
    }

    private fun key(cover: Cover, large: Boolean) = (cover.url ?: cover.uri) + if (large) " g" else ""

    private companion object {
        const val MEMORY_KB = 32 * 1024
        const val SMALL_PX = 168
        const val LARGE_PX = 1024

        /** O começo do nome das capas do Spotify diz o tamanho: 300 e 640 pontos. */
        const val MEDIUM = "/ab67616d00001e02"
        const val LARGE = "/ab67616d0000b273"
    }
}
