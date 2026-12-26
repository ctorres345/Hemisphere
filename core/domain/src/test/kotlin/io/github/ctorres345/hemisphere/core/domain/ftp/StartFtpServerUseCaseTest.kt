package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.testing.FakeFtpServer
import org.junit.Assert.assertEquals
import org.junit.Test

class StartFtpServerUseCaseTest {
    @Test
    fun `starts the server`() {
        val server = FakeFtpServer()

        StartFtpServerUseCase(server)()

        assertEquals(FtpServerState.Starting, server.state.value)
    }
}
