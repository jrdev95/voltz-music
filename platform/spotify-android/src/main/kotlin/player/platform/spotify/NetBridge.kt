package player.platform.spotify

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import java.io.IOException
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Responde às perguntas de rede que um programa Linux não consegue fazer sozinho no Android. */
internal class NetBridge {
    val socketName = "player.soloist.rede.${Process.myPid()}"
    private val server = LocalServerSocket(socketName)
    private val workers = Executors.newCachedThreadPool()

    fun start() = thread(name = "ponte-rede", isDaemon = true) {
        while (true) {
            val socket = try { server.accept() } catch (_: IOException) { break }
            if (socket.peerCredentials.uid != Process.myUid()) { socket.close(); continue }
            workers.execute { answer(socket) }
        }
    }

    private fun answer(socket: LocalSocket) = socket.use {
        try {
            val line = it.inputStream.bufferedReader().readLine() ?: return@use
            val reply = when (line.take(2)) {
                "R " -> resolve(line.drop(2))
                "I " -> interfaces()
                else -> ""
            }
            it.outputStream.write(reply.toByteArray())
        } catch (_: IOException) {
        }
    }

    private fun resolve(host: String) = try {
        InetAddress.getAllByName(host).joinToString("\n") { it.hostAddress!!.substringBefore('%') }
    } catch (_: IOException) {
        ""
    }

    private fun interfaces(): String = NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp }.flatMap { network ->
        network.interfaceAddresses.map { address ->
            var flags = UP or RUNNING
            if (network.isLoopback) flags = flags or LOOPBACK
            if (network.isPointToPoint) flags = flags or POINT_TO_POINT
            if (network.supportsMulticast()) flags = flags or MULTICAST
            if (address.broadcast != null) flags = flags or BROADCAST
            "${network.name} ${network.index} $flags ${address.networkPrefixLength} ${address.address.hostAddress!!.substringBefore('%')}"
        }
    }.joinToString("\n")

    private companion object {
        const val UP = 0x1
        const val BROADCAST = 0x2
        const val LOOPBACK = 0x8
        const val POINT_TO_POINT = 0x10
        const val RUNNING = 0x40
        const val MULTICAST = 0x1000
    }
}
