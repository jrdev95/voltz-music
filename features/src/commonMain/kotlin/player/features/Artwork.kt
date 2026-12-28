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

/** Busca a capa de uma música. Cada plataforma tem o seu. */
interface ArtworkLoader {
    /** A capa, se já estiver na memória. */
    fun cached(track: Track, large: Boolean): ImageBitmap?

    /** Nulo quando a música não tem capa. */
    suspend fun load(track: Track, large: Boolean): ImageBitmap?
}

internal val LocalArtworkLoader = staticCompositionLocalOf<ArtworkLoader> { error("Sem carregador de capas") }

@Composable
internal fun Artwork(track: Track?, modifier: Modifier, corner: Dp = 8.dp, large: Boolean = false) {
    val loader = LocalArtworkLoader.current
    var image by remember(track?.uri, large) { mutableStateOf(track?.let { loader.cached(it, large) }) }
    LaunchedEffect(track?.uri, large) {
        if (image == null && track != null) image = loader.load(track, large)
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
