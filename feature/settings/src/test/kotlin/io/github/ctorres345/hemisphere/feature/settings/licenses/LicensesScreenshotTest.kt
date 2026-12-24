package io.github.ctorres345.hemisphere.feature.settings.licenses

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
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.testing.FakeLicensesRepository
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the license list and of one license text, with touch and with gamepad focus, and of the list on a
 * handheld with Single pinned. Linux renders only.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class LicensesScreenshotTest(
    private val device: Device,
    private val style: ThemeStyle,
) {
    enum class Device(
        val qualifiers: String,
        val fileName: String,
        val landscapePin: LayoutPin = LayoutPin.Auto,
    ) {
        Phone("w411dp-h914dp-port-hdpi", "phone"),
        Handheld("w960dp-h540dp-land-hdpi", "handheld"),
        HandheldSingle("w960dp-h540dp-land-hdpi", "handheld_single", LayoutPin.Single),
    }

    // Set before the rule starts its activity, which takes its size from here.
    init {
        RuntimeEnvironment.setQualifiers(device.qualifiers)
    }

    @get:Rule
    val compose = createComposeRule()

    private val list =
        LicensesUiState(FakeLicensesRepository.SAMPLE, settings = Settings(layoutPinLandscape = device.landscapePin))

    @Test
    fun list() = capture("list", list, InputMode.Touch)

    @Test
    fun listGamepad() = capture("list_gamepad", list, InputMode.Gamepad)

    @Test
    fun textGamepad() = capture("text_gamepad", list.copy(open = LicenseOwner.App), InputMode.Gamepad)

    private fun capture(
        name: String,
        state: LicensesUiState,
        mode: InputMode,
    ) {
        assumeTrue(device != Device.HandheldSingle || name == "list")
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme(style = style) { LicensesScreen(state, onIntent = {}, onBack = {}) }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/Licenses_${name}_${device.fileName}_${style.name.lowercase()}.png",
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
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}")
        fun parameters(): List<Array<Any>> =
            Device.entries.flatMap { device -> ThemeStyle.entries.map { style -> arrayOf<Any>(device, style) } }
    }
}
