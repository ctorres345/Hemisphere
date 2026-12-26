package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.testing.FakeFtpServer
import io.github.ctorres345.hemisphere.core.testing.FakeFtpSettingsRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetFtpPortUseCaseTest {
    private val server = FakeFtpServer()
    private val settings = FakeFtpSettingsRepository()

    @Test
    fun `saves it while the server is off`() =
        runTest {
            assertTrue(SetFtpPortUseCase(server, settings)(2222))

            assertEquals(2222, settings.settings.value.port)
        }

    @Test
    fun `changes nothing while the server is on`() =
        runTest {
            server.state.value = FtpServerState.On("192.168.1.20", 2121)

            assertFalse(SetFtpPortUseCase(server, settings)(2222))

            assertEquals(2121, settings.settings.value.port)
        }
}
