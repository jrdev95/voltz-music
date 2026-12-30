package player.platform.spotify

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import android.os.SystemClock
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** Recebe o som que o motor do Spotify envia e o toca. O protocolo está em nativo/ponte.h. */
internal class AudioBridge(private val log: (String) -> Unit) {
    val socketName = "player.spotify.audio.${Process.myPid()}.${bridges.incrementAndGet()}"

    @Volatile
    var description: String? = null
        private set

    /** Segundos de som realmente tocados desde o começo. */
    @Volatile
    var playedSeconds = 0.0
        private set

    @Volatile
    var underruns = 0
        private set

    /** Quanto som saiu para cada segundo real, nos últimos segundos tocando. O certo é 100%. */
    @Volatile
    var pacePercent: Int? = null
        private set

    private val server = LocalServerSocket(socketName)

    private val accepting by lazy { thread(name = "ponte-som", isDaemon = true, block = ::accept) }

    /** Pode ser chamado mais de uma vez: os dois motores usam a mesma ponte. */
    fun start() { accepting }

    private fun accept() {
        while (true) {
            val socket = try { server.accept() } catch (_: IOException) { break }
            // Nomes abstratos são visíveis a outros apps: só o próprio app pode entrar.
            if (socket.peerCredentials.uid != Process.myUid()) { socket.close(); continue }
            thread(name = "som-spotify", isDaemon = true) { play(socket) }
        }
    }

    private fun play(socket: LocalSocket) {
        pacePercent = null
        var track: AudioTrack? = null
        var frameBytes = 0
        var pending: ByteBuffer? = null
        var rate = 0
        var discardedBytes = 0L
        var writtenSinceFlush = 0L
        var paceStart = 0L
        var pacePlayed = 0.0
        val header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        val report = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val input = DataInputStream(socket.inputStream)
            val output = socket.outputStream
            fun head() = (track?.playbackHeadPosition ?: 0).toLong() and 0xFFFFFFFFL
            // Em pausa a escrita não bloqueia: o que sobrar espera a retomada.
            fun writePending() {
                val data = pending ?: return
                val output = track ?: return
                while (data.hasRemaining()) {
                    val n = output.write(data, data.remaining(), AudioTrack.WRITE_BLOCKING)
                    if (n < 0) throw IOException("AudioTrack $n")
                    if (n == 0) {
                        if (output.playState != AudioTrack.PLAYSTATE_PLAYING) return
                        Thread.sleep(5)
                    }
                }
                pending = null
            }
            fun sendPosition() {
                val played = discardedBytes + head() * frameBytes
                playedSeconds = played.toDouble() / frameBytes / rate
                underruns = track?.underrunCount ?: 0
                val now = SystemClock.elapsedRealtime()
                if (track?.playState != AudioTrack.PLAYSTATE_PLAYING) paceStart = 0
                else if (paceStart == 0L) { paceStart = now; pacePlayed = playedSeconds }
                else if (now - paceStart >= 5_000) {
                    pacePercent = ((playedSeconds - pacePlayed) * 100_000 / (now - paceStart)).roundToInt()
                    paceStart = now
                    pacePlayed = playedSeconds
                }
                report.clear()
                report.putLong(played)
                report.putLong((track?.bufferSizeInFrames ?: 0).toLong() * frameBytes)
                output.write(report.array())
            }
            while (true) {
                // Sem dados novos, continua informando a posição para a ponte saber quando o som acabou.
                while (input.available() == 0) {
                    if (track != null) sendPosition()
                    // Pausado, nada muda até a próxima mensagem: não há por que acordar o processador 100 vezes por segundo.
                    Thread.sleep(if (track?.playState == AudioTrack.PLAYSTATE_PLAYING) 10 else 60)
                }
                input.readFully(header.array())
                header.clear()
                val type = header.getInt()
                val body = ByteArray(header.getInt())
                input.readFully(body)
                val values = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
                when (type) {
                    FORMAT -> {
                        val encoding = encodingOf(values.getInt())
                        rate = values.getInt()
                        val channels = values.getInt()
                        frameBytes = channels * bytesOf(encoding)
                        track = createTrack(encoding, rate, channels).also { it.play() }
                        description = "${nameOf(encoding)}, $rate Hz, $channels canais"
                        log("som: $description")
                    }
                    DATA -> {
                        writtenSinceFlush += body.size
                        pending = values
                        writePending()
                        sendPosition()
                    }
                    PAUSE -> track?.pause()
                    RESUME -> {
                        track?.play()
                        writePending()
                    }
                    FLUSH -> track?.let {
                        val playing = it.playState == AudioTrack.PLAYSTATE_PLAYING
                        it.pause()
                        it.flush()
                        pending = null
                        paceStart = 0
                        discardedBytes += writtenSinceFlush
                        writtenSinceFlush = 0
                        if (playing) it.play()
                    }
                    VOLUME -> track?.setVolume(values.getFloat().coerceIn(0f, 1f))
                }
            }
        } catch (_: EOFException) {
        } catch (e: IOException) {
            log("som encerrado: ${e.message}")
        } finally {
            description = null
            track?.release()
            socket.close()
        }
    }

    private fun createTrack(encoding: Int, rate: Int, channels: Int): AudioTrack {
        val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val target = rate * channels * bytesOf(encoding) / 5
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(AudioFormat.Builder().setEncoding(encoding).setSampleRate(rate).setChannelMask(mask).build())
            .setBufferSizeInBytes(maxOf(target, AudioTrack.getMinBufferSize(rate, mask, encoding)))
            .build()
    }

    // Números de formato definidos pelo PulseAudio (pa_sample_format_t).
    private fun encodingOf(pulse: Int) = when (pulse) {
        3 -> AudioFormat.ENCODING_PCM_16BIT
        5 -> AudioFormat.ENCODING_PCM_FLOAT
        7 -> if (android.os.Build.VERSION.SDK_INT >= 31) AudioFormat.ENCODING_PCM_32BIT else throw IOException("32 bits exige Android 12")
        9 -> if (android.os.Build.VERSION.SDK_INT >= 31) AudioFormat.ENCODING_PCM_24BIT_PACKED else throw IOException("24 bits exige Android 12")
        else -> throw IOException("formato $pulse ainda não suportado pela ponte")
    }

    private fun bytesOf(encoding: Int) = when (encoding) {
        AudioFormat.ENCODING_PCM_16BIT -> 2
        AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
        else -> 3
    }

    private fun nameOf(encoding: Int) = when (encoding) {
        AudioFormat.ENCODING_PCM_16BIT -> "16 bits"
        AudioFormat.ENCODING_PCM_FLOAT -> "float 32 bits"
        AudioFormat.ENCODING_PCM_32BIT -> "32 bits"
        else -> "24 bits"
    }

    private companion object {
        val bridges = AtomicInteger()
        const val FORMAT = 1
        const val DATA = 2
        const val PAUSE = 3
        const val RESUME = 4
        const val FLUSH = 5
        const val VOLUME = 6
    }
}
