package io.github.ctorres345.hemisphere.core.domain.crash

import io.github.ctorres345.hemisphere.core.testing.FakeCrashReportRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GetCrashReportUseCaseTest {
    @Test
    fun `it gives the saved report, or null without one`() =
        runTest {
            assertEquals("report", GetCrashReportUseCase(FakeCrashReportRepository("report"))())
            assertNull(GetCrashReportUseCase(FakeCrashReportRepository())())
        }
}
