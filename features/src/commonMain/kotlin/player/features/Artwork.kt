package player.features

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import player.core.domain.Track
import player.designsystem.PlayerIcons

/** De onde vem uma capa: do arquivo [uri] ou, nas do Spotify, de [url]. */
data class Cover(val uri: String, val url: String? = null)

/** Busca capas. Cada plataforma tem o seu. */
interface ArtworkLoader {
    /** A capa, se já estiver na memória. */
    fun cached(cover: Cover, large: Boolean): ImageBitmap?

    /** Nulo quando não há capa. */
    suspend fun load(cover: Cover, large: Boolean): ImageBitmap?
}

internal val LocalArtworkLoader = staticCompositionLocalOf<ArtworkLoader> { error("Sem carregador de capas") }

@Composable
internal fun Artwork(track: Track?, modifier: Modifier, corner: Dp = 8.dp, large: Boolean = false) = Artwork(
    track?.let { Cover(it.uri, it.coverUrl) },
    modifier,
    // Limite de arredondamento que o Spotify impõe às capas dele.
    if (track?.isSpotify == true) corner.coerceAtMost(if (large) 8.dp else 4.dp) else corner,
    large,
)

@Composable
internal fun Artwork(cover: Cover?, modifier: Modifier, corner: Dp, large: Boolean = false) {
    val loader = LocalArtworkLoader.current
    var image by remember(cover, large) { mutableStateOf(cover?.let { loader.cached(it, large) }) }
    LaunchedEffect(cover, large) {
        if (image == null && cover != null) image = loader.load(cover, large)
    }
    Box(
        modifier.clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = image
        if (loaded != null) Image(loaded, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(PlayerIcons.Note, null, Modifier.fillMaxSize(0.4f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
