package player.core.dsp

import kotlin.math.pow

/** Ajuste completo do equalizador gráfico. Imutável: a tela troca o objeto inteiro. */
data class EqualizerSettings(
    val enabled: Boolean = false,
    val gainsDb: List<Double> = List(BAND_COUNT) { 0.0 },
) {
    init {
        require(gainsDb.size == BAND_COUNT) { "São necessárias $BAND_COUNT bandas" }
        require(gainsDb.all { it in -MAX_GAIN_DB..MAX_GAIN_DB }) { "Ganho fora de ±$MAX_GAIN_DB dB" }
    }

    fun withGain(band: Int, gainDb: Double) = copy(
        gainsDb = gainsDb.mapIndexed { i, old ->
            if (i == band) gainDb.coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB) else old
        },
    )

    /** Resposta teórica da soma das bandas, sem a pré-amplificação. */
    fun responseDb(frequencyHz: Double, sampleRateHz: Int): Double {
        val band = PeakingBand()
        return gainsDb.indices.sumOf { i ->
            if (gainsDb[i] == 0.0 || !isBandUsable(i, sampleRateHz)) return@sumOf 0.0
            band.set(FREQUENCIES_HZ[i], gainsDb[i], BAND_Q, sampleRateHz)
            band.magnitudeDb(frequencyHz, sampleRateHz)
        }
    }

    /**
     * Redução que impede a curva de passar de 0 dB. Usa o pico da curva somada,
     * porque bandas vizinhas se reforçam e passam do valor de cada uma.
     */
    fun automaticPreampDb(sampleRateHz: Int): Double {
        val bands = gainsDb.indices
            .filter { gainsDb[it] != 0.0 && isBandUsable(it, sampleRateHz) }
            .map { PeakingBand().apply { set(FREQUENCIES_HZ[it], gainsDb[it], BAND_Q, sampleRateHz) } }
        if (bands.isEmpty()) return 0.0
        fun response(frequencyHz: Double) = bands.sumOf { it.magnitudeDb(frequencyHz, sampleRateHz) }

        val top = minOf(20_000.0, sampleRateHz * 0.49)
        var peak = response(top)
        var peakFrequency = top
        fun scan(from: Double, to: Double, step: Double) {
            var frequency = from
            while (frequency <= to) {
                val value = response(frequency)
                if (value > peak) {
                    peak = value
                    peakFrequency = frequency
                }
                frequency *= step
            }
        }
        // Acha a região do pico e depois a percorre com passo fino.
        scan(20.0, top, SCAN_STEP)
        scan(peakFrequency / SCAN_STEP, minOf(top, peakFrequency * SCAN_STEP), FINE_STEP)
        return if (peak <= 0.0) 0.0 else -peak
    }

    companion object {
        const val BAND_COUNT = 10
        const val MAX_GAIN_DB = 12.0

        /** Largura de uma oitava, a distância entre as bandas. */
        internal const val BAND_Q = 1.4142135623730951

        /** Centros exatos; a tela mostra 31, 62, 125... */
        val FREQUENCIES_HZ: List<Double> = List(BAND_COUNT) { 31.25 * 2.0.pow(it) }

        private val SCAN_STEP = 2.0.pow(1.0 / 24.0)
        private val FINE_STEP = 2.0.pow(1.0 / 768.0)

        /** Perto do limite da taxa de amostragem o filtro não tem como atuar. */
        internal fun isBandUsable(band: Int, sampleRateHz: Int) =
            FREQUENCIES_HZ[band] < sampleRateHz * 0.45
    }
}
