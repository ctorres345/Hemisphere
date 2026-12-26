package io.github.ctorres345.hemisphere.core.data.crash

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CrashReportRepositoryTest {
    /** A new one each time, as after a restart. */
    private fun repository(dispatcher: CoroutineDispatcher): CrashReportRepository =
        FileCrashReportRepository(RuntimeEnvironment.getApplication(), dispatcher)

    @Test
    fun `without a crash there is no report`() =
        runTest {
            assertNull(repository(StandardTestDispatcher(testScheduler)).report())
        }

    @Test
    fun `the report of the last crash is there after a restart, until it is deleted`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            repository(dispatcher).save(IllegalStateException())
            repository(dispatcher).save(ArithmeticException())

            val report = repository(dispatcher).report().orEmpty()
            assertTrue(report, "java.lang.ArithmeticException" in report)
            assertTrue(report, "IllegalStateException" !in report)
            assertTrue(report, "Android: 14 (API 34)" in report)

            repository(dispatcher).delete()
            assertNull(repository(dispatcher).report())
        }

    @Test
    fun `an empty or unreadable report is not offered`() =
        runTest {
            val repository = repository(StandardTestDispatcher(testScheduler))
            val file = RuntimeEnvironment.getApplication().getFileStreamPath("crash-report.txt")
            file.createNewFile()
            assertNull(repository.report())

            file.delete()
            file.mkdir() // reading a folder fails, as a broken file does
            assertNull(repository.report())
        }

    @Test
    fun `deleting without a report does nothing`() =
        runTest {
            val repository = repository(StandardTestDispatcher(testScheduler))
            repository.delete()
            assertNull(repository.report())
        }
}
