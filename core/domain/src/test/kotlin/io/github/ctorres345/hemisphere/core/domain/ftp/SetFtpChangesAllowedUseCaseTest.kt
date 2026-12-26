package io.github.ctorres345.hemisphere.core.domain.ftp

import io.github.ctorres345.hemisphere.core.testing.FakeFtpSettingsRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class SetFtpChangesAllowedUseCaseTest {
    @Test
    fun `saves the choice`() =
        runTest {
            val settings = FakeFtpSettingsRepository()

            SetFtpChangesAllowedUseCase(settings)(true)

            assertTrue(settings.settings.value.allowsChanges)
        }
}
