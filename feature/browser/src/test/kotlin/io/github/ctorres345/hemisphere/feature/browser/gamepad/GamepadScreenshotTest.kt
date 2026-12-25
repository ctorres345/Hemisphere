package io.github.ctorres345.hemisphere.feature.browser.gamepad

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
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
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesSamples
import io.github.ctorres345.hemisphere.feature.browser.selection.keyOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the focus ring and the button hints on a handheld (prototype artboard "Handheld · Dual"): on a
 * row, in Places, on a breadcrumb and on Retry, and the hints while selecting and in Single. Linux renders only,
 * recorded by CI; see `BrowserScreenshotTest` for how to re-record.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class GamepadScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun row() = capture("focus_row_dual", PlacesSamples.state(PaneLayout.Dual)) { button("Download") }

    @Test
    fun rail() =
        capture("focus_rail_dual", PlacesSamples.state(PaneLayout.Dual)) {
            compose.onNodeWithContentDescription("SD card")
        }

    @Test
    fun crumb() =
        capture(
            "focus_crumb_dual",
            PlacesSamples.state(PaneLayout.Dual),
        ) { compose.onNode(hasText("Internal storage")) }

    @Test
    fun selecting() = capture("selecting_dual", selecting(PlacesSamples.state(PaneLayout.Dual))) { button("Download") }

    @Test
    fun single() = capture("focus_row_single", PlacesSamples.state(PaneLayout.Single)) { button("Download") }

    @Test
    fun retry() = capture("focus_retry_dual", failing(PlacesSamples.state(PaneLayout.Dual))) { button("Retry") }

    private fun failing(state: BrowserUiState): BrowserUiState {
        val tab =
            state.panes
                .getValue(PaneId.Left)
                .tab
        val failed = tab.copy(listing = Listing(emptyList(), complete = true, error = FsError.VolumeUnavailable))
        return state.copy(panes = state.panes + (PaneId.Left to PaneState(listOf(failed))))
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun selecting(state: BrowserUiState): BrowserUiState {
        val tab =
            state.panes
                .getValue(PaneId.Left)
                .tab
        val selected = tab.copy(selection = setOf(tab.keyOf(tab.listing.entries.first())))
        return state.copy(panes = state.panes + (PaneId.Left to PaneState(listOf(selected))))
    }

    private fun capture(
        name: String,
        state: BrowserUiState,
        focused: () -> SemanticsNodeInteraction,
    ) {
        compose.setContent {
            val modes = LocalInputModeManager.current
            LaunchedEffect(modes) { modes.requestInputMode(Keyboard) }
            CompositionLocalProvider(LocalInputMode provides InputMode.Gamepad) {
                HemisphereTheme(style = style) { BrowserScreen(state = state, onIntent = {}) }
            }
        }
        focused().requestFocus()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/Gamepad_${name}_${style.name.lowercase()}.png",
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
