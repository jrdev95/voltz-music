package player.core.domain

/**
 * Formato lido do conteúdo do arquivo, nunca deduzido pela extensão.
 * Campos nulos significam "desconhecido" e assim devem aparecer na tela.
 */
data class AudioFormat(
    val codec: String,
    val sampleRateHz: Int? = null,
    val bitsPerSample: Int? = null,
) {
    /** Exemplo: "FLAC 24/96". Mostra só o que se sabe. */
    val summary: String
        get() {
            val rate = sampleRateHz?.let(::formatKilohertz)
            return when {
                bitsPerSample != null && rate != null -> "$codec $bitsPerSample/$rate"
                rate != null -> "$codec $rate kHz"
                bitsPerSample != null -> "$codec $bitsPerSample bits"
                else -> codec
            }
        }
}

private fun formatKilohertz(hertz: Int): String {
    val whole = hertz / 1000
    val fraction = (hertz % 1000).toString().padStart(3, '0').trimEnd('0')
    return if (fraction.isEmpty()) "$whole" else "$whole,$fraction"
}
