package io.github.ctorres345.hemisphere.feature.browser.password

import android.webkit.MimeTypeMap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
import io.github.ctorres345.hemisphere.core.model.FsError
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the password dialog (HEM-135): on a phone after a wrong password, on a handheld with the text shown and
 * the focus on Unlock, and the pane once the dialog was left. Linux renders only, recorded by CI; see
 * `BrowserScreenshotTest` for how to re-record.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class PasswordScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = PHONE)
    fun wrongPhone() =
        capture("wrong_phone", single(INSIDE).asking(refusal = FsError.PasswordNeeded)) {
            compose.onNode(hasSetTextAction()).performTextInput("secret")
        }

    @Test
    @Config(qualifiers = PHONE)
    fun leftPhone() = capture("left_phone", single(INSIDE))

    @Test
    @Config(qualifiers = HANDHELD)
    fun fieldHandheldGamepad() = capture("field_handheld_gamepad", dual().asking(), InputMode.Gamepad)

    @Test
    @Config(qualifiers = HANDHELD)
    fun shownHandheldGamepad() =
        capture("shown_handheld_gamepad", dual().asking(), InputMode.Gamepad) {
            compose.onNode(hasSetTextAction()).performTextInput("secret")
            compose.onNodeWithText("Show password").performClick()
            compose.onNodeWithText("Unlock").requestFocus()
        }

    private fun BrowserUiState.asking(refusal: FsError? = null) =
        copy(
            passwords =
                PasswordState(
                    PasswordPrompt(PaneId.Left, INSIDE.folder, FOLDER.child(ZIP.name), refusal = refusal),
                ),
        )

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
            filePath = "src/test/screenshots/Password_${name}_${style.name.lowercase()}.png",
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
        private val FOLDER = PHONE_STORAGE.root().child("ROMs")

        private val ROMS = TabState(backStack = listOf(FOLDER), listing = Listing(listOf(DISC, ZIP), complete = true))

        private val INSIDE =
            TabState(
                backStack = listOf(FOLDER, FOLDER.child(ZIP.name).insideArchive()),
                listing = Listing(emptyList(), complete = true, error = FsError.PasswordNeeded),
            )
    }
}
