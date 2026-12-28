package player.core.dsp

import kotlin.concurrent.Volatile

import kotlin.math.abs

/**
 * Equalizador gráfico de 10 bandas em cascata.
 *
 * [process] roda na thread de áudio e não aloca memória. [settings] pode ser trocado de
 * qualquer thread; a mudança é feita aos poucos para não estalar. Desligado e em repouso,
 * as amostras não são tocadas.
 */
class GraphicEqualizer {
    @Volatile
    private var requested = Target(EqualizerSettings(), DEFAULT_RATE)

    @Volatile
    private var sampleRate = DEFAULT_RATE
    private var lastRequested = requested
    private var resolved = requested
    private var channels = 0
    private var states = DoubleArray(0)

    private val bands = Array(EqualizerSettings.BAND_COUNT) { PeakingBand() }
    private val gains = DoubleArray(EqualizerSettings.BAND_COUNT)
    private val active = BooleanArray(EqualizerSettings.BAND_COUNT)
    private var preampDb = 0.0

    var settings: EqualizerSettings
        get() = requested.settings
        set(value) { requested = Target(value, sampleRate) }

    /** Verdadeiro quando o próximo bloco vai passar sem nenhuma alteração. Só na thread de áudio. */
    val isTransparent: Boolean
        get() = currentGoal().isFlat && preampDb == 0.0 && active.none { it }

    fun configure(sampleRateHz: Int, channelCount: Int) {
        require(sampleRateHz > 0 && channelCount > 0)
        if (sampleRateHz == sampleRate && channelCount == channels) return
        sampleRate = sampleRateHz
        channels = channelCount
        states = DoubleArray(EqualizerSettings.BAND_COUNT * channelCount * 2)
        reset()
    }

    /** Esquece o som anterior e assume o ajuste atual de imediato. Usar ao pular na música. */
    fun reset() {
        states.fill(0.0)
        val goal = currentGoal()
        preampDb = goal.preampDb
        for (i in bands.indices) {
            gains[i] = goal.gainsDb[i]
            active[i] = gains[i] != 0.0
            if (active[i]) updateBand(i)
        }
    }

    /** Processa [frames] quadros intercalados, no próprio vetor. */
    fun process(samples: FloatArray, frames: Int) {
        check(channels > 0) { "Chame configure antes" }
        var start = 0
        while (start < frames) {
            val goal = currentGoal()
            if (goal.isFlat && preampDb == 0.0 && active.none { it }) return
            val count = minOf(BLOCK_FRAMES, frames - start)
            processBlock(goal, samples, start, count)
            start += count
        }
    }

    /**
     * O alvo pedido pela tela, refeito se ela o calculou para outra taxa de amostragem.
     * Só a thread de áudio escreve aqui, então nenhum pedido se perde na troca de faixa.
     */
    private fun currentGoal(): Target {
        val latest = requested
        if (latest !== lastRequested || resolved.sampleRateHz != sampleRate) {
            lastRequested = latest
            resolved = if (latest.sampleRateHz == sampleRate) latest else Target(latest.settings, sampleRate)
        }
        return resolved
    }

    private fun processBlock(goal: Target, samples: FloatArray, start: Int, count: Int) {
        val maxStep = SLEW_DB_PER_SECOND * count / sampleRate
        for (i in bands.indices) {
            val next = approach(gains[i], goal.gainsDb[i], maxStep)
            if (next != gains[i]) {
                gains[i] = next
                active[i] = true
                updateBand(i)
            }
        }
        val fromGain = decibelsToGain(preampDb)
        preampDb = approach(preampDb, goal.preampDb, maxStep)
        val gainStep = (decibelsToGain(preampDb) - fromGain) / count

        for (channel in 0 until channels) {
            var index = start * channels + channel
            for (n in 1..count) {
                var x = samples[index] * (fromGain + gainStep * n)
                for (i in bands.indices) {
                    if (!active[i]) continue
                    val band = bands[i]
                    val s = (i * channels + channel) * 2
                    val y = band.b0 * x + states[s]
                    states[s] = band.b1 * x - band.a1 * y + states[s + 1]
                    states[s + 1] = band.b2 * x - band.a2 * y
                    x = y
                }
                samples[index] = x.toFloat()
                index += channels
            }
        }
        for (i in bands.indices) if (active[i] && gains[i] == 0.0 && hasSettled(i)) active[i] = false
    }

    /** Uma banda zerada só sai da cascata depois que o resto do som dela acaba. */
    private fun hasSettled(band: Int): Boolean {
        val from = band * channels * 2
        for (s in from until from + channels * 2) if (abs(states[s]) > SILENCE) return false
        for (s in from until from + channels * 2) states[s] = 0.0
        return true
    }

    private fun updateBand(i: Int) =
        bands[i].set(EqualizerSettings.FREQUENCIES_HZ[i], gains[i], EqualizerSettings.BAND_Q, sampleRate)

    private fun approach(from: Double, to: Double, step: Double) =
        if (abs(to - from) <= step) to else if (to > from) from + step else from - step

    /** Alvo já calculado fora da thread de áudio. */
    private class Target(val settings: EqualizerSettings, val sampleRateHz: Int) {
        val gainsDb = DoubleArray(EqualizerSettings.BAND_COUNT) { i ->
            if (settings.enabled && EqualizerSettings.isBandUsable(i, sampleRateHz)) settings.gainsDb[i] else 0.0
        }
        val preampDb = if (settings.enabled) settings.automaticPreampDb(sampleRateHz) else 0.0
        val isFlat = preampDb == 0.0 && gainsDb.all { it == 0.0 }
    }

    private companion object {
        const val DEFAULT_RATE = 48_000
        const val BLOCK_FRAMES = 64
        const val SLEW_DB_PER_SECOND = 300.0

        /** Cerca de −180 dB, muito abaixo do que 24 bits representam. */
        const val SILENCE = 1e-9
    }
}
