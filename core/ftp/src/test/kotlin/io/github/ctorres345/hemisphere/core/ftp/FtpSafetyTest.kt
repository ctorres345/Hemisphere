package io.github.ctorres345.hemisphere.core.ftp

import io.github.ctorres345.hemisphere.core.ftp.engine.FtpEngine
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.model.FTP_USER_NAME
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import kotlinx.coroutines.runBlocking
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

/** The security rules of HEM-148 (ADR 0010), each one tried through the real server. */
class FtpSafetyTest {
    @get:Rule
    internal val ftp = RunningFtp()

    private fun FTPClient.read(name: String): String? {
        val bytes = ByteArrayOutputStream()
        return if (retrieveFile(name, bytes)) bytes.toByteArray().decodeToString() else null
    }

    private fun on() = ftp.state { it is FtpServerState.On } as FtpServerState.On

    private fun isOpen(port: Int): Boolean =
        try {
            Socket(loopback, port).close()
            true
        } catch (
            @Suppress("SwallowedException") e: IOException,
        ) {
            false
        }

    /**
     * [address] as a second machine. Linux answers on all of 127.0.0.0/8, but a Mac only on 127.0.0.1, so there the
     * test is skipped unless `sudo ifconfig lo0 alias` added the address. On any other system it is never skipped.
     */
    private fun otherMachine(address: String): InetAddress {
        val other = InetAddress.getByName(address)
        val isMac = System.getProperty("os.name").orEmpty().startsWith("Mac")
        assumeTrue("$address is not set up on this Mac", !isMac || NetworkInterface.getByInetAddress(other) != null)
        return other
    }

    @Test
    fun `it is off until it is started, and no port is open once it is off`() {
        assertEquals(FtpServerState.Off(), ftp.server.state.value)
        ftp.start()
        val port = on().port
        val client = ftp.login()
        client.enterLocalPassiveMode()
        client.pasv()
        val dataPort =
            client.replyString
                .substringAfter('(')
                .substringBefore(')')
                .split(',')
                .takeLast(2)
        assertTrue(isOpen(port))

        assertEquals(FtpServerState.Off(FtpOffReason.Stopped), ftp.stop())

        assertFalse(isOpen(port))
        assertFalse(isOpen(dataPort[0].toInt() * 256 + dataPort[1].toInt()))
        assertThrows(IOException::class.java) {
            client.noop().also {
                if (it ==
                    FTPReply.SERVICE_NOT_AVAILABLE
                ) {
                    throw IOException()
                }
            }
        }
    }

    @Test
    fun `it listens on the address of the network only`() {
        ftp.start()
        val another = InetAddress.getByName("127.0.0.2")
        assertThrows(IOException::class.java) { Socket(another, on().port).close() }
    }

    @Test
    fun `a wrong password, a wrong name and no name are refused`() {
        ftp.put("a", "a")
        ftp.start()
        listOf(
            FTP_USER_NAME to "wrong",
            FTP_USER_NAME to "",
            FTP_USER_NAME to PASSWORD.dropLast(1),
            FTP_USER_NAME to PASSWORD + "x",
            "admin" to PASSWORD,
            "anonymous" to "me@example.com",
            "anonymous" to PASSWORD,
        ).forEach { (name, password) ->
            val client = ftp.connect()
            assertFalse("$name $password", client.login(name, password))
            client.disconnect()
        }
        val client = ftp.connect()
        client.enterLocalPassiveMode()
        assertNull("no login at all", client.read("a"))
        assertEquals(FTPReply.NOT_LOGGED_IN, client.replyCode)
        assertEquals(emptyList<String>(), on().clients)
    }

    @Test
    fun `it waits after a wrong password and hangs up after three`() {
        ftp.server.limits = FtpEngine.Limits(loginDelayMs = 200)
        ftp.start()
        val client = ftp.connect()
        val start = System.nanoTime()
        assertFalse(client.login(FTP_USER_NAME, "1"))
        assertTrue(System.nanoTime() - start >= 200_000_000)
        assertFalse(client.login(FTP_USER_NAME, "2"))
        assertFalse(client.login(FTP_USER_NAME, "3"))
        assertThrows(IOException::class.java) { client.login(FTP_USER_NAME, PASSWORD) }
    }

