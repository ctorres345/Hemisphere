package io.github.ctorres345.hemisphere.core.ftp.engine

import org.apache.ftpserver.DataConnectionConfiguration
import org.apache.ftpserver.FtpServerConfigurationException
import org.apache.ftpserver.impl.DefaultFtpHandler
import org.apache.ftpserver.impl.FtpIoSession
import org.apache.ftpserver.impl.FtpServerContext
import org.apache.ftpserver.ipfilter.MinaSessionFilter
import org.apache.ftpserver.ipfilter.SessionFilter
import org.apache.ftpserver.listener.nio.AbstractListener
import org.apache.ftpserver.listener.nio.FtpHandlerAdapter
import org.apache.ftpserver.listener.nio.FtpServerProtocolCodecFactory
import org.apache.mina.core.session.IdleStatus
import org.apache.mina.filter.codec.ProtocolCodecFilter
import org.apache.mina.filter.executor.ExecutorFilter
import org.apache.mina.transport.socket.SocketAcceptor
import org.apache.mina.transport.socket.nio.NioSocketAcceptor
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ProtocolFamily
import java.nio.channels.DatagramChannel
import java.nio.channels.Pipe
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.channels.spi.AbstractSelector
import java.nio.channels.spi.SelectorProvider

/**
 * Listens as FtpServer's own `NioListener` does, but can always stop. When Wi-Fi goes, older Android versions destroy
 * the listening socket (seen on 10). MINA then fails to accept again and again, never gets to the request to stop, and
 * the other one waits for it for good. So [stop] closes the socket itself first, which ends those failures.
 */
internal class SocketListener(
    private val address: InetSocketAddress,
    idleSeconds: Int,
    data: DataConnectionConfiguration,
    admit: SessionFilter,
) : AbstractListener(address.hostString, address.port, false, null, data, idleSeconds, admit) {
    private var sockets: ServerSockets? = null
    private var acceptor: SocketAcceptor? = null
    private var context: FtpServerContext? = null

    @Synchronized
    override fun start(context: FtpServerContext) {
        check(isStopped) { "already started" }
        val opened = ServerSockets()
        val new = NioSocketAcceptor(THREADS, opened)
        sockets = opened
        acceptor = new
        this.context = context
        var isOpen = false
        try {
            new.isReuseAddress = true
            new.sessionConfig.readBufferSize = COMMAND_BYTES
            // MINA reads more at once from a client that sends much, up to 64 KB of commands.
            new.sessionConfig.maxReadBufferSize = COMMAND_BYTES
            new.sessionConfig.setIdleTime(IdleStatus.BOTH_IDLE, idleTimeout)
            new.filterChain.addLast(SESSION_FILTER, MinaSessionFilter(sessionFilter))
            new.filterChain.addLast(THREADS_FILTER, ExecutorFilter(context.threadPoolExecutor))
            new.filterChain.addLast("codec", ProtocolCodecFilter(FtpServerProtocolCodecFactory()))
            val handler = DefaultFtpHandler()
            handler.init(context, this)
            new.handler = FtpHandlerAdapter(context, handler)
            new.bind(address)
            port = new.localAddress.port
            isOpen = true
        } catch (e: IOException) {
            throw FtpServerConfigurationException("cannot listen on $address", e)
        } finally {
            if (!isOpen) stop()
        }
    }

    @Synchronized
    override fun stop() {
        sockets?.close()
        acceptor?.run {
            unbind()
            dispose()
        }
        sockets = null
        acceptor = null
        context = null
    }

    override fun isStopped(): Boolean = acceptor == null

    override fun isSuspended(): Boolean = false

    // FtpServer calls these only for an app that asks it to pause, which this one never does.
    override fun suspend(): Unit = throw UnsupportedOperationException()

    override fun resume(): Unit = throw UnsupportedOperationException()

    @Synchronized
    override fun getActiveSessions(): Set<FtpIoSession> =
        acceptor
            ?.managedSessions
            ?.values
            .orEmpty()
            .mapTo(mutableSetOf()) { FtpIoSession(it, context) }

    companion object {
        /** Where a filter for one connection goes: before its commands are handed to other threads. */
        const val SESSION_FILTER = "sessionFilter"

        /** The filter that hands commands to other threads. */
        const val THREADS_FILTER = "threadPool"
        private const val THREADS = 2
        private const val COMMAND_BYTES = 2_048
    }
}

/** The system's sockets, and a hold on those that listen. */
private class ServerSockets(
    private val system: SelectorProvider = provider(),
) : SelectorProvider() {
    private val listening = mutableListOf<ServerSocketChannel>()

    override fun openServerSocketChannel(): ServerSocketChannel =
        system.openServerSocketChannel().also { synchronized(listening) { listening += it } }

    fun close() = synchronized(listening) { listening.forEach { it.close() } }

    override fun openDatagramChannel(): DatagramChannel = system.openDatagramChannel()

    override fun openDatagramChannel(family: ProtocolFamily): DatagramChannel = system.openDatagramChannel(family)

    override fun openPipe(): Pipe = system.openPipe()

    override fun openSelector(): AbstractSelector = system.openSelector()

    override fun openSocketChannel(): SocketChannel = system.openSocketChannel()
}
