package io.github.ctorres345.hemisphere.feature.browser.archive

import android.webkit.MimeTypeMap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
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
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.insideArchive
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.ShellState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.keyOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the inside of an archive (HEM-134), on a phone and with a gamepad on a handheld, of the menu of a disc
 * image, and of an archive that cannot be read. Linux renders only, recorded by CI; see `BrowserScreenshotTest` for
 * how to re-record.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class LookInsideScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = PHONE)
    fun insidePhone() = capture("phone", single(INSIDE))

    @Test
    @Config(qualifiers = PHONE)
    fun selectedPhone() = capture("selected_phone", single(INSIDE.copy(selection = setOf(INSIDE.keyOf(SAVE)))))

    @Test
    @Config(qualifiers = PHONE)
    fun errorPhone() = capture("error_phone", single(INSIDE.copy(listing = UNKNOWN_KIND)))

    @Test
    @Config(qualifiers = HANDHELD)
    fun insideHandheldGamepad() =
        capture("handheld_gamepad", dual(), InputMode.Gamepad) {
            compose.onNode(hasText(SAVE.name) and hasClickAction()).requestFocus()
        }

    @Test
    @Config(qualifiers = HANDHELD)
    fun discMenuHandheldGamepad() =
        capture("disc_menu_handheld_gamepad", dual(), InputMode.Gamepad) {
            val row = compose.onNode(hasText(DISC.name) and hasClickAction())
            row.requestFocus()
            row.performMouseInput { rightClick() }
            compose.waitForIdle()
            compose.onNode(hasText("Look inside") and hasClickAction()).requestFocus()
        }

    private fun single(tab: TabState) =
        BrowserUiState(panes = mapOf(PaneId.Left to PaneState(listOf(tab))), volumes = listOf(PHONE_STORAGE))

    private fun dual() =
        BrowserUiState(
            shell = ShellState(layout = PaneLayout.Dual),
            panes = mapOf(PaneId.Left to PaneState(listOf(INSIDE)), PaneId.Right to PaneState(listOf(ROMS))),
            volumes = listOf(PHONE_STORAGE),
        )

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(
        name: String,
        uiState: BrowserUiState,
        mode: InputMode = InputMode.Touch,
        act: () -> Unit = {},
    ) {
        // Android knows this type; Robolectric does only once it is added.
        shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("zip", "application/zip")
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
            filePath = "src/test/screenshots/LookInside_${name}_${style.name.lowercase()}.png",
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

        private val PHONE_STORAGE = Volume(VolumeId("v"), "Internal storage", Volume.Kind.Internal)
        private val DISC = Entry("Moon Harbor (Europe).iso", Entry.Kind.File, size = 734_003_200)
        private val ZIP = Entry("Saves 2026.zip", Entry.Kind.File, size = 1_048_576)
        private val SAVE = Entry("Pocket Racer Turbo.sav", Entry.Kind.File, size = 131_072)
        private val FOLDER = PHONE_STORAGE.root().child("ROMs")

        private val ROMS = TabState(backStack = listOf(FOLDER), listing = Listing(listOf(DISC, ZIP), complete = true))

        private val UNKNOWN_KIND = Listing(emptyList(), complete = true, error = FsError.Unsupported)

        private val INSIDE =
            TabState(
                backStack = listOf(FOLDER, FOLDER.child(ZIP.name).insideArchive()),
                listing =
                    Listing(
                        listOf(
                            Entry("GBA", Entry.Kind.Folder),
                            Entry("SNES", Entry.Kind.Folder),
                            SAVE,
                            Entry("read me.txt", Entry.Kind.File, size = 512),
                        ),
                        complete = true,
                    ),
            )
    }
}
