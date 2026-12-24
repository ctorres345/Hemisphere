package io.github.ctorres345.hemisphere.feature.browser.access

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.domain.files.LimitedBrowsing
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the access screen while a card can be read without access, so all three buttons show. Linux
 * renders only; see `docs/agents/screenshot-goldens.md`.
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class AccessScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun offeredPhone() {
        show(InputMode.Touch)
        capture("offered_phone")
    }

    /** The D-pad reaches the last button. */
    @Test
    @Config(qualifiers = "w960dp-h540dp-land-hdpi")
    fun offeredHandheldGamepad() {
        show(InputMode.Gamepad)
        compose.onNode(hasText("Allow access") and hasClickAction()).requestFocus()
        repeat(2) { compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        compose.onNode(hasText("Continue without access") and hasClickAction()).assertIsFocused()
        capture("offered_handheld_gamepad")
    }

    private fun show(mode: InputMode) =
        compose.setContent {
            val modes = LocalInputModeManager.current
            LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
            CompositionLocalProvider(LocalInputMode provides mode) {
                HemisphereTheme(style = style) {
                    AccessScreen(state = AccessUiState(limited = LimitedBrowsing.Offered), onIntent = {})
                }
            }
        }

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/Access_${name}_${style.name.lowercase()}.png",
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