    @Test
    fun `no path leaves the shared folder`() {
        ftp.files.memory.putFile(ftp.root.child("secret"), "secret".toByteArray())
        ftp.put("in/a", "a")
        ftp.allowChanges()
        ftp.start()
        val client = ftp.login()

        listOf("../secret", "/../secret", "in/../../secret", "/share/../../secret", "..", "..\\secret").forEach {
            assertNull(it, client.read(it))
            assertFalse(it, client.deleteFile(it))
            assertFalse(it, client.rename(it, "stolen"))
        }
        assertTrue(client.changeWorkingDirectory("../../.."))
        assertEquals("/", client.printWorkingDirectory())
        assertEquals(listOf("in"), client.listFiles("../..").map { it.name })
        // `..` stops at the shared folder, so these land in it.
        assertTrue(client.storeFile("../../up", "x".byteInputStream()))
        assertTrue(client.rename("in/a", "../../moved"))
        assertEquals("x", ftp.textOf("up"))
        assertEquals("a", ftp.textOf("moved"))
        assertEquals(
            "secret",
            ftp.files.memory
                .bytesOf(ftp.root.child("secret"))
                ?.decodeToString(),
        )
    }

    @Test
    fun `a link and what is behind it are not there for a client`() {
        ftp.put("link/secret", "secret")
        ftp.put("file", "secret")
        ftp.put("a", "a")
        ftp.files.links += listOf(ftp.folder.child("link"), ftp.folder.child("file"))
        ftp.allowChanges()
        ftp.start()
        val client = ftp.login()

        assertEquals(listOf("a"), client.listFiles().map { it.name })
        assertNull(client.read("link/secret"))
        assertNull(client.read("file"))
        assertFalse(client.changeWorkingDirectory("link"))
        assertFalse(client.storeFile("link/new", "x".byteInputStream()))
        assertFalse(client.storeFile("file", "x".byteInputStream()))
        assertFalse(client.rename("a", "link/a"))
        assertFalse(client.rename("link", "b"))
        assertFalse(client.deleteFile("link/secret"))
        assertFalse(client.deleteFile("file"))
        assertFalse(client.makeDirectory("link/folder"))
        assertEquals("secret", ftp.textOf("file"))
    }

    @Test
    fun `the app's own files are not there for a client`() {
        val trash = InternalEntries.TRASH_FOLDER
        val temp = InternalEntries.COPY_TEMP_PREFIX + "7-1"
        ftp.put("$trash/files/deleted", "deleted")
        ftp.put(temp, "half")
        ftp.put("a", "a")
        ftp.allowChanges()
        ftp.start()
        val client = ftp.login()

        assertEquals(listOf("a"), client.listFiles("-a").map { it.name })
        listOf("$trash/files/deleted", temp, trash.uppercase() + "/files/deleted").forEach {
            assertNull(it, client.read(it))
            assertFalse(it, client.deleteFile(it))
        }
        assertFalse(client.changeWorkingDirectory(trash))
        assertFalse(client.rename("a", temp + "2"))
        assertFalse(client.makeDirectory(trash))
        assertEquals("half", ftp.textOf(temp))
    }

    @Test
    fun `another name that a card takes for a hidden folder does not open it`() {
        val trash = InternalEntries.TRASH_FOLDER
        ftp.put("$trash/deleted", "deleted")
        ftp.put("caf\u00e9~1.gba", "a")
        val aliases = listOf("$trash.", "TRASH-~1", ".Trash\u200b-hemisphere")
        aliases.forEach { ftp.files.aliases[it] = trash }
        ftp.allowChanges()
        ftp.start()
        val client = ftp.login()

        aliases.forEach {
            assertNull(it, client.read("$it/deleted"))
            assertFalse(it, client.changeWorkingDirectory(it))
            assertFalse(it, client.deleteFile("$it/deleted"))
            assertFalse(it, client.storeFile("$it/new", "x".byteInputStream()))
            assertFalse(it, client.makeDirectory(it))
        }
        assertEquals("deleted", ftp.textOf("$trash/deleted"))
        assertEquals("a name with such signs of its own", "a", client.read("caf\u00e9~1.gba"))
        assertTrue(client.storeFile("new~1.gba", "x".byteInputStream()))
    }

