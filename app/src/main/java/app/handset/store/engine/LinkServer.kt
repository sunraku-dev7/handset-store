package app.handset.store.engine

import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Gives a long link a short address on the home network, such as 192.168.1.5:8080, which is easy to type
 * with a TV remote. Whoever opens it is sent on to [target], and nothing else on the phone can be reached.
 */
class LinkServer private constructor(private val socket: ServerSocket, host: String, private val target: String) : AutoCloseable {
    val address = "$host:${socket.localPort}"

    init {
        thread(isDaemon = true, name = "link-server") {
            while (!socket.isClosed) {
                val visitor = runCatching { socket.accept() }.getOrNull() ?: continue
                thread(isDaemon = true) { visitor.use { runCatching { answer(it) } } }
            }
        }
    }

    private fun answer(visitor: Socket) {
        visitor.soTimeout = 5_000
        val request = visitor.getInputStream().bufferedReader()
        // Read to the blank line, or some browsers report a dropped connection.
        var lines = 0
        while (lines++ < 100 && !request.readLine().isNullOrEmpty()) Unit
        visitor.getOutputStream().apply {
            write("HTTP/1.1 302 Found\r\nLocation: $target\r\nCache-Control: no-store\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            flush()
        }
    }

    override fun close() = socket.close()

    companion object {
        /** Null without a home network. [target] has to be a web address on one line. */
        fun open(target: String, host: String? = homeAddress()): LinkServer? {
            if (host == null || !target.startsWith("https://") || target.any { it.isWhitespace() || it.isISOControl() }) return null
            for (port in listOf(8080, 8888, 0)) {
                val socket = ServerSocket()
                try {
                    socket.bind(InetSocketAddress(host, port))
                    return LinkServer(socket, host, target)
                } catch (_: Exception) {
                    socket.close()
                }
            }
            return null
        }

        // Wi-Fi before cable, and never the address a VPN or the mobile network gives.
        private fun homeAddress(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && (it.name.startsWith("wlan") || it.name.startsWith("eth")) }
                .sortedByDescending { it.name.startsWith("wlan") }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()
    }
}
