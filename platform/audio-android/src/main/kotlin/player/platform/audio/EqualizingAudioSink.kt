package player.platform.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import player.core.dsp.GraphicEqualizer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/**
 * Coloca o equalizador entre o decodificador e a saída do Media3.
 *
 * A cadeia de processadores do DefaultAudioSink converte tudo para 16 bits, ou é ignorada
 * quando a saída é float. Por isso o processamento acontece aqui, antes dela: qualquer PCM
 * vira float, passa pelo equalizador e segue como float na taxa original.
 *
 * Todos os métodos rodam na thread de reprodução; só [measurements] é lido de fora.
 */
@OptIn(UnstableApi::class)
class EqualizingAudioSink(
    delegate: AudioSink,
    private val equalizer: GraphicEqualizer,
) : ForwardingAudioSink(delegate) {

    @Volatile
    var measurements: SinkMeasurements = SinkMeasurements()
        private set

    private var inputEncoding = Format.NO_VALUE
    private var channels = 0
    private var sampleRate = 0

    private var samples = FloatArray(0)
    private var output: ByteBuffer = EMPTY

    /** Bloco de entrada já processado, esperando a saída aceitar tudo. */
    private var pendingInput: ByteBuffer? = null

    private var signalBits = 0
    private var peak = 0f
    private var overs = 0L
    private var processingNs = 0L
    private var processedFrames = 0L
    private var framesSinceReport = 0

    override fun supportsFormat(format: Format) =
        getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    /** Só aceita PCM: som codificado direto na saída passaria por fora do equalizador. */
    override fun getFormatSupport(format: Format): Int {
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW || !PcmToFloat.isSupported(format.pcmEncoding)) {
            return AudioSink.SINK_FORMAT_UNSUPPORTED
        }
        val support = super.getFormatSupport(format.asFloat())
        return if (support == AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY && format.pcmEncoding != C.ENCODING_PCM_FLOAT) {
            AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING
        } else {
            support
        }
    }

    override fun getFormatOffloadSupport(format: Format): AudioOffloadSupport =
        AudioOffloadSupport.DEFAULT_UNSUPPORTED

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        val format = audioSinkConfig.format
        if (!PcmToFloat.isSupported(format.pcmEncoding)) {
            throw AudioSink.ConfigurationException("Formato fora do equalizador", format)
        }
        val floatConfig = AudioSink.AudioSinkConfig.Builder(format.asFloat())
            .setOutputChannelMapping(audioSinkConfig.outputChannelMapping)
            .setTimeline(audioSinkConfig.timeline)
            .setMediaPeriodId(audioSinkConfig.mediaPeriodId)
            .build()
        super.configure(floatConfig)
        inputEncoding = format.pcmEncoding
        channels = format.channelCount
        sampleRate = format.sampleRate
        equalizer.configure(sampleRate, channels)
        clearMeasurements()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (pendingInput == null) {
            process(buffer)
            pendingInput = buffer
        }
        check(pendingInput === buffer) { "O Media3 trocou o bloco antes de terminar o anterior" }
        if (!super.handleBuffer(output, presentationTimeUs, encodedAccessUnitCount)) return false

        buffer.position(buffer.limit())
        pendingInput = null
        report(presentationTimeUs)
        return true
    }

    override fun flush() {
        forgetPending()
        super.flush()
    }

    override fun reset() {
        forgetPending()
        super.reset()
    }

    private fun forgetPending() {
        pendingInput = null
        output = output.duplicate().order(ByteOrder.nativeOrder())
        equalizer.reset()
    }

    private fun process(input: ByteBuffer) {
        val count = input.remaining() / PcmToFloat.bytesPerSample(inputEncoding)
        val frames = count / channels
        if (samples.size < count) samples = FloatArray(count)
        if (output.capacity() < count * Float.SIZE_BYTES) {
            output = ByteBuffer.allocateDirect(count * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
        }
        val start = System.nanoTime()
        PcmToFloat.convert(input, inputEncoding, samples, count)
        measureResolution(count)
        equalizer.process(samples, frames)
        output.clear()
        output.asFloatBuffer().put(samples, 0, count)
        output.limit(count * Float.SIZE_BYTES)
        processingNs += System.nanoTime() - start

        for (i in 0 until count) {
            val level = abs(samples[i])
            peak = max(peak, level)
            if (level > 1f) overs++
        }
        processedFrames += frames
        framesSinceReport += frames
    }

    /** Descobre quantos bits o sinal realmente usa, em vez de confiar no que o arquivo declara. */
    private fun measureResolution(count: Int) {
        if (signalBits >= 25) return
        for (i in 0 until minOf(count, 256)) {
            val value = samples[i]
            val bits = when {
                value * 32768f % 1f == 0f -> 16
                value * 8388608f % 1f == 0f -> 24
                else -> 25
            }
            if (value != 0f) signalBits = max(signalBits, bits)
        }
    }

    private fun report(presentationTimeUs: Long) {
        if (framesSinceReport < sampleRate / 5) return
        framesSinceReport = 0
        val position = super.getCurrentPositionUs(false)
        val bufferEndUs = presentationTimeUs + output.limit() / (4L * channels) * 1_000_000L / sampleRate
        measurements = SinkMeasurements(
            inputEncoding = inputEncoding,
            sampleRateHz = sampleRate,
            channels = channels,
            signalBits = signalBits,
            untouched = equalizer.isTransparent,
            peak = peak,
            overs = overs,
            cpuPercent = processingNs / 1e9 / (processedFrames.toDouble() / sampleRate) * 100,
            changeDelayMs = if (position == AudioSink.CURRENT_POSITION_NOT_SET) null
            else ((bufferEndUs - position) / 1000).toInt(),
        )
        peak = 0f
    }

    private fun clearMeasurements() {
        signalBits = 0
        peak = 0f
        overs = 0
        processingNs = 0
        processedFrames = 0
        framesSinceReport = 0
        measurements = SinkMeasurements(inputEncoding, sampleRate, channels)
    }

    private fun Format.asFloat() = buildUpon().setPcmEncoding(C.ENCODING_PCM_FLOAT).build()

    private companion object {
        val EMPTY: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    }
}

/** O que foi medido no som que passou pelo equalizador. */
data class SinkMeasurements(
    val inputEncoding: Int = Format.NO_VALUE,
    val sampleRateHz: Int = 0,
    val channels: Int = 0,
    /** 16, 24, ou 25 para "mais fino que 24 bits", comum em MP3 e AAC. 0 enquanto só há silêncio. */
    val signalBits: Int = 0,
    val untouched: Boolean = true,
    val peak: Float = 0f,
    val overs: Long = 0,
    val cpuPercent: Double = 0.0,
    /** Tempo até uma mudança no equalizador chegar à saída. */
    val changeDelayMs: Int? = null,
)