    @Test
    fun `it is read only until changes are allowed, and again when that is turned off`() {
        ftp.put("a", "a")
        ftp.put("empty/x", "x")
        ftp.start()
        val client = ftp.login()

        fun changes() =
            listOf(
                client.storeFile("new", "x".byteInputStream()),
                client.storeFile("a", "x".byteInputStream()),
                client.makeDirectory("folder"),
                client.rename("a", "b"),
                client.deleteFile("a"),
                client.removeDirectory("empty"),
                client.setModificationTime("a", "20200102030405"),
            )
        assertTrue(changes().none { it })
        assertEquals("a", ftp.textOf("a"))
        assertEquals("a", client.read("a"))

        ftp.allowChanges()
        ftp.eventually { client.storeFile("new", "x".byteInputStream()) }

        runBlocking { ftp.settings.setAllowsChanges(false) }
        ftp.eventually { !client.storeFile("new", "x".byteInputStream()) }
        assertTrue(changes().none { it })
        assertEquals(setOf("a", "empty", "new"), ftp.names())
    }

    @Test
    fun `a fourth connection is refused, and one that ends makes room`() {
        ftp.start()
        val three = List(3) { ftp.login() }
        ftp.state { it is FtpServerState.On && it.clients.size == 3 }
        assertThrows(IOException::class.java) { ftp.connect() }
        three.first().disconnect()
        ftp.state { it is FtpServerState.On && it.clients.size == 2 }
        assertTrue(ftp.login().sendNoOp())
    }

    @Test
    fun `a client that does nothing is cut off`() {
        ftp.server.limits = FtpEngine.Limits(beforeLogin = 1, idle = 2)
        ftp.start()
        val quiet = ftp.connect()
        assertEquals("it never logged in", -1, quiet.also { it.soTimeout = 5_000 }.readEnd())
        val client = ftp.login()
        ftp.state { it is FtpServerState.On && it.clients.size == 1 }
        ftp.state { it is FtpServerState.On && it.clients.isEmpty() }
        assertThrows(IOException::class.java) { client.sendNoOp() }
    }

    private fun FTPClient.readEnd(): Int =
        try {
            reply
            0
        } catch (
            @Suppress("SwallowedException") e: IOException,
        ) {
            -1
        }

    @Test
    fun `the server does not connect to another machine`() {
        val otherAddress = otherMachine("127.0.0.2")
        ftp.put("a", "a")
        ftp.start()
        val client = ftp.login()
        ServerSocket(0, 1, otherAddress).use { other ->
            other.soTimeout = 500
            val (high, low) = other.localPort / 256 to other.localPort % 256
            assertFalse(FTPReply.isPositiveCompletion(client.sendCommand("PORT 127,0,0,2,$high,$low")))
            assertEquals(FTPReply.FILE_STATUS_OK, client.sendCommand("RETR a"))
            assertEquals(FTPReply.CANNOT_OPEN_DATA_CONNECTION, client.reply)
            assertThrows(IOException::class.java) { other.accept() }
        }
        client.enterLocalActiveMode()
        assertEquals("its own address is fine", "a", client.read("a"))
    }

    @Test
    fun `another device cannot take the port opened for a client`() {
        val otherAddress = otherMachine("127.0.0.3")
        ftp.put("a", "secret")
        ftp.start()
        val client = ftp.login()
        client.pasv()
        val (high, low) =
            client.replyString
                .substringAfter(
                    '(',
                ).substringBefore(')')
                .split(',')
                .takeLast(2)
                .map { it.toInt() }
        client.sendCommand("RETR a")
        Socket(loopback, high * 256 + low, otherAddress, 0).use { other ->
            other.soTimeout = 5_000
            assertEquals(-1, other.getInputStream().read())
        }
        Socket(loopback, high * 256 + low).use { own ->
            assertEquals("secret", own.getInputStream().readBytes().decodeToString())
        }
    }

    @Test
    fun `it has no command for what it does not do`() {
        ftp.start()
        val client = ftp.login()
        listOf("SITE WHO", "AUTH TLS", "APPE a", "MD5 a", "STOU", "MODE Z", "STAT", "EPRT |1|example.com|21|").forEach {
            assertEquals(it, FTPReply.COMMAND_NOT_IMPLEMENTED, client.sendCommand(it))
        }
        client.features()
        assertFalse(client.replyString, listOf("AUTH", "MD5", "MODE", "LANG").any { it in client.replyString })
    }
}
