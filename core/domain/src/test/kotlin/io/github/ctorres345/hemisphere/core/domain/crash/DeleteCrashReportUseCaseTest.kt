package io.github.ctorres345.hemisphere.core.domain.crash

import io.github.ctorres345.hemisphere.core.testing.FakeCrashReportRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNull
import org.junit.Test

class DeleteCrashReportUseCaseTest {
    @Test
    fun `the saved report is gone`() =
        runTest {
            val repository = FakeCrashReportRepository("report")
            DeleteCrashReportUseCase(repository)()
            assertNull(repository.saved)
        }
}
