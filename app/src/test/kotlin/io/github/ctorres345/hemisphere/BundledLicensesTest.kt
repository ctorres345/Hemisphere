package io.github.ctorres345.hemisphere

import android.app.Application
import io.github.ctorres345.hemisphere.core.data.licenses.LicensesModule
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The files the build puts in the APK are the ones the app reads. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BundledLicensesTest {
    @Test
    fun `the app reads its license and a text for every library in the APK`() =
        runTest {
            val repository =
                LicensesModule.licensesRepository(
                    RuntimeEnvironment.getApplication(),
                    StandardTestDispatcher(testScheduler),
                )

            val licenses = repository.licenses()

            assertTrue(licenses.appLicense.trimStart().startsWith("GNU GENERAL PUBLIC LICENSE"))
            val ids = licenses.libraries.map { it.id }
            assertTrue(
                ids.toString(),
                ids.containsAll(
                    listOf(
                        "androidx.compose.ui:ui",
                        "com.google.dagger:hilt-android",
                        "org.brailleinstitute:atkinson-hyperlegible-next",
                    ),
                ),
            )
            val withoutText =
                licenses.libraries.filter {
                    it.licenses.isEmpty() ||
                        it.licenses.any { l -> l.text.isBlank() }
                }
            assertEquals(emptyList<Any>(), withoutText)
        }
}
