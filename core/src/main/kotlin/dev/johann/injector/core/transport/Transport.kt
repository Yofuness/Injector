package dev.johann.injector.core.transport

import java.io.IOException

/**
 * Byte pipe to an ELM327 adapter. Implementations: Bluetooth SPP (app module), [TcpTransport]
 * (ELM327-emulator, Wi-Fi adapters) and [ReplayTransport] (recorded sessions).
 */
interface Transport {
    val description: String

    suspend fun open()

    suspend fun write(data: ByteArray)

    /** Next chunk of received bytes, or null if nothing arrived within [timeoutMillis]. */
    suspend fun read(timeoutMillis: Long): ByteArray?

    suspend fun close()
}

class TransportClosedException(message: String, cause: Throwable? = null) : IOException(message, cause)
