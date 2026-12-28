package player.core.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/**
 * Coeficientes de um filtro biquad do tipo "peaking" (fórmulas de Robert Bristow-Johnson),
 * já normalizados por a0. Reaproveita o próprio objeto para não alocar durante a reprodução.
 */
internal class PeakingBand {
    var b0 = 1.0; private set
    var b1 = 0.0; private set
    var b2 = 0.0; private set
    var a1 = 0.0; private set
    var a2 = 0.0; private set

    fun set(frequencyHz: Double, gainDb: Double, q: Double, sampleRateHz: Int) {
        val a = 10.0.pow(gainDb / 40.0)
        val w = 2.0 * PI * frequencyHz / sampleRateHz
        val alpha = sin(w) / (2.0 * q)
        val a0 = 1.0 + alpha / a
        b0 = (1.0 + alpha * a) / a0
        b1 = -2.0 * cos(w) / a0
        b2 = (1.0 - alpha * a) / a0
        a1 = b1
        a2 = (1.0 - alpha / a) / a0
    }

    /** Ganho teórico do filtro em uma frequência, em decibéis. */
    fun magnitudeDb(frequencyHz: Double, sampleRateHz: Int): Double {
        val w = 2.0 * PI * frequencyHz / sampleRateHz
        val c1 = cos(w); val s1 = sin(w)
        val c2 = cos(2 * w); val s2 = sin(2 * w)
        val numRe = b0 + b1 * c1 + b2 * c2
        val numIm = b1 * s1 + b2 * s2
        val denRe = 1.0 + a1 * c1 + a2 * c2
        val denIm = a1 * s1 + a2 * s2
        return 10.0 * log10((numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm))
    }
}
