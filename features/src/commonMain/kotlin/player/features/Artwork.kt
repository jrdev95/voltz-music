package player.features

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import player.core.domain.Track
import player.designsystem.AppTheme
import player.designsystem.CoverColors
import player.designsystem.PlayerIcons
import player.designsystem.look

/** De onde vem uma capa: do arquivo [uri] ou, nas do Spotify, de [url]. */
data class Cover(val uri: String, val url: String? = null) {
    val isSpotify get() = uri.startsWith("spotify:")
}

internal fun Track.cover() = Cover(uri, coverUrl)

/** Busca capas. Cada plataforma tem o seu. */
interface ArtworkLoader {
    /** A capa, se já estiver na memória. */
    fun cached(cover: Cover, large: Boolean): ImageBitmap?

    /** Nulo quando não há capa. */
    suspend fun load(cover: Cover, large: Boolean): ImageBitmap?
}

internal val LocalArtworkLoader = staticCompositionLocalOf<ArtworkLoader> { error("Sem carregador de capas") }

/** Tamanhos em que uma capa aparece. Cada tema arredonda do seu jeito. */
internal enum class CoverSize { ROW, CARD, PLAYER }

@Composable
internal fun coverShape(size: CoverSize, spotify: Boolean): Shape = when {
    // O Spotify só permite as capas dele inteiras, com cantos de até 4 ou 8 dp.
    spotify -> RoundedCornerShape(if (size == CoverSize.ROW) 4.dp else 8.dp)
    look.theme == AppTheme.NOTHING -> RoundedCornerShape(if (size == CoverSize.PLAYER) 12.dp else 6.dp)
    size == CoverSize.ROW -> RoundedCornerShape(if (look.theme == AppTheme.HYPER) 18.dp else 14.dp)
    else -> RoundedCornerShape(if (look.theme == AppTheme.HYPER) 32.dp else 28.dp)
}

@Composable
internal fun rememberArtwork(cover: Cover?, large: Boolean = false): ImageBitmap? {
    val loader = LocalArtworkLoader.current
    var image by remember(cover, large) { mutableStateOf(cover?.let { loader.cached(it, large) }) }
    LaunchedEffect(cover, large) {
        if (cover != null) loader.load(cover, large)?.let { image = it }
    }
    return image
}

@Composable
internal fun Artwork(cover: Cover?, modifier: Modifier, size: CoverSize = CoverSize.ROW, shape: Shape = coverShape(size, cover?.isSpotify == true)) =
    ArtworkImage(rememberArtwork(cover, large = size == CoverSize.PLAYER), modifier, shape)

@Composable
internal fun ArtworkImage(image: ImageBitmap?, modifier: Modifier, shape: Shape) {
    Box(modifier.clip(shape).background(look.colors.cardHigh), contentAlignment = Alignment.Center) {
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(PlayerIcons.Note, null, Modifier.fillMaxSize(0.4f), tint = look.colors.muted)
    }
}

/** As cores da capa atual. Sem capa, valem as do desenho original. */
@Composable
internal fun rememberCoverColors(cover: Cover?, loader: ArtworkLoader): CoverColors {
    var colors by remember { mutableStateOf(CoverColors.Default) }
    LaunchedEffect(cover) {
        colors = cover?.let { loader.load(it, large = false) }
            ?.let { image -> withContext(Dispatchers.Default) { CoverColors.from(image) } }
            ?: CoverColors.Default
    }
    return colors
}
