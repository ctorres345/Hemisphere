package io.github.ctorres345.hemisphere.core.ftp

import io.github.ctorres345.hemisphere.core.model.FtpServerState
import org.apache.commons.net.SocketClient
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.Socket

/** What a client on a computer does with files, through a real FTP client and the real server. */
class FtpFilesTest {
    @get:Rule
    internal val ftp = RunningFtp()

    private fun FTPClient.read(name: String): ByteArray? {
        val bytes = ByteArrayOutputStream()
        return if (retrieveFile(name, bytes)) bytes.toByteArray() else null
    }

    private fun FTPClient.write(
        name: String,
        text: String,
    ): Boolean = storeFile(name, text.byteInputStream())

    private fun startWithChanges(): FTPClient {
        ftp.allowChanges()
        ftp.start()
        return ftp.login()
    }

    @Test
    fun `a client logs in, lists and downloads`() {
        ftp.put("Game.gba", "rom")
        ftp.put("saves/Game.sav", "saved")
        ftp.put(".nomedia", "")
        ftp.start()
        val client = ftp.login()

        val listed = client.listFiles().associate { it.name to it.isDirectory }
        assertEquals(mapOf("Game.gba" to false, "saves" to true, ".nomedia" to false), listed)
        assertEquals(3L, client.listFiles("Game.gba").single().size)
        assertEquals("rom", client.read("Game.gba")?.decodeToString())
        assertTrue(client.changeWorkingDirectory("saves"))
        assertEquals("/saves", client.printWorkingDirectory())
        assertEquals("saved", client.read("Game.sav")?.decodeToString())
        assertEquals("rom", client.read("../Game.gba")?.decodeToString())
        assertEquals(listOf("Game.sav"), client.listNames("/saves").toList())
        assertEquals(setOf("Game.sav"), client.mlistDir("/saves").map { it.name }.toSet())
    }

    @Test
    fun `a file arrives byte for byte, also from a client that asks for text`() {
        val client = startWithChanges()
        val raw = "a\nb\r\nc\r\u0000".toByteArray() + ByteArray(200_000) { it.toByte() }

        // Behind the client's back: it changes line ends itself when it knows of the text mode.
        client.sendCommand("TYPE A")
        assertTrue(client.storeFile("rom.bin", raw.inputStream()))
        assertArrayEquals(raw, ftp.files.memory.bytesOf(ftp.folder.child("rom.bin")))
        assertArrayEquals(raw, client.read("rom.bin"))
    }

    @Test
    fun `a download goes on where it was cut`() {
        ftp.put("a.bin", "line1\nline2")
        ftp.start()
        val client = ftp.login()
        client.restartOffset = 6
        assertEquals("line2", client.read("a.bin")?.decodeToString())
    }

    @Test
    fun `a client uploads, makes a folder, renames, moves and deletes`() {
        val client = startWithChanges()

        assertTrue(client.makeDirectory("roms"))
        assertTrue(client.write("roms/ä b.gba", "rom"))
        assertEquals("rom", ftp.textOf("roms/ä b.gba"))
        assertTrue(client.rename("roms/ä b.gba", "roms/b.gba"))
        assertTrue(client.rename("roms/b.gba", "b.gba"))
        assertEquals("rom", ftp.textOf("b.gba"))
        assertTrue(client.removeDirectory("roms"))
        assertTrue(client.deleteFile("b.gba"))
        assertEquals(emptySet<String>(), ftp.names())
    }

    @Test
    fun `an upload has its name only when it is complete`() {
        val client = startWithChanges()

        val out = client.storeFileStream("big.iso")
        out.write(ByteArray(300_000))
        out.flush()
        ftp.eventually { ftp.names().size == 1 }
        assertFalse("big.iso" in ftp.names())
        assertEquals("the client does not see the temp file", 0, ftp.login().listFiles().size)
        out.close()

        assertTrue(client.completePendingCommand())
        assertEquals(setOf("big.iso"), ftp.names())
    }

    @Test
    fun `an upload replaces a file, and only when it is complete`() {
        ftp.put("a.sav", "old")
        val client = startWithChanges()

        val out = client.storeFileStream("a.sav")
        out.write("new".toByteArray())
        out.flush()
        ftp.eventually { ftp.names().size == 2 }
        assertEquals("old", ftp.textOf("a.sav"))
        out.close()

        assertTrue(client.completePendingCommand())
        assertEquals("new", ftp.textOf("a.sav"))
        assertEquals(setOf("a.sav"), ftp.names())
    }

    @Test
    fun `a client that is killed in an upload leaves no half file and the old one`() {
        ftp.put("a.sav", "old")
        val client = startWithChanges()
        val out = client.storeFileStream("a.sav")
        out.write(ByteArray(100_000))
        out.flush()
        ftp.eventually { ftp.names().size == 2 }

        // As the system does for a killed program: both connections end as if all was sent.
        out.close()
        // The network can bring the news of the second one a little later.
        Thread.sleep(200)
        client.disconnect()

        ftp.eventually {
            ftp.names() == setOf("a.sav") &&
                ftp.journal.uploads.value
                    .isEmpty()
        }
        assertEquals("old", ftp.textOf("a.sav"))
    }

