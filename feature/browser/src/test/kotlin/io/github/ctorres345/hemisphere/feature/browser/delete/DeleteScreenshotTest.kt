package io.github.ctorres345.hemisphere.feature.browser.delete

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.platform.app.InstrumentationRegistry
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.domain.files.NoTrashReason
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.ShellState
import io.github.ctorres345.hemisphere.feature.browser.locatedIn
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.keyOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of a delete on a phone and on a handheld, with touch and with a gamepad: the message with Undo, the
 * danger dialog (on a phone for a storage without Trash), and Delete forever in the action bar's More menu. The
 * dialog and the menu are windows of their own, so the whole screen is captured. Linux renders only, recorded by
 * CI; see `BrowserScreenshotTest` for how to re-record.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class DeleteScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = PHONE)
    fun snackbarPhone() = capture("snackbar_phone", single(message = TRASHED))

    @Test
    @Config(qualifiers = PHONE)
    fun snackbarPhoneGamepad() =
        capture("snackbar_phone_gamepad", single(message = TRASHED), InputMode.Gamepad) { downFromLastRow() }

    @Test
    @Config(qualifiers = HANDHELD)
    fun snackbarHandheld() = capture("snackbar_handheld", dual(message = TRASHED))

    @Test
    @Config(qualifiers = HANDHELD)
    fun snackbarHandheldGamepad() =
        capture("snackbar_handheld_gamepad", dual(message = TRASHED), InputMode.Gamepad) {
            compose.onNode(hasText("Undo") and hasClickAction()).requestFocus()
        }

    /** The focused last row ends above the message (HEM-122). */
    @Test
    @Config(qualifiers = HANDHELD)
    fun snackbarLongFolderDual() =
        capture("snackbar_long_folder_dual_gamepad", dual(LONG, TRASHED), InputMode.Gamepad) { focusLastRow() }

    @Test
    @Config(qualifiers = HANDHELD)
    fun snackbarLongFolderSingle() =
        capture("snackbar_long_folder_single_gamepad", single(LONG, TRASHED), InputMode.Gamepad) { focusLastRow() }

    @Test
    @Config(qualifiers = PHONE)
    fun dialogPhone() = capture("danger_dialog_phone", single(deleting = DeleteDialog(WHAT, NoTrashReason.Storage)))

    @Test
    @Config(qualifiers = PHONE)
    fun dialogPhoneGamepad() =
        capture("danger_dialog_phone_gamepad", single(deleting = DeleteDialog(WHAT)), InputMode.Gamepad)

    @Test
    @Config(qualifiers = HANDHELD)
    fun dialogHandheld() = capture("danger_dialog_handheld", dual(deleting = DeleteDialog(WHAT)))

    @Test
    @Config(qualifiers = HANDHELD)
    fun dialogHandheldGamepad() =
        capture("danger_dialog_handheld_gamepad", dual(deleting = DeleteDialog(WHAT)), InputMode.Gamepad)

    @Test
    @Config(qualifiers = PHONE)
    fun menuPhone() =
        capture("menu_phone", single(tab = ROMS.copy(selection = setOf(ROMS.keyOf(GBA))))) {
            compose.onNode(hasText("More") and hasClickAction()).performClick()
        }

    private fun single(
        tab: TabState = ROMS,
        message: BrowserMessage? = null,
        deleting: DeleteDialog? = null,
    ) = BrowserUiState(
        panes = mapOf(PaneId.Left to PaneState(listOf(tab))),
        message = message,
        deleting = deleting,
    )

    private fun dual(
        tab: TabState = ROMS,
        message: BrowserMessage? = null,
        deleting: DeleteDialog? = null,
    ) = BrowserUiState(
        shell = ShellState(layout = PaneLayout.Dual),
        panes = PaneId.entries.associateWith { PaneState(listOf(tab)) },
        message = message,
        deleting = deleting,
    )

    private fun downFromLastRow() {
        compose.onNode(hasText(GBA.name) and hasClickAction()).requestFocus()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
    }

    private fun focusLastRow() {
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(LONG.listing.entries.lastIndex)
        val name =
            LONG.listing.entries
                .last()
                .name
        compose.onNode(hasText(name) and hasClickAction()).requestFocus()
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(
        name: String,
        uiState: BrowserUiState,
        mode: InputMode = InputMode.Touch,
        act: () -> Unit = {},
    ) {
        // For every window: in touch mode the dialog's buttons take no focus.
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
            filePath = "src/test/screenshots/Delete_${name}_${style.name.lowercase()}.png",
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

        private val ZIP = Entry("Legend of the Twin Hemispheres (USA).zip", Entry.Kind.File, size = 734_003_200)
        private val GBA = Entry("Pocket Racer Turbo (USA).gba", Entry.Kind.File, size = 16_777_216)

        private val ROMS =
            TabState(
                backStack = listOf(FsPath.root(VolumeId("v")).child("ROMs")),
                listing = Listing(listOf(Entry("PS1", Entry.Kind.Folder), ZIP, GBA), complete = true),
            )

        private val LONG =
            ROMS.copy(
                listing =
                    Listing(
                        List(30) { Entry("Save %02d.srm".format(it + 1), Entry.Kind.File, size = 8_192) },
                        complete = true,
                    ),
            )

        private val WHAT = Deletion(PaneId.Left, ROMS.folder, listOf(ZIP, GBA).locatedIn(ROMS.folder))
        private val TRASHED = BrowserMessage(1, BrowserMessage.Kind.Delete(DeleteNotice.Trashed(count = 3, JobId(1))))
    }
}
