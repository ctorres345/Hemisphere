package io.github.ctorres345.hemisphere.core.ftp

import io.github.ctorres345.hemisphere.core.ftp.engine.FtpEngine
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import org.apache.commons.net.ftp.FTPReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.IOException
import java.net.Socket
import kotlin.concurrent.thread

/** Clients that try to use up the server's memory, its processor or its few connections. */
internal class FtpFloodTest {
    @get:Rule val ftp = RunningFtp()

    @get:Rule val timeout: Timeout = Timeout.seconds(60)

    private fun open(): Socket {
        val on = ftp.state { it is FtpServerState.On } as FtpServerState.On
        return Socket(on.address, on.port)
    }

    /** Sends [text] until the server hangs up, for at most 64 MB. */
    private fun Socket.sendUntilCut(text: String): Boolean {
        val block = text.repeat(BLOCK / text.length).toByteArray()
        return try {
            repeat(TIMES) { getOutputStream().write(block) }
            false
        } catch (
            @Suppress("SwallowedException") e: IOException,
        ) {
            true
        }
    }

    @Test
    fun `a pattern that takes years to try is refused, and one or two stars work`() {
        ftp.put("a".repeat(60), "a")
        ftp.put("b.gba", "b")
        ftp.start()
        val client = ftp.login()
        val hard = "*?".repeat(20) + "|"
        listOf("LIST", "NLST", "MLSD").forEach {
            client.pasv()
            assertEquals(it, FTPReply.SYNTAX_ERROR_IN_ARGUMENTS, client.sendCommand(it, hard))
        }
        assertEquals(listOf("b.gba"), client.listNames("*.gba").toList())
        assertEquals(listOf("b.gba"), client.listNames("*.*").toList())
        assertEquals(listOf("b.gba"), client.listFiles("?[.]*").map { it.name })
    }

    @Test
    fun `a flood of commands before the login is cut`() {
        // The first wrong password keeps the thread busy while the rest comes in.
        ftp.server.limits = FtpEngine.Limits(loginDelayMs = 5_000)
        ftp.start()
        open().use {
            it.getOutputStream().write("USER x\r\nPASS x\r\n".toByteArray())
            assertTrue(it.sendUntilCut("NOOP\r\n"))
        }
    }

    @Test
    fun `clients that leave many wrong passwords behind do not keep others out`() {
        ftp.server.limits = FtpEngine.Limits(loginDelayMs = 1_000)
        ftp.start()
        val wrong = "USER x\r\nPASS x\r\n".repeat(1_000).toByteArray()
        // Twice the threads: each of these had one for itself.
        repeat(12) {
            open().use {
                it.getOutputStream().write(wrong)
                Thread.sleep(100)
            }
        }
        val start = System.nanoTime()
        assertTrue(ftp.login().sendNoOp())
        assertTrue(System.nanoTime() - start < 5_000_000_000)
    }

    @Test
    fun `a client that does not read its replies is cut`() {
        ftp.start()
        open().use { assertTrue(it.sendUntilCut("NOOP\r\n")) }
        assertTrue("there is room again", ftp.login().sendNoOp())
    }

    @Test
    fun `sending something now and then does not replace the login`() {
        ftp.server.limits = FtpEngine.Limits(beforeLogin = 2)
        ftp.start()
        open().use { socket ->
            socket.soTimeout = 10_000
            thread {
                try {
                    repeat(40) {
                        socket.getOutputStream().write('A'.code)
                        Thread.sleep(250)
                    }
                } catch (
                    @Suppress("SwallowedException") e: IOException, // cut, as it should be
                ) {
                    return@thread
                }
            }
            val start = System.nanoTime()
            try {
                while (socket.getInputStream().read() != -1) Unit
            } catch (
                @Suppress("SwallowedException") e: java.net.SocketException, // reset: cut as well
            ) {
                Unit
            }
            assertTrue(System.nanoTime() - start < 6_000_000_000)
        }
    }

    private companion object {
        const val BLOCK = 64 * 1024
        const val TIMES = 1_024
    }
}