    @Test
    fun `an upload that the client aborts leaves nothing`() {
        val client = startWithChanges()
        val out = client.storeFileStream("a.sav")
        out.write(ByteArray(100_000))
        out.flush()
        ftp.eventually { ftp.names().size == 1 }

        client.sendCommand("ABOR")

        assertEquals(FTPReply.TRANSFER_ABORTED, client.replyCode)
        assertEquals(FTPReply.CLOSING_DATA_CONNECTION, client.reply)
        assertEquals(emptySet<String>(), ftp.names())
        client.enterLocalPassiveMode()
        assertTrue("the next one works", client.write("b.sav", "x"))
    }

    @Test
    fun `an upload works after a download that the client aborted`() {
        val client = startWithChanges()
        ftp.files.memory.putFile(ftp.folder.child("big.iso"), ByteArray(20_000_000))
        // The second as the `ftp` program sends it, after the Telnet signals "interrupt" and "synch".
        listOf("ABOR", "\u00FF\u00F4\u00FF\u00F2ABOR", "\u00F2ABOR").forEach { abort ->
            client.enterLocalPassiveMode()
            client.retrieveFileStream("big.iso").read()

            client.raw(abort)

            assertEquals(FTPReply.TRANSFER_ABORTED, client.reply)
            assertEquals(FTPReply.CLOSING_DATA_CONNECTION, client.reply)
            assertTrue(client.replyString, client.write("b.sav", "x"))
        }
        client.raw("ABOR")
        client.reply
        assertTrue("nothing was running", client.write("b.sav", "x"))
    }

    /** Sends [line] byte for byte, whatever the client's encoding. */
    private fun FTPClient.raw(line: String) {
        val socket = SocketClient::class.java.getDeclaredField("_socket_").apply { isAccessible = true }
        (socket[this] as Socket).getOutputStream().run {
            write("$line\r\n".toByteArray(Charsets.ISO_8859_1))
            flush()
        }
    }

    @Test
    fun `stopping the server in an upload leaves nothing`() {
        val client = startWithChanges()
        val out = client.storeFileStream("a.sav")
        out.write(ByteArray(100_000))
        out.flush()
        ftp.eventually { ftp.names().size == 1 }

        ftp.stop()

        assertEquals(emptySet<String>(), ftp.names())
        assertEquals(emptySet<Any>(), ftp.journal.uploads.value)
    }

    @Test
    fun `half of a file is never added to`() {
        ftp.put("a.sav", "old")
        val client = startWithChanges()
        client.restartOffset = 2
        assertFalse(client.write("a.sav", "new"))
        client.restartOffset = 0
        assertFalse(client.appendFile("a.sav", "new".byteInputStream()))
        assertEquals("old", ftp.textOf("a.sav"))
    }

    @Test
    fun `a name that is taken, a folder with something in it and a bad name are refused`() {
        ftp.put("a", "a")
        ftp.put("b", "b")
        ftp.put("full/x", "x")
        val client = startWithChanges()

        assertFalse(client.rename("a", "b"))
        assertFalse(client.rename("full", "full/inside"))
        assertFalse(client.makeDirectory("a"))
        assertFalse(client.removeDirectory("full"))
        assertFalse(client.deleteFile("full"))
        assertFalse(client.write("full", "x"))
        assertFalse(client.write("missing/x", "x"))
        assertFalse(client.write("tab\there", "x"))
        assertFalse(client.removeDirectory("/"))
        assertEquals(setOf("a", "b", "full"), ftp.names())
        assertEquals("b", ftp.textOf("b"))
        assertEquals("x", ftp.textOf("full/x"))
    }

    @Test
    fun `a file or folder that a job uses is not changed`() {
        ftp.put("roms/a.gba", "a")
        ftp.put("other", "o")
        val client = startWithChanges()
        ftp.queue.use(ftp.folder.child("roms").child("a.gba"))

        assertFalse(client.write("roms/a.gba", "new"))
        assertEquals(FTPReply.FILE_ACTION_NOT_TAKEN, client.replyCode)
        assertFalse(client.deleteFile("roms/a.gba"))
        assertFalse(client.rename("roms/a.gba", "b.gba"))
        assertFalse(client.rename("roms", "games"))
        assertFalse(client.rename("other", "roms/a.gba"))
        assertEquals("a", client.read("roms/a.gba")?.decodeToString())
        assertTrue("another file is free", client.write("roms/b.gba", "b"))
    }

    @Test
    fun `a card that is pulled gives the client an error, and the server goes on`() {
        ftp.put("a", "a")
        val client = startWithChanges()
        ftp.volumes.unmount(ftp.root.volume)

        assertNull(client.read("a"))
        assertFalse(client.write("b", "b"))
        assertTrue(client.sendNoOp())
        assertTrue(ftp.server.state.value is FtpServerState.On)
    }

    @Test
    fun `the time of a file is kept when the client sends it`() {
        val client = startWithChanges()
        client.write("a", "a")
        assertTrue(client.setModificationTime("a", "20200102030405"))
        assertEquals("20200102030405.000", client.getModificationTime("a"))
    }
}
