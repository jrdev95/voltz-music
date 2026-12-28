package player.lab.soloist

import android.content.Context
import android.os.Build
import android.util.Base64
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.zip.GZIPInputStream

/** Arquivos usados pelo Soloist. O executável vem sempre do endereço oficial, nunca dentro do app. */
internal class SoloistFiles(private val context: Context) {
    private val abi = Build.SUPPORTED_ABIS.first { it == "arm64-v8a" || it == "x86_64" }
    val bridge = File(context.filesDir, "ponte")
    val data = File(context.filesDir, "dados").apply { mkdirs() }
    val cache = File(context.cacheDir, "soloist").apply { mkdirs() }
    val executable = File(context.filesDir, "soloist")
    val certificates = File(context.filesDir, "certificados.pem")
    val loader = File(context.applicationInfo.nativeLibraryDir, "libcarregador.so")

    val isInstalled get() = executable.exists()
    val downloadUrl = "https://soloist-builds.spotifycdn.com/soloist_release_${if (abi == "arm64-v8a") "arm64" else "x86_64"}.tar.gz"

    /** Copia a ponte para fora do APK e reúne os certificados do Android em um arquivo só. */
    fun prepare() {
        bridge.mkdirs()
        val names = context.assets.list("ponte/$abi").orEmpty()
        if (names.isEmpty()) throw IOException("O app foi compilado sem a ponte")
        for (name in names) {
            val target = File(bridge, name)
            target.delete()
            context.assets.open("ponte/$abi/$name").use { input -> target.outputStream().use(input::copyTo) }
            target.setReadOnly()
        }
        val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        certificates.bufferedWriter().use { out ->
            for (alias in store.aliases()) {
                if (!alias.startsWith("system:")) continue
                val certificate = store.getCertificate(alias) as X509Certificate
                out.write("-----BEGIN CERTIFICATE-----\n")
                out.write(Base64.encodeToString(certificate.encoded, Base64.DEFAULT))
                out.write("-----END CERTIFICATE-----\n")
            }
        }
    }

    fun download(onProgress: (Int) -> Unit) {
        val connection = URL(downloadUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        try {
            if (connection.responseCode != 200) throw IOException("O Spotify respondeu ${connection.responseCode}")
            val total = connection.contentLengthLong
            val counted = object : java.io.FilterInputStream(connection.inputStream) {
                var read = 0L
                override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also {
                    if (it > 0) {
                        read += it
                        if (total > 0) onProgress((read * 100 / total).toInt())
                    }
                }
            }
            val partial = File(context.filesDir, "soloist.parcial")
            GZIPInputStream(counted, 65536).use { extract(it, partial) }
            executable.delete()
            if (!partial.renameTo(executable)) throw IOException("Não foi possível guardar o Soloist")
            executable.setReadOnly()
        } finally {
            connection.disconnect()
        }
    }

    /** Leitor de tar que extrai só o arquivo "soloist", sem seguir caminhos vindos do pacote. */
    private fun extract(tar: InputStream, target: File) {
        val header = ByteArray(512)
        while (readBlock(tar, header) && header[0] != 0.toByte()) {
            val name = String(header, 0, 100).substringBefore('\u0000')
            val size = String(header, 124, 12).trim('\u0000', ' ').toLong(8)
            var left = size
            val buffer = ByteArray(65536)
            val out = if (name.substringAfterLast('/') == "soloist") target.outputStream() else null
            out.use {
                while (left > 0) {
                    val n = tar.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (n < 0) throw IOException("O download terminou antes da hora")
                    out?.write(buffer, 0, n)
                    left -= n
                }
            }
            if (out != null) return
            var padding = (512 - size % 512) % 512
            while (padding > 0) padding -= tar.read(buffer, 0, padding.toInt()).also { if (it < 0) throw IOException("Pacote incompleto") }
        }
        throw IOException("O pacote não contém o Soloist")
    }

    private fun readBlock(input: InputStream, block: ByteArray): Boolean {
        var at = 0
        while (at < block.size) {
            val n = input.read(block, at, block.size - at)
            if (n < 0) return false
            at += n
        }
        return true
    }
}
