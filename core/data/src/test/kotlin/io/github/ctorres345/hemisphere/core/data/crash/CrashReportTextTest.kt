package io.github.ctorres345.hemisphere.core.data.crash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class CrashReportTextTest {
    private val source = CrashSource(appVersion = "1.0.0", android = "13 (API 33)", device = "Retroid Pocket")

    private fun frame(line: Int) = StackTraceElement("app.Files", "copy", "Files.kt", line)

    private fun <T : Throwable> T.at(vararg lines: Int) = apply { stackTrace = lines.map(::frame).toTypedArray() }

    @Test
    fun `it says what crashed where, and each cause without the frames it shares`() {
        val cause = IOException("/storage/emulated/0/Secret plans.pdf").at(9, 2, 1)
        val error = IllegalStateException(null, cause).at(5, 2, 1)

        assertEquals(
            """
            Hemisphere crash report
            Report it at: https://github.com/ctorres345/Hemisphere/issues

            App: 1.0.0
            Android: 13 (API 33)
            Device: Retroid Pocket

            java.lang.IllegalStateException
              at app.Files.copy(Files.kt:5)
              at app.Files.copy(Files.kt:2)
              at app.Files.copy(Files.kt:1)
            Caused by: java.io.IOException (message left out)
              at app.Files.copy(Files.kt:9)
              ... 2 more
            """.trimIndent(),
            crashReport(error, source),
        )
    }

    @Test
    fun `no message of any error in the chain is in it`() {
        val error = RuntimeException(IOException("Secret plans.pdf")) // takes the cause's message as its own
        error.addSuppressed(IOException("Secret photo.jpg"))
        assertFalse("Secret" in crashReport(error, source))
    }

    @Test
    fun `a full stack is cut`() {
        val report = crashReport(StackOverflowError().at(*IntArray(1_024) { it }), source)
        assertEquals(100, report.lines().count { it.startsWith("  at ") })
        assertTrue(report.endsWith("  ... 924 more"))
    }

    @Test
    fun `errors that name each other as the cause end`() {
        val first = IOException().at(1)
        val second = IOException(first).at(2)
        first.initCause(second)
        assertEquals(9, crashReport(first, source).lines().count { it.startsWith("Caused by: ") })
    }
}
