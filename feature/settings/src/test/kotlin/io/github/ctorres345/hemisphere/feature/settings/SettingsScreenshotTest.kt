package io.github.ctorres345.hemisphere.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.model.Accent
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.ThemeSetting
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden images of the Settings screen in each theme, on a phone (`Settings_<theme>`), a handheld
 * (`Settings_handheld_<theme>`) and a handheld with Single pinned (`Settings_handheld_single_<theme>`).
 * The first two also with a gamepad, whose focus starts on the theme (`..._gamepad_<theme>`).
 * The goldens are Linux renders recorded by CI, as for the Browser goldens (see `BrowserScreenshotTest`):
 * never commit images recorded on a Mac.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SettingsScreenshotTest(
    private val device: Device,
    private val style: ThemeStyle,
) {
    /** The Browser goldens' screen sizes. */
    enum class Device(
        val qualifiers: String,
        val prefix: String,
        val landscapePin: LayoutPin = LayoutPin.Dual,
    ) {
        Phone("w411dp-h914dp-port-hdpi", "Settings"),
        Handheld("w960dp-h540dp-land-hdpi", "Settings_handheld"),
        HandheldSingle("w960dp-h540dp-land-hdpi", "Settings_handheld_single", LayoutPin.Single),
    }

    // Set before the rule starts its activity, which takes its size from here.
    init {
        RuntimeEnvironment.setQualifiers(device.qualifiers)
    }

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun settings() = capture(InputMode.Touch, device.prefix)

    @Test
    fun settingsGamepad() {
        assumeTrue(device != Device.HandheldSingle)
        capture(InputMode.Gamepad, "${device.prefix}_gamepad")
    }

    private fun capture(
        input: InputMode,
        name: String,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides input) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (input.showsFocus) modes.requestInputMode(Keyboard) }
                Screen()
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/${name}_${style.name.lowercase()}.png",
            // Exact match, as the Browser goldens.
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

    /** The app theme follows the saved accent, so the screen shows in it. */
    @Composable
    private fun Screen() {
        HemisphereTheme(style = style, accent = SAMPLE.accent.token()) {
            SettingsScreen(
                state =
                    SettingsUiState(
                        settings = SAMPLE.copy(theme = style.setting(), layoutPinLandscape = device.landscapePin),
                    ),
                device = SettingsDevice(version = "0.1.0"),
                onIntent = {},
                exits = SettingsExits(onBack = {}, onOpenLicenses = {}),
            )
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}")
        fun parameters(): List<Array<Any>> =
            Device.entries.flatMap { device -> ThemeStyle.entries.map { style -> arrayOf<Any>(device, style) } }

        /** The saved theme each golden is drawn in, so its chip shows selected. */
        private fun ThemeStyle.setting(): ThemeSetting =
            when (this) {
                ThemeStyle.Light -> ThemeSetting.Light
                ThemeStyle.Dark -> ThemeSetting.Dark
                ThemeStyle.Amoled -> ThemeSetting.AMOLED
            }

        /** Not the defaults, so each selected chip and the ring show a choice the user made. */
        private val SAMPLE =
            Settings(
                theme = ThemeSetting.AMOLED,
                accent = Accent.Teal,
            )
    }
}
