package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeFtpServer
import io.github.ctorres345.hemisphere.core.testing.FakeFtpSettingsRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetFtpFolderUseCaseTest {
    private val server = FakeFtpServer()
    private val settings = FakeFtpSettingsRepository()
    private val folder = FsPath.root(VolumeId("internal")).child("Download")

    @Test
    fun `saves it while the server is off`() =
        runTest {
            assertTrue(SetFtpFolderUseCase(server, settings)(folder))

            assertEquals(folder, settings.settings.value.folder)
        }

    @Test
    fun `changes nothing while the server is on`() =
        runTest {
            server.state.value = FtpServerState.On("192.168.1.20", 2121)

            assertFalse(SetFtpFolderUseCase(server, settings)(folder))

            assertEquals(null, settings.settings.value.folder)
        }
}
