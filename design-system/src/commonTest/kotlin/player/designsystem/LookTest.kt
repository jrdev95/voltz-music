package player.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LookTest {
    @Test
    fun choiceSurvivesSaving() {
        val choice = Appearance(AppTheme.NOTHING, ThemeMode.LIGHT, pureBlack = true, lite = true)
        assertEquals(choice, Appearance.decode(choice.encode()))
        assertEquals(Appearance(), Appearance.decode(null))
        assertEquals(Appearance(), Appearance.decode("OUTRO,x"))
    }

    @Test
    fun strongestColorsOfTheCoverLead() {
        val teal = 0xFF17525C.toInt()
        val coral = 0xFFF0714A.toInt()
        val colors = CoverColors.fromPixels(IntArray(1000) { if (it < 700) teal else coral })
        assertTrue(colors.first.hue in 30f..50f, "principal ${colors.first}")
        assertTrue(colors.second.hue in 195f..225f, "segunda ${colors.second}")
    }

    @Test
    fun grayCoverGivesGrayTheme() {
        val colors = CoverColors.fromPixels(IntArray(1000) { if (it % 2 == 0) 0xFF202020.toInt() else 0xFFE0E0E0.toInt() })
        assertEquals(0f, colors.first.chroma)
    }

    /** Qualquer capa precisa dar texto legível, nos três temas, claro, escuro e preto puro. */
    @Test
    fun textIsReadableWithAnyCover() {
        val problems = mutableListOf<String>()
        for (hue in 0 until 360 step 15) for (other in listOf(0f, 90f, 180f)) for (chroma in listOf(0f, 0.05f, 0.25f)) {
            val cover = CoverColors(Tone(hue.toFloat(), chroma), Tone((hue + other) % 360, chroma), Tone((hue + 52f) % 360, chroma))
            for (theme in AppTheme.entries) for (dark in listOf(true, false)) for (pure in listOf(true, false)) {
                val c = lookColors(theme, dark, pure, cover)
                fun check(name: String, ink: Color, paper: Color, least: Double) {
                    val under = paper.compositeOver(c.background)
                    val ratio = contrast(ink.compositeOver(under), under)
                    if (ratio < least) problems += "$theme escuro=$dark $name $hue/$other/$chroma: $ratio"
                }
                check("texto", c.text, c.background, 7.0)
                check("apoio", c.muted, c.background, 4.5)
                check("cartão", c.text, c.card, 7.0)
                check("apoio no cartão", c.muted, c.card, 4.5)
                check("botão", c.onSolid, c.solid, 4.5)
                check("tocar", c.onAccent, c.accent, 4.5)
                check("segunda", c.onSecond, c.second, 4.5)
                check("terceira", c.onThird, c.third, 4.5)
                if (theme == AppTheme.HYPER) check("sobre o brilho", c.text, c.coolGlow, 4.5)
            }
        }
        assertTrue(problems.isEmpty(), problems.size.toString() + "\n" + problems.take(12).joinToString("\n"))
    }

    private fun contrast(a: Color, b: Color): Double {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }
}
