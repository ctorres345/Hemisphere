package io.github.ctorres345.hemisphere.core.ftp

import io.github.ctorres345.hemisphere.core.fs.PrimaryVolume
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket

/** When the server is on, and why it is off. */
class DeviceFtpServerTest {
    @get:Rule
    internal val ftp = RunningFtp()

    @Test
    fun `it shows the address, and who is connected`() {
        val on = ftp.start() as FtpServerState.On
        assertEquals("ftp://127.0.0.1:${on.port}", on.url)
        val client = ftp.connect()
        assertEquals("not logged in yet", emptyList<String>(), (ftp.server.state.value as FtpServerState.On).clients)
        client.disconnect()
        ftp.login()
        ftp.state { it is FtpServerState.On && it.clients == listOf("127.0.0.1") }
    }

    @Test
    fun `it uses the port the user chose, and another when that is taken`() {
        val free = ServerSocket(0, 1, loopback).use { it.localPort }
        ftp.settings.settings.value = FtpSettings(folder = ftp.folder, port = free)
        assertEquals(free, (ftp.start() as FtpServerState.On).port)
        ftp.stop()

        ServerSocket(free, 1, loopback).use {
            assertNotEquals(free, (ftp.start() as FtpServerState.On).port)
            assertTrue(ftp.login().sendNoOp())
        }
    }

    @Test
    fun `it says whether a computer can reach the device`() =
        runBlocking {
            assertEquals(true, ftp.server.hasNetwork.first())
            ftp.network.address.value = null
            assertEquals(false, withTimeout(5_000) { ftp.server.hasNetwork.first() })
        }

    @Test
    fun `a device on Wi-Fi is never without a network at first`() =
        runBlocking {
            ftp.network.address.value = null
            val first = async(start = CoroutineStart.UNDISPATCHED) { ftp.server.hasNetwork.first() }
            ftp.network.address.value = loopback
            assertEquals(true, first.await())
        }

    @Test
    fun `it says why it cannot start`() {
        ftp.network.address.value = null
        assertEquals(FtpServerState.Off(FtpOffReason.NoNetwork), ftp.start())
        ftp.network.address.value = loopback
        ftp.network.allowed = false
        assertEquals(FtpServerState.Off(FtpOffReason.NoLocalNetworkAccess), ftp.start())
        ftp.network.allowed = true
        ftp.settings.settings.value = FtpSettings()
        assertEquals(FtpServerState.Off(FtpOffReason.NoFolder), ftp.start())
        ftp.settings.settings.value = FtpSettings(folder = ftp.root.child("gone"))
        assertEquals(FtpServerState.Off(FtpOffReason.FolderUnavailable), ftp.start())
        ftp.settings.settings.value = FtpSettings(folder = ftp.folder, port = 0)
        ftp.volumes.unmount(ftp.root.volume)
        assertEquals(FtpServerState.Off(FtpOffReason.FolderUnavailable), ftp.start())
        ftp.volumes.mount(
            Volume(
                ftp.root.volume,
                "again",
                Volume.Kind.Internal,
            ),
            ftp.files,
        )
        assertTrue(ftp.start() is FtpServerState.On)
    }

    @Test
    fun `it shares a folder granted by hand once the app can read the storage it is on`() {
        val internal = Volume(PrimaryVolume, "Internal storage", Volume.Kind.Internal)
        ftp.files.memory.addFolder(internal.root().child("Games"))
        ftp.volumes.mount(internal, ftp.files)
        val granted = VolumeId("content://com.android.externalstorage.documents/tree/primary%3AGames")
        ftp.settings.settings.value = FtpSettings(folder = FsPath.root(granted), port = 0)
        assertTrue(ftp.start() is FtpServerState.On)
    }

    @Test
    fun `it stops when the network goes or gives another address, and starts again`() {
        listOf(null, InetAddress.getByName("127.0.0.2")).forEach { now ->
            ftp.network.address.value = loopback
            assertTrue(ftp.start() is FtpServerState.On)
            ftp.network.address.value = now
            assertEquals(FtpServerState.Off(FtpOffReason.NetworkGone), ftp.state { it is FtpServerState.Off })
        }
    }

    @Test
    fun `it stops when nobody is logged in for a while, not while someone is`() {
        ftp.server.idleMs = 300
        ftp.start()
        val client = ftp.login()
        ftp.connect()
        Thread.sleep(600)
        assertTrue(ftp.server.state.value is FtpServerState.On)
        client.disconnect()
        assertEquals(FtpServerState.Off(FtpOffReason.Idle), ftp.state { it is FtpServerState.Off })
    }

    @Test
    fun `starting twice is one start, and it can be stopped before it is on`() {
        ftp.start()
        val port = (ftp.server.state.value as FtpServerState.On).port
        ftp.server.start()
        assertEquals(port, (ftp.server.state.value as FtpServerState.On).port)
        ftp.stop()
        repeat(20) {
            ftp.server.start()
            ftp.server.stop(FtpOffReason.System)
            assertEquals(FtpServerState.Off(FtpOffReason.System), ftp.state { it is FtpServerState.Off })
        }
        assertTrue(ftp.start() is FtpServerState.On)
    }

    @Test
    fun `a start while the last run still ends is not lost`() {
        ftp.start()
        repeat(20) {
            ftp.server.stop()
            ftp.server.start()
            ftp.state { it is FtpServerState.On }
            ftp.login().disconnect()
        }
        ftp.server.stop()
        ftp.server.start()
        ftp.server.stop()
        assertEquals(FtpServerState.Off(FtpOffReason.Stopped), ftp.state { it is FtpServerState.Off })
    }

    @Test
    fun `the first reason to stop is the one it keeps`() {
        ftp.start()
        ftp.server.stop(FtpOffReason.Stopped)
        ftp.server.stop(FtpOffReason.System)
        assertEquals(FtpServerState.Off(FtpOffReason.Stopped), ftp.state { it is FtpServerState.Off })
    }
}
