package player.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Cores do Material 3 Expressive aprovadas nos mockups. Os três temas entram na etapa 3.
private val Dark = darkColorScheme(
    primary = Color(0xFFFF8B66),
    onPrimary = Color(0xFF3D0F00),
    background = Color(0xFF121416),
    onBackground = Color(0xFFF0EFF0),
    surface = Color(0xFF121416),
    onSurface = Color(0xFFF0EFF0),
    onSurfaceVariant = Color(0xFFC3C6C8),
)

private val Light = lightColorScheme(
    primary = Color(0xFFC2431A),
    onPrimary = Color.White,
    background = Color(0xFFFFF6F1),
    onBackground = Color(0xFF201A18),
    surface = Color(0xFFFFF6F1),
    onSurface = Color(0xFF201A18),
    onSurfaceVariant = Color(0xFF574541),
)

@Composable
fun PlayerTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
