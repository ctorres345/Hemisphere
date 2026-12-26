package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.testing.FakeFtpSettingsRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class GetFtpPasswordUseCaseTest {
    @Test
    fun `returns the saved password`() =
        runTest {
            assertEquals("password-1", GetFtpPasswordUseCase(FakeFtpSettingsRepository())())
        }
}
