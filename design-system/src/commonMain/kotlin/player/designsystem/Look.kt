package player.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.FontResource
import player.designsystem.generated.resources.Res
import player.designsystem.generated.resources.doto
import player.designsystem.generated.resources.figtree
import player.designsystem.generated.resources.google_sans_flex
import player.designsystem.generated.resources.space_grotesk
import player.designsystem.generated.resources.space_mono

/** As cores de um tema. Nem todo tema usa todas. */
@Immutable
data class LookColors(
    val background: Color,
    val text: Color,
    val muted: Color,
    /** Linhas finas e contornos. */
    val line: Color,
    val card: Color,
    val cardHigh: Color,
    /** O botão de tocar e o progresso. */
    val accent: Color,
    val onAccent: Color,
    val second: Color,
    val onSecond: Color,
    val third: Color,
    val onThird: Color,
    /** A parte que falta do progresso e controles desligados. */
    val track: Color,
    /** Escolhas e botões cheios. */
    val solid: Color,
    val onSolid: Color,
    /** Brilhos de fundo do HyperOS. */
    val warmGlow: Color = Color.Transparent,
    val coolGlow: Color = Color.Transparent,
)

@Immutable
class Look(
    val theme: AppTheme,
    val dark: Boolean,
    val lite: Boolean,
    val colors: LookColors,
    val type: LookType,
) {
    /** Margem lateral das telas. */
    val margin = if (theme == AppTheme.NOTHING) 24.dp else 16.dp
}

@Immutable
data class LookType(
    /** Títulos de tela. */
    val title: TextStyle,
    val section: TextStyle,
    val item: TextStyle,
    /** Artista, duração e outros detalhes. */
    val detail: TextStyle,
    /** Números grandes em pontos, só no Nothing. */
    val dots: TextStyle,
    val body: TextStyle,
    val button: TextStyle,
)

val LocalLook = staticCompositionLocalOf<Look> { error("Sem tema") }

val look: Look @Composable get() = LocalLook.current

private val RED = Color(0xFFD71921)

internal fun lookColors(theme: AppTheme, dark: Boolean, pure: Boolean, cover: CoverColors): LookColors = when (theme) {
    AppTheme.HYPER -> if (dark) LookColors(
        background = if (pure) Color.Black else cover.second.at(0.235f, 0.035f),
        text = Color.White,
        muted = Color(0xC4FFFFFF),
        line = Color(0x26FFFFFF),
        card = Color(0x17FFFFFF),
        cardHigh = Color(0x30FFFFFF),
        accent = Color.White,
        onAccent = cover.second.at(0.26f, 0.04f),
        second = Color(0x30FFFFFF),
        onSecond = Color.White,
        third = Color(0x30FFFFFF),
        onThird = Color.White,
        track = Color(0x3DFFFFFF),
        solid = Color.White,
        onSolid = cover.second.at(0.26f, 0.04f),
        warmGlow = cover.first.at(0.66f, 0.165f).copy(alpha = if (pure) 0.4f else 0.9f),
        coolGlow = cover.second.at(0.53f, 0.09f).copy(alpha = if (pure) 0.4f else 1f),
    ) else cover.second.at(0.26f, 0.04f).let { ink ->
        LookColors(
            background = cover.second.at(0.972f, 0.008f),
            text = ink,
            muted = ink.copy(alpha = 0.76f),
            line = ink.copy(alpha = 0.14f),
            card = Color(0x73FFFFFF),
            cardHigh = Color(0xA6FFFFFF),
            accent = ink,
            onAccent = Color.White,
            second = Color(0xA6FFFFFF),
            onSecond = ink,
            third = Color(0xA6FFFFFF),
            onThird = ink,
            track = ink.copy(alpha = 0.17f),
            solid = ink,
            onSolid = Color.White,
            warmGlow = cover.first.at(0.855f, 0.095f),
            coolGlow = cover.second.at(0.865f, 0.06f),
        )
    }
    // O Nothing é preto e branco. O vermelho é sempre o mesmo, seja qual for a capa.
    AppTheme.NOTHING -> LookColors(
        background = if (!dark) Color(0xFFF5F5F5) else if (pure) Color.Black else Color(0xFF0C0C0C),
        text = if (dark) Color.White else Color.Black,
        muted = if (dark) Color(0xFF9E9E9E) else Color(0xFF636363),
        line = if (dark) Color(0xFF333333) else Color(0xFFCCCCCC),
        card = if (!dark) Color(0xFFF5F5F5) else if (pure) Color.Black else Color(0xFF0C0C0C),
        cardHigh = if (dark) Color(0xFF1C1C1C) else Color(0xFFE6E6E6),
        accent = RED,
        onAccent = Color.White,
        second = Color.Transparent,
        onSecond = if (dark) Color.White else Color.Black,
        third = RED,
        onThird = Color.White,
        track = if (dark) Color(0xFF3F3F3F) else Color(0xFFC4C4C4),
        solid = if (dark) Color.White else Color.Black,
        onSolid = if (dark) Color.Black else Color.White,
    )
    AppTheme.MATERIAL -> with(cover) {
        val yellow = third.at(0.885f, 0.15f)
        val onYellow = third.at(0.30f, 0.06f)
        if (dark) LookColors(
            background = if (pure) Color.Black else second.at(0.19f, 0.007f),
            text = second.at(0.955f, 0.003f),
            muted = second.at(0.82f, 0.007f),
            line = second.at(0.37f, 0.012f),
            card = second.at(if (pure) 0.2f else 0.24f, 0.008f),
            cardHigh = second.at(0.295f, 0.01f),
            accent = first.at(0.765f, 0.145f),
            onAccent = first.at(0.24f, 0.07f),
            second = second.at(0.40f, 0.06f),
            onSecond = second.at(0.94f, 0.045f),
            third = yellow,
            onThird = onYellow,
            track = second.at(0.37f, 0.012f),
            solid = first.at(0.765f, 0.145f),
            onSolid = first.at(0.24f, 0.07f),
        ) else LookColors(
            background = first.at(0.98f, 0.012f),
            text = first.at(0.22f, 0.012f),
            muted = first.at(0.41f, 0.028f),
            line = first.at(0.87f, 0.045f),
            card = first.at(0.953f, 0.025f),
            cardHigh = first.at(0.915f, 0.04f),
            accent = first.at(0.54f, 0.17f),
            onAccent = Color.White,
            second = second.at(0.89f, 0.055f),
            onSecond = second.at(0.31f, 0.05f),
            third = yellow,
            onThird = onYellow,
            track = first.at(0.87f, 0.045f),
            solid = first.at(0.54f, 0.17f),
            onSolid = Color.White,
        )
    }
}

