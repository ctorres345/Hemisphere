package io.github.ctorres345.hemisphere.feature.settings

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.model.Settings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The message about a choice that was not saved, over the life of the activity (HEM-118). */
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class SaveErrorMessageTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    // What the ViewModel keeps when the activity is made again.
    private var state by mutableStateOf(SettingsUiState(settings = Settings.DEFAULT, saveFailed = 1))
    private var onSettings by mutableStateOf(true)

    private fun show() {
        compose.runOnUiThread { compose.activity.setContent { Screens() } }
    }

    @Composable
    private fun Screens() {
        HemisphereTheme {
            if (onSettings) {
                SettingsScreen(
                    state = state,
                    device = SettingsDevice(version = "0.1.0"),
                    onIntent = { if (it == SettingsIntent.SaveErrorShown(1)) state = state.copy(saveFailed = null) },
                    exits = SettingsExits(onBack = {}, onOpenLicenses = {}),
                )
            }
        }
    }

    private val message get() = compose.onNodeWithText(compose.activity.getString(R.string.settings_save_failed))

    @Test
    fun `the message shows again after the device is turned`() {
        show()
        message.assertIsDisplayed()

        compose.activityRule.scenario.recreate()
        show()

        message.assertIsDisplayed()
        compose.mainClock.advanceTimeBy(SHOWN_MS)
        message.assertDoesNotExist()
        assertEquals(null, state.saveFailed)
    }

    @Test
    fun `the message does not show again after leaving Settings and coming back`() {
        show()
        message.assertIsDisplayed()

        onSettings = false
        compose.waitForIdle()
        onSettings = true
        compose.waitForIdle()

        message.assertDoesNotExist()
    }

    private companion object {
        /** Longer than a short snackbar stays. */
        const val SHOWN_MS = 10_000L
    }
}
