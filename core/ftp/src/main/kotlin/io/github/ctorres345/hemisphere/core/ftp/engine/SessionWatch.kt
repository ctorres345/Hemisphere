package io.github.ctorres345.hemisphere.core.ftp.engine

import org.apache.ftpserver.impl.FtpIoSession
import org.apache.mina.core.buffer.IoBuffer
import org.apache.mina.core.filterchain.IoFilter
import org.apache.mina.core.filterchain.IoFilterAdapter
import org.apache.mina.core.session.IdleStatus
import org.apache.mina.core.session.IoSession
import org.apache.mina.core.write.WriteRequest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Sees what a client does while one of its commands still runs. FtpServer runs a client's commands one after the
 * other, so an `ABOR`, or the news that the client is gone, would wait for the transfer that it should end.
 *
 * It also hangs up on a client that costs too much: one that is not logged in at [loginUntil] (a [System.nanoTime]),
 * and one that sends commands faster than they run, or does not read the replies. FtpServer keeps all of those in
 * memory.
 */
internal class SessionWatch(
    private val ports: DataPorts,
    private val loginUntil: Long,
) : IoFilterAdapter() {
    /** The client asked to stop the transfer. [StoreCommand] reads it. The end of that or of `ABOR` clears it. */
    @Volatile var isAborted = false

    private val lines = CommandLines()

    /** The memory that commands take which have not run yet. */
    private val waitingBytes = AtomicInteger()

    override fun messageReceived(
        nextFilter: IoFilter.NextFilter,
        session: IoSession,
        message: Any,
    ) {
        val commands = lines.read(message as IoBuffer)
        // Without a data connection there is nothing to stop, and no transfer to end the flag.
        if (lines.takeAbort() && ports.isInUse) {
            isAborted = true
            ports.closeDataConnection()
        }
        val isTooLate = System.nanoTime() - loginUntil > 0 && !FtpIoSession(session, null).isLoggedIn
        if (isTooLate || waitingBytes.addAndGet(commands.cost()) > MAX_WAITING_BYTES) {
            hangUp(session)
        } else {
            nextFilter.messageReceived(session, commands)
        }
    }

    override fun filterWrite(
        nextFilter: IoFilter.NextFilter,
        session: IoSession,
        writeRequest: WriteRequest,
    ) {
        if (session.scheduledWriteMessages > MAX_UNREAD_REPLIES) hangUp(session)
        nextFilter.filterWrite(session, writeRequest)
    }

    override fun sessionIdle(
        nextFilter: IoFilter.NextFilter,
        session: IoSession,
        status: IdleStatus,
    ) {
        // FtpServer would first wait until the client has read every reply.
        hangUp(session)
    }

    private fun hangUp(session: IoSession) {
        ports.close()
        session.closeNow()
    }

    /** Comes after the filter that hands the commands to other threads, so it knows when they have run. */
    private inner class Done : IoFilterAdapter() {
        override fun messageReceived(
            nextFilter: IoFilter.NextFilter,
            session: IoSession,
            message: Any,
        ) {
            val cost = (message as IoBuffer).cost()
            nextFilter.messageReceived(session, message)
            waitingBytes.addAndGet(-cost)
        }
    }

    companion object {
        private const val NAME = "hemisphere.watch"

        /** About 500 short commands: room for a client that sends `NOOP` all through a long transfer. */
        private const val MAX_WAITING_BYTES = 128 * 1024

        /** What a command takes in memory besides its own bytes. */
        private const val OVERHEAD_BYTES = 256
        private const val MAX_UNREAD_REPLIES = 500

        private fun IoBuffer.cost(): Int = remaining() + OVERHEAD_BYTES

        /** The attribute FtpServer looks in for a client's data connection. It makes its own when that is empty. */
        private const val DATA_CONNECTION = FtpIoSession.ATTRIBUTE_PREFIX + "data-connection"

        /** Call it when the client connects. It has [loginSeconds] to log in. */
        fun install(
            session: IoSession,
            ports: DataPorts,
            loginSeconds: Int,
        ) {
            val watch = SessionWatch(ports, System.nanoTime() + TimeUnit.SECONDS.toNanos(loginSeconds.toLong()))
            session.setAttribute(DATA_CONNECTION, ports)
            session.filterChain.addAfter(SocketListener.SESSION_FILTER, NAME, watch)
            session.filterChain.addAfter(SocketListener.THREADS_FILTER, "$NAME.done", watch.Done())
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
