package io.github.ctorres345.hemisphere.feature.browser.clipboard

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
import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.ShellState
import io.github.ctorres345.hemisphere.feature.browser.layout.PaneLayout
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
 * Goldens of the clipboard (prototype artboard "Selection + clipboard"): the tray in Single on a phone, with
 * touch, with a gamepad on Paste here, and in a folder Android keeps private; and the message after a copy to
 * the other pane in Dual. Linux renders only, recorded by CI; see `BrowserScreenshotTest` for how to re-record.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class ClipboardScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = PHONE)
    fun tray() = capture("tray_single_phone", single(MUSIC))

    @Test
    @Config(qualifiers = PHONE)
    fun trayGamepad() = capture("tray_single_phone_gamepad", single(MUSIC), InputMode.Gamepad)

    @Test
    @Config(qualifiers = PHONE)
    fun trayPrivate() = capture("tray_single_private_phone", single(PRIVATE))

    @Test
    @Config(qualifiers = HANDHELD)
    fun confirmDual() =
        capture(
            "confirm_dual_handheld",
            BrowserUiState(
                shell = ShellState(layout = PaneLayout.Dual),
                panes = mapOf(PaneId.Left to PaneState(listOf(ROMS)), PaneId.Right to PaneState(listOf(MUSIC))),
                message = BrowserMessage(1, BrowserMessage.Kind.Clipboard(QUEUED)),
            ),
        )

    private fun single(tab: TabState) =
        BrowserUiState(
            shell = ShellState(clipboard = Clipboard(ClipboardAction.Copy, ROMS.folder, listOf(ZIP, GBA))),
            panes = mapOf(PaneId.Left to PaneState(listOf(tab))),
        )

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
            compose.onNode(hasText(INTRO.name) and hasClickAction()).requestFocus()
            compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
            compose.waitForIdle()
        }
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/Clipboard_${name}_${style.name.lowercase()}.png",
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
        private val ZIP = Entry("Legend of the Twin Hemispheres (USA).zip", Entry.Kind.File, size = 734_003_200)
        private val GBA = Entry("Pocket Racer Turbo (USA).gba", Entry.Kind.File, size = 16_777_216)
        private val INTRO = Entry("intro.flac", Entry.Kind.File, size = 31_457_280)

        private val ROMS = tab("ROMs", listOf(Entry("PS1", Entry.Kind.Folder), ZIP, GBA))
        private val MUSIC = tab("Music", listOf(Entry("Albums", Entry.Kind.Folder), INTRO))
        private val PRIVATE = tab("data", emptyList()).copy(lock = FolderLock(locked = true))

        private val QUEUED = ClipboardNotice.Queued(ClipboardAction.Copy, count = 2, folder = "Music", skipped = 0)

        private fun tab(
            name: String,
            entries: List<Entry>,
        ) = TabState(backStack = listOf(ROOT, ROOT.child(name)), listing = Listing(entries, complete = true))
    }
}
