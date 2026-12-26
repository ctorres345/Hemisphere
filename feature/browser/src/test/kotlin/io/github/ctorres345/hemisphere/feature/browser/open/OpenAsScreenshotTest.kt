package io.github.ctorres345.hemisphere.feature.browser.open

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.ShellState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of Open with and Open as (HEM-139): the menu of a file Android does not know, and the menu of types that
 * Open as leads to, on a phone and with a gamepad on a handheld. A menu is a window of its own, so the whole screen
 * is captured. Linux renders only, recorded by CI; see `BrowserScreenshotTest` for how to re-record.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class OpenAsScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = PHONE)
    fun menuPhone() = capture("menu_phone", single()) { openMenu(SAVE) }

    @Test
    @Config(qualifiers = PHONE)
    fun typesPhone() =
        capture("types_phone", single()) {
            openMenu(SAVE)
            compose.onNodeWithText("Open as").performClick()
        }

    @Test
    @Config(qualifiers = HANDHELD)
    fun menuHandheldGamepad() =
        capture("menu_handheld_gamepad", dual(), InputMode.Gamepad) {
            openMenu(SAVE)
            compose.onNodeWithText("Open with").requestFocus()
        }

    @Test
    @Config(qualifiers = HANDHELD)
    fun typesHandheldGamepad() =
        capture("types_handheld_gamepad", dual(), InputMode.Gamepad) {
            openMenu(SAVE)
            compose.onNodeWithText("Open as").performClick()
            compose.onNodeWithText("Text").requestFocus()
        }

    private fun openMenu(entry: Entry) {
        val row = compose.onAllNodes(hasText(entry.name) and hasClickAction()).onFirst()
        row.requestFocus()
        // Works in touch mode too, where the row takes no focus and so no key.
        row.performMouseInput { rightClick() }
        compose.waitForIdle()
        compose.onNode(hasText("Open with") and hasClickAction()).assertIsDisplayed()
    }

    private fun single(tab: TabState = ROMS) = BrowserUiState(panes = mapOf(PaneId.Left to PaneState(listOf(tab))))

    private fun dual() =
        BrowserUiState(
            shell = ShellState(layout = PaneLayout.Dual),
            panes = PaneId.entries.associateWith { PaneState(listOf(ROMS)) },
        )

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(
        name: String,
        uiState: BrowserUiState,
        mode: InputMode = InputMode.Touch,
        act: () -> Unit = {},
    ) {
        // A menu is a window of its own, and in touch mode its items take no focus.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(mode == InputMode.Touch)
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme(style = style) { BrowserScreen(state = uiState, onIntent = {}) }
            }
        }
        compose.waitForIdle()
        act()
        compose.waitForIdle()
        captureScreenRoboImage(
            filePath = "src/test/screenshots/OpenAs_${name}_${style.name.lowercase()}.png",
            // Exact match, as BrowserScreenshotTest. Built here because RoborazziOptions needs the sandbox.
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

        private const val PHONE = "w411dp-h914dp-port-hdpi"
        private const val HANDHELD = "w960dp-h540dp-land-hdpi"

        private val SAVE = Entry("Pocket Racer Turbo (USA).sav", Entry.Kind.File, size = 131_072)
        private val GAME = Entry("Pocket Racer Turbo (USA).gba", Entry.Kind.File, size = 16_777_216)

        private val ROMS =
            TabState(
                backStack = listOf(FsPath.root(VolumeId("v")).child("ROMs")),
                listing = Listing(listOf(Entry("PS1", Entry.Kind.Folder), GAME, SAVE), complete = true),
            )
    }
}
