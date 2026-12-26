package io.github.ctorres345.hemisphere.feature.browser.rename

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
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
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.ViewMode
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
 * Goldens of the name dialogs on a phone and on a handheld: a rename to a name already used, a new folder,
 * a new file and a new zip with touch and with a gamepad (after one press Down), and the More menu that opens
 * them, with hidden files shown in the one for a gamepad. They are windows of
 * their own, so the whole screen is captured. Linux renders only, recorded by CI; see
 * `BrowserScreenshotTest` for how to re-record.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class RenameScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = PHONE)
    fun errorPhone() = capture("Rename_error_phone", PaneLayout.Single, TAKEN)

    @Test
    @Config(qualifiers = HANDHELD)
    fun errorHandheld() = capture("Rename_error_handheld", PaneLayout.Dual, TAKEN)

    @Test
    @Config(qualifiers = PHONE)
    fun newFolderPhone() = capture("NewFolder_phone", PaneLayout.Single, NEW_FOLDER)

    @Test
    @Config(qualifiers = HANDHELD)
    fun newFolderHandheld() = capture("NewFolder_handheld", PaneLayout.Dual, NEW_FOLDER)

    @Test
    @Config(qualifiers = PHONE)
    fun newFolderPhoneGamepad() = capture("NewFolder_phone_gamepad", PaneLayout.Single, NEW_FOLDER, InputMode.Gamepad)

    @Test
    @Config(qualifiers = HANDHELD)
    fun newFolderHandheldGamepad() =
        capture("NewFolder_handheld_gamepad", PaneLayout.Dual, NEW_FOLDER, InputMode.Gamepad)

    @Test
    @Config(qualifiers = PHONE)
    fun menuPhone() = capture("NewFolder_menu_phone", PaneLayout.Single, OPEN_MENU)

    @Test
    @Config(qualifiers = HANDHELD)
    fun menuHandheld() = capture("NewFolder_menu_handheld", PaneLayout.Dual, OPEN_MENU)

    @Test
    @Config(qualifiers = PHONE)
    fun menuPhoneGamepad() = capture("NewFolder_menu_phone_gamepad", PaneLayout.Single, OPEN_MENU, InputMode.Gamepad)

    @Test
    @Config(qualifiers = HANDHELD)
    fun menuHandheldGamepad() =
        capture("NewFolder_menu_handheld_gamepad", PaneLayout.Dual, OPEN_MENU, InputMode.Gamepad)

    @Test
    @Config(qualifiers = PHONE)
    fun newFilePhone() = capture("NewFile_phone", PaneLayout.Single, NEW_FILE)

    @Test
    @Config(qualifiers = HANDHELD)
    fun newFileHandheldGamepad() = capture("NewFile_handheld_gamepad", PaneLayout.Dual, NEW_FILE, InputMode.Gamepad)

    @Test
    @Config(qualifiers = PHONE)
    fun compressPhone() = capture("Compress_phone", PaneLayout.Single, COMPRESS)

    @Test
    @Config(qualifiers = HANDHELD)
    fun compressHandheldGamepad() = capture("Compress_handheld_gamepad", PaneLayout.Dual, COMPRESS, InputMode.Gamepad)

    @OptIn(ExperimentalRoborazziApi::class, ExperimentalTestApi::class)
    private fun capture(
        name: String,
        layout: PaneLayout,
        dialog: NameDialog?,
        mode: InputMode = InputMode.Touch,
    ) {
        val gamepad = mode == InputMode.Gamepad
        val tab = ROMS.copy(listing = ROMS.listing.copy(showsHidden = gamepad, view = ViewMode.List))
        // For every window: in touch mode the dialog's buttons take no focus.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(mode == InputMode.Touch)
        val uiState =
            BrowserUiState(
                shell = ShellState(activePane = PaneId.Left, layout = layout),
                panes = PaneId.entries.associateWith { PaneState(listOf(tab)) },
                naming = dialog,
            )
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                HemisphereTheme(style = style) { BrowserScreen(state = uiState, onIntent = {}) }
            }
        }
        compose.waitForIdle()
        if (dialog == OPEN_MENU) {
            compose.onAllNodesWithContentDescription("More actions").onFirst().performClick()
            compose.waitForIdle()
            if (gamepad) compose.onNodeWithText("Show hidden files").requestFocus()
        } else if (gamepad) {
            compose.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.DirectionDown) }
        }
        compose.waitForIdle()
        captureScreenRoboImage(
            filePath = "src/test/screenshots/${name}_${style.name.lowercase()}.png",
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

        private val GBA = Entry("Pocket Racer Turbo (USA).gba", Entry.Kind.File, size = 16_777_216)

        private val ROMS =
            TabState(
                backStack = listOf(FsPath.root(VolumeId("v")).child("ROMs")),
                listing =
                    Listing(
                        listOf(
                            Entry("GBA", Entry.Kind.Folder),
                            Entry("Legend of the Twin Hemispheres (USA).zip", Entry.Kind.File, size = 734_003_200),
                            GBA,
                        ),
                        complete = true,
                        sort = FolderSort.DEFAULT,
                    ),
            )

        private val OPEN_MENU: NameDialog? = null
        private val TAKEN =
            NameDialog(PaneId.Left, ROMS.folder, GBA, name = "Legend of the Twin Hemispheres (USA).zip")
        private val NEW_FOLDER = NameDialog(PaneId.Left, ROMS.folder, entry = null, name = "New folder")
        private val NEW_FILE =
            NameDialog(PaneId.Left, ROMS.folder, entry = null, name = "New file.txt", creates = Entry.Kind.File)
        private val COMPRESS =
            NEW_FILE.copy(name = "ROMs.zip", packs = ROMS.listing.entries.map { LocatedEntry(ROMS.folder, it) })
    }
}