@Composable
private fun family(font: FontResource) = FontFamily(
    listOf(400, 500, 600, 700).map { weight ->
        Font(font, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    },
)

@Composable
internal fun lookType(theme: AppTheme): LookType = when (theme) {
    AppTheme.HYPER -> family(Res.font.figtree).let { f ->
        val body = TextStyle(fontFamily = f, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp)
        LookType(
            title = body.copy(fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.025).em),
            section = body.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
            item = body.copy(fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
            detail = body.copy(fontSize = 13.sp, lineHeight = 18.sp),
            dots = body,
            body = body,
            button = body.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
        )
    }
    AppTheme.NOTHING -> family(Res.font.space_grotesk).let { f ->
        val mono = TextStyle(fontFamily = FontFamily(Font(Res.font.space_mono)), fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.05.em)
        val dots = TextStyle(fontFamily = FontFamily(Font(Res.font.doto, FontWeight.Black)), fontWeight = FontWeight.Black, letterSpacing = (-0.03).em)
        val body = TextStyle(fontFamily = f, fontSize = 16.sp, lineHeight = 22.sp)
        LookType(
            title = dots.copy(fontSize = 30.sp, lineHeight = 34.sp),
            section = mono.copy(fontSize = 13.sp),
            item = body.copy(fontWeight = FontWeight.Medium, fontSize = 17.sp),
            detail = mono,
            dots = dots,
            body = body,
            button = mono.copy(fontSize = 13.sp),
        )
    }
    AppTheme.MATERIAL -> family(Res.font.google_sans_flex).let { f ->
        val body = TextStyle(fontFamily = f, fontSize = 16.sp, lineHeight = 23.sp)
        LookType(
            title = body.copy(fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-0.03).em),
            section = body.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
            item = body.copy(fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
            detail = body.copy(fontSize = 14.sp, lineHeight = 19.sp),
            dots = body,
            body = body,
            button = body.copy(fontWeight = FontWeight.SemiBold),
        )
    }
}

/** Menus, diálogos e campos vêm do Material, vestidos com as cores do tema. */
internal fun Look.scheme(): ColorScheme {
    // Vidro sobre vidro ficaria ilegível: o que abre por cima é opaco.
    val sheet = when {
        theme != AppTheme.HYPER -> colors.cardHigh
        dark -> Color(0xFF26343A)
        else -> Color.White
    }
    // O vermelho do Nothing é escuro demais para letra pequena.
    val link = if (theme == AppTheme.MATERIAL) colors.accent else colors.text
    val error = if (dark) Color(0xFFFFB4AB) else Color(0xFFB3261E)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = link,
        onPrimary = if (theme == AppTheme.MATERIAL) colors.onAccent else colors.onSolid,
        secondaryContainer = colors.cardHigh,
        background = colors.background,
        onBackground = colors.text,
        surface = colors.background,
        onSurface = colors.text,
        onSurfaceVariant = colors.muted,
        surfaceVariant = colors.cardHigh,
        surfaceContainer = sheet,
        surfaceContainerHigh = sheet,
        surfaceContainerHighest = colors.cardHigh,
        surfaceTint = Color.Transparent,
        outline = colors.muted,
        outlineVariant = colors.line,
        error = error,
        errorContainer = if (dark) Color(0xFF5C1A16) else Color(0xFFF9DEDC),
        onErrorContainer = if (dark) Color(0xFFFFDAD5) else Color(0xFF410E0B),
    )
}

internal fun LookType.typography() = Typography(
    headlineSmall = section.copy(fontSize = 20.sp, lineHeight = 26.sp),
    headlineMedium = title,
    titleLarge = section,
    titleMedium = item,
    bodyLarge = body,
    bodyMedium = body.copy(fontSize = 15.sp),
    bodySmall = detail,
    labelLarge = button,
)

internal fun shapes(theme: AppTheme) = if (theme == AppTheme.NOTHING) Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(14.dp), extraLarge = RoundedCornerShape(16.dp),
) else Shapes(
    extraSmall = RoundedCornerShape(16.dp), small = RoundedCornerShape(16.dp), medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(28.dp), extraLarge = RoundedCornerShape(32.dp),
)
