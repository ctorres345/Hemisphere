package io.github.ctorres345.hemisphere.feature.browser.tabs

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.requestFocus
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesSamples
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the row of tabs (prototype `.tabs`) on a phone and a handheld, by touch and with the focus on a tab.
 * Linux renders only, recorded by CI; see `BrowserScreenshotTest` for how to re-record.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class TabScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun phone() {
        show(PlacesSamples.withTabs(PaneLayout.Single))
        capture("phone")
    }

    @Test
    fun phoneGamepad() {
        show(PlacesSamples.withTabs(PaneLayout.Single), InputMode.Gamepad)
        compose.onNodeWithContentDescription("ROMs, tab 2 of 3").requestFocus()
        capture("phone_gamepad")
    }

    @Test
    @Config(qualifiers = HANDHELD)
    fun handheld() {
        show(PlacesSamples.withTabs(PaneLayout.Dual))
        capture("handheld")
    }

    @Test
    @Config(qualifiers = HANDHELD)
    fun handheldGamepad() {
        show(PlacesSamples.withTabs(PaneLayout.Dual), InputMode.Gamepad)
        compose.onNodeWithContentDescription("Close tab ROMs").requestFocus()
        capture("handheld_gamepad")
    }

    private fun show(
        state: BrowserUiState,
        mode: InputMode = InputMode.Touch,
    ) = compose.setContent {
        val modes = LocalInputModeManager.current
        LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
        CompositionLocalProvider(LocalInputMode provides mode) {
            HemisphereTheme(style = style) {
                BrowserScreen(state = state, onIntent = {})
            }
        }
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/Tabs_${name}_${style.name.lowercase()}.png",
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

        private const val HANDHELD = "w960dp-h540dp-land-hdpi"
    }
}
