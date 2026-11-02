package dev.johann.injector.core.transport

import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/** ELM327-emulator or a Wi-Fi adapter (both default to port 35000). */
class TcpTransport(
    private val host: String,
    private val port: Int = DEFAULT_PORT,
    private val connectTimeoutMillis: Int = 5_000,
) : StreamTransport() {
    private var socket: Socket? = null

    override val description = "TCP $host:$port"

    override fun connectStreams(): Pair<InputStream, OutputStream> {
        val s = Socket()
        s.tcpNoDelay = true
        s.connect(InetSocketAddress(host, port), connectTimeoutMillis)
        socket = s
        return s.getInputStream() to s.getOutputStream()
    }

    override fun disconnect() {
        socket?.close()
        socket = null
    }

    companion object {
        const val DEFAULT_PORT = 35000
    }
}
