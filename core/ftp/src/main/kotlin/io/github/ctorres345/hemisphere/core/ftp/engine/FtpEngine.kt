package io.github.ctorres345.hemisphere.core.ftp.engine

import io.github.ctorres345.hemisphere.core.model.FTP_USER_NAME
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.apache.ftpserver.ConnectionConfig
import org.apache.ftpserver.ConnectionConfigFactory
import org.apache.ftpserver.DataConnectionConfigurationFactory
import org.apache.ftpserver.FtpServer
import org.apache.ftpserver.FtpServerConfigurationException
import org.apache.ftpserver.FtpServerFactory
import org.apache.ftpserver.ftplet.DefaultFtplet
import org.apache.ftpserver.ftplet.FtpReply
import org.apache.ftpserver.ftplet.FtpRequest
import org.apache.ftpserver.ftplet.FtpSession
import org.apache.ftpserver.ftplet.Ftplet
import org.apache.ftpserver.ftplet.FtpletResult
import org.apache.ftpserver.impl.FtpIoSession
import org.apache.ftpserver.listener.Listener
import org.apache.mina.core.session.IoSession
import java.io.Closeable
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * One run of Apache FtpServer on [address] alone, with one user and the limits of ADR 0010. [close] ends it: a next
 * run is a new one. Everything blocks.
 */
internal class FtpEngine(
    private val address: InetAddress,
    private val password: String,
    private val share: Share,
    private val limits: Limits = Limits(),
) : Closeable {
    /** Times in seconds, but [loginDelayMs]. */
    data class Limits(
        val connections: Int = 3,
        val loginDelayMs: Int = 2_000,
        val beforeLogin: Int = 30,
        val idle: Int = 300,
    )

    private val ports = ConcurrentHashMap.newKeySet<DataPorts>()
    private val loggedIn = MutableStateFlow<Map<UUID, String>>(emptyMap())
    private var server: FtpServer? = null

    /** The address of each client that is logged in, by connection. */
    val clients: StateFlow<Map<UUID, String>> = loggedIn.asStateFlow()

    /** Listens on [port], or on a free one when another app has it, and returns the one it got. */
    fun open(port: Int): Int =
        try {
            listen(port)
        } catch (
            @Suppress("SwallowedException") e: FtpServerConfigurationException, // the port is taken
        ) {
            listen(ANY_PORT)
        }

    private fun listen(port: Int): Int {
        val listener = listenerOn(port)
        val factory =
            FtpServerFactory().apply {
                addListener("default", listener)
                userManager = SingleUser(FTP_USER_NAME, password, limits.idle)
                fileSystem = SharedFileSystem(share)
                commandFactory = commandFactory()
                messageResource = Messages(messageResource)
                connectionConfig = connections()
                // FtpServer empties it at its end.
                ftplets = mutableMapOf<String, Ftplet>("clients" to clientList())
            }
        server = factory.createServer().also { it.start() }
        return listener.port
    }

    private fun listenerOn(port: Int): Listener {
        val data = DataConnectionConfigurationFactory().apply { isActiveIpCheck = true }
        // Idle above the time of a user, which FtpServer takes only when it is lower.
        return SocketListener(
            InetSocketAddress(address, port),
            limits.idle + 1,
            data.createDataConnectionConfiguration(),
            ::admit,
        )
    }

    private fun connections(): ConnectionConfig =
        ConnectionConfigFactory()
            .apply {
                isAnonymousLoginEnabled = false
                maxLogins = limits.connections
                maxLoginFailures = LOGIN_FAILURES
                loginFailureDelay = limits.loginDelayMs
                maxThreads = limits.connections * THREADS_PER_CONNECTION
            }.createConnectionConfig()

    /** Whether a new connection may stay. FtpServer asks before it says anything to the client. */
    private fun admit(session: IoSession): Boolean {
        val client = (session.remoteAddress as? InetSocketAddress)?.address
        if (client == null || session.service.managedSessionCount > limits.connections) return false
        // Not the whole idle time for one that never logs in: it holds one of the few places.
        session.config.setBothIdleTime(limits.beforeLogin)
        val counter = FtpIoSession(session, null)
        val own = DataPorts(address, client) { counter.increaseReadDataBytes(it) }
        ports += own
        session.closeFuture.addListener {
            own.close()
            ports -= own
        }
        SessionWatch.install(session, own, limits.beforeLogin)
        return true
    }

    private fun clientList() =
        object : DefaultFtplet() {
            override fun afterCommand(
                session: FtpSession,
                request: FtpRequest,
                reply: FtpReply?,
            ): FtpletResult {
                if (session.isLoggedIn) {
                    loggedIn.update {
                        it + (
                            session.sessionId to
                                session.clientAddress.address.hostAddress
                                    .orEmpty()
                        )
                    }
                }
                return FtpletResult.DEFAULT
            }

            override fun onDisconnect(session: FtpSession): FtpletResult {
                loggedIn.update { it - session.sessionId }
                return FtpletResult.DEFAULT
            }
        }

    override fun close() {
        // First what the threads that FtpServer waits for are waiting for.
        ports.forEach { it.close() }
        server?.stop()
        server = null
        loggedIn.value = emptyMap()
    }

    private companion object {
        const val ANY_PORT = 0
        const val LOGIN_FAILURES = 3

        /** One for a transfer and one for what comes in meanwhile. */
        const val THREADS_PER_CONNECTION = 2
    }
}
