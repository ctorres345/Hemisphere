package io.github.ctorres345.hemisphere

import io.github.ctorres345.hemisphere.core.data.crash.CrashReportRepository
import io.github.ctorres345.hemisphere.core.testing.FakeCrashReportRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class CrashHandlerTest {
    private val reports = FakeCrashReportRepository()
    private val ended = mutableListOf<Throwable>()

    private fun handler(reports: CrashReportRepository = this.reports) =
        CrashHandler(reports) { _, error ->
            ended +=
                error
        }

    @Test
    fun `a crash is saved and reaches Android`() {
        val error = IllegalStateException()
        handler().uncaughtException(Thread.currentThread(), error)
        assertEquals("java.lang.IllegalStateException", reports.saved)
        assertEquals(listOf<Throwable>(error), ended)
    }

    @Test
    fun `a second crash of the same process keeps the first report`() {
        val handler = handler()
        handler.uncaughtException(Thread.currentThread(), IllegalStateException())
        handler.uncaughtException(Thread.currentThread(), ArithmeticException())
        assertEquals("java.lang.IllegalStateException", reports.saved)
        assertEquals(2, ended.size)
    }

    @Test
    fun `a crash reaches Android when its report cannot be saved`() {
        val full =
            object : CrashReportRepository by reports {
                override fun save(error: Throwable): Unit = throw OutOfMemoryError()
            }
        handler(full).uncaughtException(Thread.currentThread(), IllegalStateException())
        assertEquals(1, ended.size)
    }
}
