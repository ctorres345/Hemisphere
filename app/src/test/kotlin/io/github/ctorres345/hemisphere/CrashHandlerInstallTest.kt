package io.github.ctorres345.hemisphere

import androidx.test.core.app.ApplicationProvider
import io.github.ctorres345.hemisphere.jobs.IdleApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The real application object, so a crash anywhere in the app is saved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = IdleApplication::class)
class CrashHandlerInstallTest {
    @Test
    fun `a crash on any thread is saved`() {
        val app = ApplicationProvider.getApplicationContext<IdleApplication>()
        val thread = Thread { throw ArithmeticException() }
        thread.start()
        thread.join()
        val report = runBlocking { app.crashReports.report() }.orEmpty()
        assertTrue(report, "java.lang.ArithmeticException" in report)
    }
}
