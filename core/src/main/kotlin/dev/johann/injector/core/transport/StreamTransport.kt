package dev.johann.injector.core.transport

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Base for transports backed by blocking streams. Bluetooth sockets have no read timeout, so a
 * background pump moves bytes into a channel and [read] waits on that channel instead.
 */
abstract class StreamTransport : Transport {
    private var scope: CoroutineScope? = null
    private var output: OutputStream? = null
    private var incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private var pump: Job? = null

    /** Connect and return the socket's streams. Called on [Dispatchers.IO]. */
    protected abstract fun connectStreams(): Pair<InputStream, OutputStream>

    /** Close the underlying socket; this also unblocks the pump's pending read. */
    protected abstract fun disconnect()

    override suspend fun open() {
        val (input, out) = withContext(Dispatchers.IO) { connectStreams() }
        output = out
        incoming = Channel(Channel.UNLIMITED)
        val pumpScope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scope = it }
        pump = pumpScope.launch { pumpFrom(input) }
    }

    private fun pumpFrom(input: InputStream) {
        val buffer = ByteArray(1024)
        try {
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (n > 0) incoming.trySend(buffer.copyOf(n))
            }
            incoming.close(TransportClosedException("$description: connection closed by peer"))
        } catch (e: IOException) {
            incoming.close(TransportClosedException("$description: ${e.message}", e))
        }
    }

    override suspend fun write(data: ByteArray) {
        val out = output ?: throw TransportClosedException("$description: not open")
        try {
            withContext(Dispatchers.IO) {
                out.write(data)
                out.flush()
            }
        } catch (e: IOException) {
            throw TransportClosedException("$description: write failed: ${e.message}", e)
        }
    }

    override suspend fun read(timeoutMillis: Long): ByteArray? =
        try {
            withTimeoutOrNull(timeoutMillis) { incoming.receive() }
        } catch (e: ClosedReceiveChannelException) {
            throw TransportClosedException("$description: closed", e)
        }

    override suspend fun close() {
        output = null
        withContext(Dispatchers.IO) { runCatching { disconnect() } }
        scope?.cancel()
        scope = null
        incoming.close()
    }
}
