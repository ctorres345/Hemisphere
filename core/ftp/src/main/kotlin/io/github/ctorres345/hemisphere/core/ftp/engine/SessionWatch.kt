package io.github.ctorres345.hemisphere.core.ftp.engine

import org.apache.ftpserver.impl.FtpIoSession
import org.apache.mina.core.buffer.IoBuffer
import org.apache.mina.core.filterchain.IoFilter
import org.apache.mina.core.filterchain.IoFilterAdapter
import org.apache.mina.core.session.IdleStatus
import org.apache.mina.core.session.IoSession

/**
 * Sees what a client does while one of its commands still runs. FtpServer runs a client's commands one after the
 * other, so an `ABOR`, or the news that the client is gone, would wait for the transfer that it should end.
 */
internal class SessionWatch(
    private val ports: DataPorts,
) : IoFilterAdapter() {
    /** The client asked to stop the transfer. [StoreCommand] reads it. The end of that or of `ABOR` clears it. */
    @Volatile var isAborted = false

    private val lines = CommandLines()

    override fun messageReceived(
        nextFilter: IoFilter.NextFilter,
        session: IoSession,
        message: Any,
    ) {
        val passed =
            if (message is IoBuffer) {
                val commands = lines.read(message)
                // Without a data connection there is nothing to stop, and no transfer to end the flag.
                if (lines.takeAbort() && ports.isInUse) {
                    isAborted = true
                    ports.closeDataConnection()
                }
                commands
            } else {
                message
            }
        nextFilter.messageReceived(session, passed)
    }

    override fun sessionIdle(
        nextFilter: IoFilter.NextFilter,
        session: IoSession,
        status: IdleStatus,
    ) {
        ports.close()
        nextFilter.sessionIdle(session, status)
    }

    companion object {
        private const val NAME = "hemisphere.watch"

        /** The attribute FtpServer looks in for a client's data connection. It makes its own when that is empty. */
        private const val DATA_CONNECTION = FtpIoSession.ATTRIBUTE_PREFIX + "data-connection"

        /** Call it when the client connects, before the filter that hands its commands to other threads. */
        fun install(
            session: IoSession,
            ports: DataPorts,
        ) {
            session.setAttribute(DATA_CONNECTION, ports)
            session.filterChain.addAfter(SocketListener.SESSION_FILTER, NAME, SessionWatch(ports))
        }

        fun of(session: IoSession): SessionWatch = session.filterChain.get(NAME) as SessionWatch
    }
}

/**
 * Looks for `ABOR` in what one client sends, which can be cut anywhere. A client may put the Telnet signals "interrupt"
 * and "synch" in front of it: bytes that start no command, and that FtpServer cannot read. They are left out there.
 * Every other byte is passed on as it came.
 */
internal class CommandLines {
    /** The line that has not ended yet, as far as it matters here. */
    private val line = StringBuilder()
    private var hasAbort = false

    fun read(bytes: IoBuffer): IoBuffer {
        val passed = IoBuffer.allocate(bytes.remaining())
        while (bytes.hasRemaining()) {
            val byte = bytes.get()
            if (line.isNotEmpty() || !byte.isSignal()) {
                passed.put(byte)
                add(byte.toInt().toChar())
            }
        }
        return passed.flip()
    }

    private fun add(char: Char) {
        if (char == '\n') {
            if (line.trimEnd().toString().equals("ABOR", ignoreCase = true)) hasAbort = true
            line.clear()
        } else if (line.length < ENOUGH) {
            line.append(char)
        }
    }

    /** Whether an `ABOR` came since the last call. */
    fun takeAbort(): Boolean = hasAbort.also { hasAbort = false }

    private fun Byte.isSignal(): Boolean = toInt() and BYTE >= FIRST_SIGNAL

    private companion object {
        /** `ABOR` with spaces after it, and too long for that when it is another command. */
        const val ENOUGH = 32
        const val BYTE = 0xFF
        const val FIRST_SIGNAL = 0xF0
    }
}
