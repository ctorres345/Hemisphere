package io.github.ctorres345.hemisphere.core.ftp.engine

import org.apache.ftpserver.DataConnectionException
import org.apache.ftpserver.ftplet.DataConnection
import org.apache.ftpserver.ftplet.FtpSession
import org.apache.ftpserver.impl.ServerDataConnectionFactory
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * The second connection of one client, on which files and listings travel. It is only ever made with [client], the
 * address the client itself is connected from: another device cannot take over a port opened for it, and a client
 * cannot have the server connect elsewhere (an "FTP bounce"). [close] can be called at any time from another
 * thread, and ends a transfer; FtpServer's own waits for it.
 */
internal class DataPorts(
    private val server: InetAddress,
    private val client: InetAddress,
    private val onBytes: (Int) -> Unit,
) : ServerDataConnectionFactory {
    @Volatile private var waiting: ServerSocket? = null

    @Volatile private var target: InetSocketAddress? = null

    @Volatile private var open: Socket? = null

    @Volatile private var isClosedForGood = false

    val isInUse: Boolean get() = waiting != null || target != null || open != null

    /** The client asks to be connected to (`PORT`). FtpServer has checked its address; so does [connect]. */
    override fun initActiveDataConnection(address: InetSocketAddress) {
        closeDataConnection()
        target = address
    }

    /** The client asks for a port to connect to (`PASV`, `EPSV`): a free one, for one connection. */
    override fun initPassiveDataConnection(): InetSocketAddress {
        closeDataConnection()
        return try {
            val socket = ServerSocket(0, 1, server).apply { soTimeout = CONNECT_MS }
            waiting = socket
            endIfClosed()
            InetSocketAddress(server, socket.localPort)
        } catch (e: IOException) {
            throw DataConnectionException("no port", e)
        }
    }

    override fun openConnection(): DataConnection {
        val port = waiting
        val address = target
        val socket =
            when {
                port != null -> accept(port)
                address != null -> connect(address)
                else -> throw IOException("PASV or PORT must come first")
            }
        open = socket
        endIfClosed()
        socket.soTimeout = STALLED_MS
        return SocketData(socket, onBytes)
    }

    /** The client can go, or the server stop, while a port or connection is being made. */
    private fun endIfClosed() {
        if (!isClosedForGood) return
        closeDataConnection()
        throw IOException("the client is gone")
    }

    private fun accept(port: ServerSocket): Socket {
        val end = System.nanoTime() + CONNECT_MS * NANOS_PER_MS
        while (System.nanoTime() < end) {
            val socket = port.accept()
            if (socket.inetAddress == client) return socket
            socket.close()
        }
        throw SocketTimeoutException("the client did not connect")
    }

    private fun connect(address: InetSocketAddress): Socket {
        if (address.address != client) throw IOException("not the client's address")
        val socket = Socket()
        // Held before it connects, so that close() ends that too.
        open = socket
        socket.bind(InetSocketAddress(server, 0))
        socket.connect(address, CONNECT_MS)
        return socket
    }

    override fun closeDataConnection() {
        waiting?.close()
        open?.close()
        waiting = null
        open = null
        target = null
    }

    /** The client is gone, or the server stops. */
    fun close() {
        isClosedForGood = true
        closeDataConnection()
    }

    override fun dispose() = close()

    override fun getInetAddress(): InetAddress? = if (waiting != null) server else target?.address

    override fun getPort(): Int = waiting?.localPort ?: target?.port ?: 0

    /** Nothing asks for it: [accept] and [connect] have their own time limit. */
    override fun isTimeout(currTime: Long): Boolean = false

    // No encryption and no compression: no command turns them on.
    override fun isSecure(): Boolean = false

    override fun setSecure(secure: Boolean) = Unit

    override fun isZipMode(): Boolean = false

    override fun setZipMode(zip: Boolean) = Unit

    override fun setServerControlAddress(serverControlAddress: InetAddress) = Unit

    private companion object {
        const val CONNECT_MS = 30_000

        /** A client that sends nothing for this long in the middle of an upload is gone. */
        const val STALLED_MS = 60_000
        const val NANOS_PER_MS = 1_000_000L
    }
}

/** Copies bytes as they are. FtpServer's own changes line ends in "ASCII" mode, its default, which breaks a ROM. */
internal class SocketData(
    private val socket: Socket,
    private val onBytes: (Int) -> Unit,
) : DataConnection {
    override fun transferFromClient(
        session: FtpSession,
        out: OutputStream,
    ): Long = socket.use { copy(it.getInputStream(), out) }

    override fun transferToClient(
        session: FtpSession,
        input: InputStream,
    ): Long = socket.use { copy(input, it.getOutputStream()) }

    override fun transferToClient(
        session: FtpSession,
        text: String,
    ) {
        transferToClient(session, text.byteInputStream())
    }

    /** Writes all the client sends to [out]. `false` when the connection broke; an error of [out] is thrown. */
    fun receive(out: OutputStream): Boolean =
        socket.use {
            val input = it.getInputStream()
            val buffer = ByteArray(BUFFER_BYTES)
            var count = readOrNull(input, buffer)
            while (count != null && count >= 0) {
                out.write(buffer, 0, count)
                onBytes(count)
                count = readOrNull(input, buffer)
            }
            count != null
        }

    private fun readOrNull(
        input: InputStream,
        buffer: ByteArray,
    ): Int? =
        try {
            input.read(buffer)
        } catch (
            @Suppress("SwallowedException") e: IOException, // the client is gone, or the server stops
        ) {
            null
        }

    private fun copy(
        from: InputStream,
        to: OutputStream,
    ): Long {
        val buffer = ByteArray(BUFFER_BYTES)
        var total = 0L
        while (true) {
            val count = from.read(buffer)
            if (count < 0) return total
            to.write(buffer, 0, count)
            onBytes(count)
            total += count
        }
    }

    private companion object {
        const val BUFFER_BYTES = 64 * 1024
    }
}
