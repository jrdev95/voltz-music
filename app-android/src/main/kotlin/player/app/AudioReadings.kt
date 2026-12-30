package player.app

import android.os.Build
import androidx.media3.common.C
import player.core.domain.AudioFormat
import player.features.diagnostics.Reading
import player.platform.audio.AudioSnapshot
import player.platform.audio.ScreenOffResult
import player.platform.audio.pcmName
import player.platform.spotify.SoundReport
import java.util.Locale
import kotlin.math.log10

private val BRAZIL = Locale.forLanguageTag("pt-BR")

/** Traduz as medições em frases. O que não foi medido aparece como desconhecido, nunca como zero. */
internal fun AudioSnapshot.toReadings(equalizerOn: Boolean): List<Reading> = buildList {
    val sinkActive = sink.sampleRateHz > 0
    if (sourceMimeType != null) {
        add(Reading("Arquivo", listOfNotNull(
            sourceMimeType!!.substringAfter('/').uppercase(),
            pcmName(sourceEncoding),
            sourceSampleRateHz?.let(::kilohertz),
        ).joinToString(", ")))
    }
    if (sinkActive) {
        add(Reading("Entregue ao equalizador", "${pcmName(sink.inputEncoding)}, ${kilohertz(sink.sampleRateHz)}, ${sink.channels} canais"))
        add(Reading("Resolução real do sinal", when (sink.signalBits) {
            0 -> "Medindo"
            16 -> "Até 16 bits"
            24 -> "24 bits"
            else -> "Mais fina que 24 bits"
        }))
        add(Reading("Ação do equalizador", when {
            sink.untouched -> "Nenhuma: amostras idênticas às da música"
            equalizerOn -> "Processando em float"
            else -> "Desligando"
        }))
    }
    if (outputSampleRateHz != null) {
        add(Reading("Saída do app para o Android", "${pcmName(outputEncoding)}, ${kilohertz(outputSampleRateHz!!)}. Depois daqui o Android pode converter."))
    }
    if (sinkActive) {
        add(Reading("Pico após o equalizador", if (sink.peak > 0) String.format(BRAZIL, "%.1f dBFS", 20 * log10(sink.peak)) else "Silêncio"))
        add(Reading("Amostras acima do limite", sink.overs.toString()))
        add(Reading("Atraso do equalizador", sink.changeDelayMs?.let { "$it ms" } ?: "Medindo"))
        add(Reading("Custo do equalizador", String.format(BRAZIL, "%.2f%% de um núcleo", sink.cpuPercent)))
    }
    add(Reading("Falhas no som", faults.toString()))
    error?.let { add(Reading("Último erro", it)) }
    add(Reading("Música com a tela apagada", screenOff?.summary() ?: "Ainda sem contagem. Conta sozinho enquanto você ouve."))
    if (diary.isNotEmpty()) add(Reading("Diário", diary.joinToString("\n")))
    decoderName?.let { add(Reading("Decodificador", it)) }
    add(Reading("Aparelho", "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"))
}

/** O formato que o decodificador leu do arquivo. Nada é deduzido pelo nome. */
internal fun AudioSnapshot.format(): AudioFormat? {
    val type = sourceMimeType?.substringAfter('/') ?: return null
    return AudioFormat(
        codec = when (type) {
            "mpeg" -> "MP3"
            "mp4a-latm" -> "AAC"
            "raw" -> "WAV"
            else -> type.uppercase()
        },
        sampleRateHz = sourceSampleRateHz,
        bitsPerSample = when (sourceEncoding) {
            C.ENCODING_PCM_16BIT -> 16
            C.ENCODING_PCM_24BIT -> 24
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
            else -> null
        }.takeIf { type in LOSSLESS },
    )
}

private val LOSSLESS = setOf("flac", "alac", "raw")

internal fun SoundReport.toReadings(): List<Reading> = buildList {
    if (format != null) {
        add(Reading("Spotify: som recebido", listOfNotNull(format, quality?.let { "qualidade $it" }).joinToString(". ")))
        add(Reading("Spotify: tocado", String.format(BRAZIL, "%.0f s, %d falhas, ritmo %s", playedSeconds, faults, pacePercent?.let { "$it%" } ?: "medindo")))
    }
    if (log.isNotEmpty()) add(Reading("Registro do Soloist", log.joinToString("\n")))
}

private fun kilohertz(hertz: Int) = String.format(BRAZIL, if (hertz % 1000 == 0) "%.0f kHz" else "%.1f kHz", hertz / 1000.0)

private fun ScreenOffResult.summary() = String.format(
    BRAZIL,
    "%d min %02d s, %d falhas, processador %.1f%% de um núcleo, bateria −%d%% (gasto do aparelho inteiro)",
    durationMs / 60_000, durationMs / 1000 % 60, faults, cpuPercent, batteryDropPercent,
)
