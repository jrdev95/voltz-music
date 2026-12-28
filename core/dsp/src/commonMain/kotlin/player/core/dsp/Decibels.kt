package player.core.dsp

import kotlin.math.log10
import kotlin.math.pow

/** Converte ganho em decibéis para o fator que multiplica cada amostra. */
fun decibelsToGain(decibels: Double): Double = 10.0.pow(decibels / 20.0)

/** Inverso de [decibelsToGain]. Ganho zero é silêncio: infinito negativo. */
fun gainToDecibels(gain: Double): Double {
    require(gain >= 0.0) { "O ganho não pode ser negativo: $gain" }
    return 20.0 * log10(gain)
}
