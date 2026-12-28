package player.platform.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import player.core.dsp.EqualizerSettings
import player.core.dsp.GraphicEqualizer
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Toca um FLAC 24/96 de verdade e guarda o que chega à saída do Media3, depois do equalizador. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class HighResolutionPathTest {
    private val expected = InstrumentationRegistry.getInstrumentation().context.assets
        .open("sinal_24_96.pcm").use { it.readBytes() }
        .let { bytes -> FloatArray(bytes.size / 3).also { PcmToFloat.convert(ByteBuffer.wrap(bytes), C.ENCODING_PCM_24BIT, it, it.size) } }

    @Test
    fun disabledEqualizerDeliversEvery24BitSampleUntouched() {
        val capture = play(EqualizerSettings(enabled = false))
        assertEquals(C.ENCODING_PCM_FLOAT, capture.encoding)
        assertEquals(96_000, capture.sampleRate)
        val received = capture.samples()
        assertEquals(expected.size, received.size)
        val different = expected.indices.count { expected[it] != received[it] }
        assertEquals("amostras diferentes", 0, different)
        assertTrue("o sinal precisa ter conteúdo abaixo de 16 bits", received.any { it * 32768f % 1f != 0f })
    }

    @Test
    fun enabledEqualizerChangesTheSignal() {
        val received = play(EqualizerSettings(enabled = true).withGain(5, -12.0)).samples()
        assertEquals(expected.size, received.size)
        assertNotEquals(expected.toList(), received.toList())
    }

    /** As duas partes são o mesmo sinal cortado no meio: na emenda não pode faltar nem sobrar amostra. */
    @Test
    fun consecutiveTracksJoinWithoutGap() {
        val capture = play(EqualizerSettings(enabled = false), "parte_1.flac", "parte_2.flac")
        val received = capture.samples()
        assertEquals(expected.size, received.size)
        assertEquals("amostras diferentes", 0, expected.indices.count { expected[it] != received[it] })
        assertEquals("a saída não pode ser esvaziada entre as faixas", 0, capture.flushesAfterStart)
    }

    private fun play(settings: EqualizerSettings, vararg files: String = arrayOf("sinal_24_96.flac")): CapturingSink {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val done = CountDownLatch(1)
        var failure: PlaybackException? = null
        lateinit var capture: CapturingSink
        lateinit var player: ExoPlayer
        val main = Handler(Looper.getMainLooper())
        main.post {
            val renderers = object : DefaultRenderersFactory(context) {
                override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink {
                    capture = CapturingSink(AudioEngine.floatSink(context))
                    return EqualizingAudioSink(capture, GraphicEqualizer().also { it.settings = settings })
                }
            }
            player = ExoPlayer.Builder(context, renderers).build()
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) done.countDown() }
                override fun onPlayerError(error: PlaybackException) { failure = error; done.countDown() }
            })
            player.setMediaItems(files.map { MediaItem.fromUri("asset:///$it") })
            player.prepare()
            player.play()
        }
        val finished = done.await(20, TimeUnit.SECONDS)
        capture.finished = true
        main.post { player.release() }
        assertNull(failure)
        assertTrue("não terminou", finished)
        return capture
    }

    private class CapturingSink(sink: AudioSink) : ForwardingAudioSink(sink) {
        private val bytes = ByteArrayOutputStream()
        var encoding = 0
        var sampleRate = 0
        var flushesAfterStart = 0
        @Volatile var finished = false

        override fun flush() {
            if (bytes.size() > 0 && !finished) flushesAfterStart++
            super.flush()
        }

        override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
            encoding = audioSinkConfig.format.pcmEncoding
            sampleRate = audioSinkConfig.format.sampleRate
            super.configure(audioSinkConfig)
        }

        override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
            val before = buffer.position()
            val handled = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            val copy = buffer.duplicate().apply { limit(buffer.position()); position(before) }
            bytes.write(ByteArray(copy.remaining()).also(copy::get))
            return handled
        }

        fun samples(): FloatArray {
            val floats = ByteBuffer.wrap(bytes.toByteArray()).order(ByteOrder.nativeOrder()).asFloatBuffer()
            return FloatArray(floats.remaining()).also(floats::get)
        }
    }
}
