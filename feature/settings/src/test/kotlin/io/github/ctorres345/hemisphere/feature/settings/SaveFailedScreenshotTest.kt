package io.github.ctorres345.hemisphere.feature.settings

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.model.Settings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the message for a setting that was not saved. It has no button, so nothing in it takes gamepad
 * focus. Linux renders only, recorded by CI; see [SettingsScreenshotTest].
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class SaveFailedScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-hdpi")
    fun phone() = capture("phone")

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-hdpi")
    fun handheld() = capture("handheld")

    private fun capture(name: String) {
        compose.setContent {
            HemisphereTheme(style = style) {
                SettingsScreen(
                    state = SettingsUiState(settings = Settings.DEFAULT, saveFailed = 1, failedSaves = 1),
                    device = SettingsDevice(version = "0.1.0"),
                    onIntent = {},
                    exits = SettingsExits(onBack = {}, onOpenLicenses = {}),
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/Settings_save_failed_${name}_${style.name.lowercase()}.png",
            // Exact match, as the Settings goldens.
            roborazziOptions =
                RoborazziOptions(
                    compareOptions =
                        RoborazziOptions.CompareOptions(
                            imageComparator = SimpleImageComparator(maxDistance = 0f),
                            changeThreshold = 0f,
                        ),
                ),
        )
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun parameters(): List<Array<Any>> = ThemeStyle.entries.map { arrayOf<Any>(it) }
    }
}
