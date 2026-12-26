package io.github.ctorres345.hemisphere.feature.browser.receive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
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
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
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
 * Goldens of the tray with files from another app (HEM-138): on a phone with touch and with a gamepad on Save here,
 * and on a handheld in Dual, with touch and with a gamepad. Linux renders only, recorded by CI; see
 * `BrowserScreenshotTest` for how to re-record.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ReceiveScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = PHONE)
    fun phone() = capture("phone", single())

    @Test
    @Config(qualifiers = PHONE)
    fun phoneGamepad() = capture("phone_gamepad", single(), InputMode.Gamepad)

    @Test
    @Config(qualifiers = HANDHELD)
    fun handheld() = capture("handheld", dual())

    @Test
    @Config(qualifiers = HANDHELD)
    fun handheldGamepad() = capture("handheld_gamepad", dual(), InputMode.Gamepad)

    private fun single() =
        BrowserUiState(
            panes = mapOf(PaneId.Left to PaneState(listOf(PICTURES))),
            received = received(PHOTO),
        )

    private fun dual() =
        BrowserUiState(
            shell = ShellState(layout = PaneLayout.Dual),
            panes = mapOf(PaneId.Left to PaneState(listOf(PICTURES)), PaneId.Right to PaneState(listOf(PICTURES))),
            received = received(PHOTO, NOTES),
        )

    private fun received(vararg files: ReceivedFile) = Received(files.map { it.uri }, files.toList())

    private fun capture(
        name: String,
        uiState: BrowserUiState,
        mode: InputMode = InputMode.Touch,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme(style = style) { BrowserScreen(state = uiState, onIntent = {}) }
            }
        }
        compose.waitForIdle()
        if (mode == InputMode.Gamepad) {
            compose.onAllNodes(hasText(LAST.name) and hasClickAction()).onFirst().requestFocus()
            compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
            compose.waitForIdle()
        }
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/Receive_${name}_${style.name.lowercase()}.png",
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

        private val ROOT = FsPath.root(VolumeId("v"))
        private val PHOTO = ReceivedFile("content://a/1", "IMG_20261224_181502.jpg", 4_300_000)
        private val NOTES = ReceivedFile("content://a/2", "Notes.pdf", 900_000)
        private val LAST = Entry("sunset.jpg", Entry.Kind.File, size = 3_145_728)
        private val PICTURES = tab("Pictures", listOf(Entry("Trips", Entry.Kind.Folder), LAST))

        private fun tab(
            name: String,
            entries: List<Entry>,
        ) = TabState(backStack = listOf(ROOT, ROOT.child(name)), listing = Listing(entries, complete = true))
    }
}
