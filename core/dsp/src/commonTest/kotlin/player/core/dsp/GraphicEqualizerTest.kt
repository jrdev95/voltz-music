package player.core.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GraphicEqualizerTest {
    private val rates = listOf(44_100, 48_000, 96_000, 192_000)
    private val deepBass = listOf(7.0, 6.0, 4.0, 1.5, 0.0, -1.5, -1.0, 0.5, 2.0, 3.0)

    @Test
    fun eachBandReachesItsGainAtItsCenter() {
        for (rate in rates) for (band in 0 until 10) for (gain in listOf(-12.0, -6.0, 6.0, 12.0)) {
            val settings = EqualizerSettings(enabled = true).withGain(band, gain)
            val measured = measureDb(settings, EqualizerSettings.FREQUENCIES_HZ[band], rate) -
                settings.automaticPreampDb(rate)
            assertEquals(gain, measured, 0.05, "banda $band, $gain dB, $rate Hz")
        }
    }

    @Test
    fun measuredCurveMatchesTheory() {
        val settings = EqualizerSettings(enabled = true, gainsDb = deepBass)
        for (rate in rates) {
            var frequency = 25.0
            while (frequency < 19_000) {
                val expected = settings.responseDb(frequency, rate) + settings.automaticPreampDb(rate)
                assertEquals(expected, measureDb(settings, frequency, rate), 0.05, "$frequency Hz a $rate Hz")
                frequency *= 1.6
            }
        }
    }

    @Test
    fun automaticPreampCoversOverlappingBands() {
        val settings = EqualizerSettings(enabled = true, gainsDb = List(10) { 12.0 })
        val preamp = settings.automaticPreampDb(48_000)
        assertTrue(preamp < -12.0, "bandas vizinhas se somam: $preamp")
        var frequency = 20.0
        while (frequency < 20_000) {
            assertTrue(settings.responseDb(frequency, 48_000) + preamp < 0.01)
            frequency *= 1.013
        }
    }

    @Test
    fun disabledLeavesEverySampleIdentical() {
        val equalizer = GraphicEqualizer().apply {
            configure(96_000, 2)
            settings = EqualizerSettings(enabled = false, gainsDb = deepBass)
        }
        val original = noise(20_000)
        val processed = original.copyOf()
        equalizer.process(processed, processed.size / 2)
        assertContentEquals(original, processed)
    }

    @Test
    fun turningOffReturnsToIdenticalSamples() {
        val equalizer = GraphicEqualizer().apply {
            configure(48_000, 2)
            settings = EqualizerSettings(enabled = true, gainsDb = deepBass)
        }
        equalizer.process(noise(20_000), 10_000)
        equalizer.settings = equalizer.settings.copy(enabled = false)
        equalizer.process(FloatArray(96_000), 48_000)
        assertTrue(equalizer.isTransparent)

        val original = noise(4_000)
        val processed = original.copyOf()
        equalizer.process(processed, 2_000)
        assertContentEquals(original, processed)
    }

    @Test
    fun changesDoNotClick() {
        val rate = 48_000
        val samples = FloatArray(rate) { (0.25 * sin(2 * PI * 100 * it / rate)).toFloat() }
        val equalizer = GraphicEqualizer().apply { configure(rate, 1) }
        val chunk = FloatArray(480)
        for (start in samples.indices step chunk.size) {
            if (start == 9_600) equalizer.settings = EqualizerSettings(true, List(10) { if (it < 3) 12.0 else 0.0 })
            if (start == 24_000) equalizer.settings = equalizer.settings.copy(enabled = false)
            samples.copyInto(chunk, 0, start, start + chunk.size)
            equalizer.process(chunk, chunk.size)
            chunk.copyInto(samples, start)
        }
        // Um estalo aparece como quebra na segunda diferença; a senoide pura fica perto de 4e-5.
        val worst = (2 until samples.size).maxOf { abs(samples[it] - 2 * samples[it - 1] + samples[it - 2]) }
        assertTrue(worst < 2e-3, "maior quebra: $worst")
    }

    @Test
    fun channelsAreIndependentAndChunkSizeIsIrrelevant() {
        val settings = EqualizerSettings(enabled = true, gainsDb = deepBass)
        val left = noise(8_192)
        val stereo = FloatArray(left.size * 2) { if (it % 2 == 0) left[it / 2] else 0f }
        val whole = GraphicEqualizer().apply { configure(48_000, 2); this.settings = settings; reset() }
        val expected = stereo.copyOf().also { whole.process(it, left.size) }
        assertTrue(expected.filterIndexed { i, _ -> i % 2 == 1 }.all { it == 0f })

        val pieces = GraphicEqualizer().apply { configure(48_000, 2); this.settings = settings; reset() }
        var frame = 0
        val sizes = Random(3)
        while (frame < left.size) {
            val count = minOf(sizes.nextInt(1, 700), left.size - frame)
            val part = stereo.copyOfRange(frame * 2, (frame + count) * 2)
            pieces.process(part, count)
            for (i in part.indices) assertEquals(expected[frame * 2 + i], part[i], 1e-6f)
            frame += count
        }
    }

    @Test
    fun settingsMadeBeforeTheRateIsKnownAreAdaptedToIt() {
        val settings = EqualizerSettings(enabled = true, gainsDb = deepBass)
        val early = GraphicEqualizer().apply { this.settings = settings; configure(96_000, 1); reset() }
        val late = GraphicEqualizer().apply { configure(96_000, 1); this.settings = settings; reset() }
        val a = noise(4_000)
        val b = a.copyOf()
        early.process(a, a.size)
        late.process(b, b.size)
        assertContentEquals(b, a)
    }

    private fun noise(size: Int) = Random(7).let { r -> FloatArray(size) { r.nextFloat() - 0.5f } }

    /** Toca uma senoide pelo equalizador e mede quanto ela mudou, já com o filtro estabilizado. */
    private fun measureDb(settings: EqualizerSettings, frequency: Double, rate: Int): Double {
        val equalizer = GraphicEqualizer().apply { configure(rate, 1); this.settings = settings; reset() }
        val settle = rate / 2
        val window = ((rate / 2) / (rate / frequency)).toInt().let { (it * rate / frequency).toInt() }
        val samples = FloatArray(settle + window) { (0.1 * sin(2 * PI * frequency * it / rate)).toFloat() }
        equalizer.process(samples, samples.size)
        var re = 0.0
        var im = 0.0
        for (n in settle until samples.size) {
            re += samples[n] * cos(2 * PI * frequency * n / rate)
            im += samples[n] * sin(2 * PI * frequency * n / rate)
        }
        return 20 * log10(2 * sqrt(re * re + im * im) / window / 0.1)
    }
}
