package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.domain.files.ObserveVolumesUseCase
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeFtpServer
import io.github.ctorres345.hemisphere.core.testing.FakeFtpSettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ObserveFtpSharingUseCaseTest {
    private val server = FakeFtpServer()
    private val settings = FakeFtpSettingsRepository()
    private val volumes = FakeVolumeRepository()
    private val observe = ObserveFtpSharingUseCase(server, settings, ObserveVolumesUseCase(volumes))
    private val card = Volume(VolumeId("card"), "SD card", Volume.Kind.SdCard)

    private suspend fun now() = observe().first { it.hasNetwork != null }

    @Test
    fun `nothing is shared at first`() =
        runTest {
            assertEquals(FtpSharing(FtpServerState.Off(), FtpSettings(), hasNetwork = true, folder = null), now())
        }

    @Test
    fun `it follows the server and the network`() =
        runTest {
            val on = FtpServerState.On("192.168.1.20", 2121, listOf("192.168.1.30"))
            server.state.value = on
            assertEquals(on, now().server)

            server.stop(FtpOffReason.NetworkGone)
            server.hasNetwork.value = false
            assertEquals(FtpServerState.Off(FtpOffReason.NetworkGone), now().server)
            assertEquals(false, now().hasNetwork)
        }

    @Test
    fun `the rest shows before the network is known`() =
        runTest {
            assertNull(observe().first().hasNetwork)
        }

    @Test
    fun `the folder is named by its storage, and has none while its card is out`() =
        runTest {
            volumes.mount(card, InMemoryProvider())
            settings.setFolder(FsPath.root(card.id).child("ROMs").child("GBA"))
            assertEquals(SharedFolderName("SD card", listOf("ROMs", "GBA")), now().folder)

            volumes.unmount(card.id)
            assertEquals(SharedFolderName(null, listOf("ROMs", "GBA")), now().folder)
        }
}
