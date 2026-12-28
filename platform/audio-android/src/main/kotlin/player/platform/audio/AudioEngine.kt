package player.platform.audio

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import player.core.dsp.EqualizerSettings
import player.core.dsp.GraphicEqualizer

/** ExoPlayer com o nosso equalizador na saída, e as medições do que ele toca. Usar só na thread principal. */
@OptIn(androidx.media3.common.util.UnstableApi::class, androidx.media3.common.util.ExperimentalApi::class)
class AudioEngine(context: Context) {
    private val equalizer = GraphicEqualizer()
    private lateinit var sink: EqualizingAudioSink

    private var decoderName: String? = null
    private var sourceFormat: Format? = null
    private var output: AudioSink.AudioTrackConfig? = null
    private var faults = 0
    private var error: String? = null

    internal val player: ExoPlayer = ExoPlayer.Builder(context, renderers(context))
        .setAudioAttributes(MUSIC, true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        // Acorda quando metade da reserva de som foi usada, e não a cada 10 ms. Sem isso, o app gasta 65% mais.
        .experimentalSetDynamicSchedulingEnabled(true)
        .build()

    internal val screenOffMeter = ScreenOffMeter(context, { faults }) {
        player.playWhenReady && player.playbackState == Player.STATE_READY &&
            player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
    }

    init {
        player.addAnalyticsListener(Monitor())
        screenOffMeter.register()
    }

    var equalizerSettings: EqualizerSettings
        get() = equalizer.settings
        set(value) { equalizer.settings = value }

    fun resetScreenOffMeter() = screenOffMeter.restart()

    fun snapshot() = AudioSnapshot(
        sourceMimeType = sourceFormat?.sampleMimeType,
        sourceSampleRateHz = sourceFormat?.sampleRate?.takeIf { it > 0 },
        sourceEncoding = sourceFormat?.pcmEncoding ?: Format.NO_VALUE,
        decoderName = decoderName,
        sink = sink.measurements,
        outputEncoding = output?.encoding ?: Format.NO_VALUE,
        outputSampleRateHz = output?.sampleRate,
        faults = faults,
        error = error,
        screenOff = screenOffMeter.result,
        diary = screenOffMeter.diary,
    )

    private fun renderers(context: Context) = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioOutputPlaybackParams: Boolean,
        ): AudioSink = EqualizingAudioSink(floatSink(context), equalizer).also { sink = it }
    }

    private inner class Monitor : AnalyticsListener {
        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) { this@AudioEngine.decoderName = decoderName }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
        ) { sourceFormat = format }

        override fun onAudioTrackInitialized(
            eventTime: AnalyticsListener.EventTime,
            audioTrackConfig: AudioSink.AudioTrackConfig,
        ) { output = audioTrackConfig }

        override fun onAudioUnderrun(
            eventTime: AnalyticsListener.EventTime,
            bufferSize: Int,
            bufferSizeMs: Long,
            elapsedSinceLastFeedMs: Long,
        ) { faults++ }

        override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) {
            faults++
            error = audioSinkError.message
        }

        override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
            this@AudioEngine.error = "${error.errorCodeName}: ${error.cause?.message ?: error.message}"
            screenOffMeter.playbackChanged("erro: ${error.errorCodeName}")
        }

        override fun onPlayWhenReadyChanged(eventTime: AnalyticsListener.EventTime, playWhenReady: Boolean, reason: Int) {
            val cause = when (reason) {
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "outro app tomou o som"
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "fone desconectado"
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> "pedido no app ou nos controles"
                else -> "motivo $reason"
            }
            screenOffMeter.playbackChanged("${if (playWhenReady) "tocando" else "parado"}, $cause")
        }

        override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) =
            screenOffMeter.playbackChanged()

        override fun onPlaybackSuppressionReasonChanged(eventTime: AnalyticsListener.EventTime, reason: Int) =
            screenOffMeter.playbackChanged(if (reason == 0) "som liberado" else "som bloqueado, motivo $reason")
    }

    companion object {
        private const val BUFFER_US = 250_000

        private val MUSIC = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        /** Saída do Media3 em float. A reserva menor que o padrão (500 ms) deixa o equalizador mais imediato. */
        internal fun floatSink(context: Context): DefaultAudioSink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(true)
            .setAudioOutputProvider(
                AudioTrackAudioOutputProvider.Builder(context)
                    .setAudioTrackBufferSizeProvider(
                        DefaultAudioTrackBufferSizeProvider.Builder()
                            .setTargetPcmBufferDurationUs(BUFFER_US)
                            .build(),
                    )
                    .build(),
            )
            .build()
    }
}

data class AudioSnapshot(
    val sourceMimeType: String?,
    val sourceSampleRateHz: Int?,
    val sourceEncoding: Int,
    val decoderName: String?,
    val sink: SinkMeasurements,
    val outputEncoding: Int,
    val outputSampleRateHz: Int?,
    val faults: Int,
    val error: String?,
    val screenOff: ScreenOffResult?,
    val diary: List<String>,
)

/** Nome legível de um formato PCM do Media3. */
@OptIn(UnstableApi::class)
fun pcmName(encoding: Int): String? = when (encoding) {
    C.ENCODING_PCM_8BIT -> "8 bits"
    C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> "16 bits"
    C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "24 bits"
    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> "32 bits"
    C.ENCODING_PCM_FLOAT -> "float 32 bits"
    C.ENCODING_PCM_DOUBLE -> "float 64 bits"
    else -> null
}
