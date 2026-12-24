package io.github.ctorres345.hemisphere

import android.content.Context
import android.view.KeyEvent
import androidx.activity.addCallback
import androidx.test.core.app.ApplicationProvider
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.model.FaceButtons
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import io.github.ctorres345.hemisphere.jobs.IdleApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

/** The Face buttons setting reaches the buttons themselves, not only their labels. */
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], application = IdleApplication::class)
class FaceButtonsTest {
    private val settings = FakeSettingsRepository()
    private var backs = 0

    /** Hilt's real graph asks for the shared storage, which Robolectric has none of. */
    @Before
    fun addSharedStorage() {
        ShadowEnvironment.addExternalDir(ApplicationProvider.getApplicationContext<Context>().filesDir.path)
    }

    private fun open(): MainActivity {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        val activity = controller.get()
        activity.addOnContextAvailableListener { activity.observeSettings = ObserveSettingsUseCase(settings) }
        controller.setup()
        activity.onBackPressedDispatcher.addCallback { backs++ }
        settle(activity)
        return activity
    }

    private fun settle(activity: MainActivity) = shadowOf(activity.mainLooper).idle()

    private fun MainActivity.choose(faceButtons: FaceButtons) {
        runBlocking { settings.setFaceButtons(faceButtons) }
        settle(this)
    }

    private fun MainActivity.backButton(): Int {
        val buttons = listOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B)
        return buttons.single { button ->
            val before = backs
            dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, button))
            dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, button))
            backs > before
        }
    }

    @Test
    fun `choosing another layout swaps the buttons at once, and choosing it back swaps them back`() {
        val activity = open()
        assertEquals(KeyEvent.KEYCODE_BUTTON_B, activity.backButton())

        listOf(FaceButtons.Xbox, FaceButtons.Auto).forEach { xbox ->
            activity.choose(FaceButtons.Nintendo)
            assertEquals(KeyEvent.KEYCODE_BUTTON_A, activity.backButton())
            activity.choose(xbox)
            assertEquals(KeyEvent.KEYCODE_BUTTON_B, activity.backButton())
        }
    }

    @Test
    fun `a layout chosen before the app starts is used`() {
        runBlocking { settings.setFaceButtons(FaceButtons.Nintendo) }

        assertEquals(KeyEvent.KEYCODE_BUTTON_A, open().backButton())
    }
}
