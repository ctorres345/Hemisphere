package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.testing.FakeFtpServer
import org.junit.Assert.assertEquals
import org.junit.Test

class StopFtpServerUseCaseTest {
    @Test
    fun `stops the server as the user's choice`() {
        val server = FakeFtpServer()
        server.state.value = FtpServerState.On("192.168.1.20", 2121)

        StopFtpServerUseCase(server)()

        assertEquals(FtpServerState.Off(FtpOffReason.Stopped), server.state.value)
    }
}
