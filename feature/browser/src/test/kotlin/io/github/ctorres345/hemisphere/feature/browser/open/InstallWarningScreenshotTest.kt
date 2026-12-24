package io.github.ctorres345.hemisphere.feature.browser.open

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.junit4.createComposeRule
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
 * Goldens of the warning before an app file opens on Android 11 while jobs run, with a gamepad's focus on Cancel.
 * Linux renders only, recorded by CI; see `BrowserScreenshotTest` for how to re-record.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class InstallWarningScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-hdpi")
    fun phone() = capture("phone", InputMode.Touch, PaneLayout.Single)

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-hdpi")
    fun handheldGamepad() = capture("handheld_gamepad", InputMode.Gamepad, PaneLayout.Dual)

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(
        name: String,
        mode: InputMode,
        layout: PaneLayout,
    ) {
        // For every window: in touch mode the dialog's buttons take no focus.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(mode == InputMode.Touch)
        val state =
            BrowserUiState(
                shell = ShellState(layout = layout),
                panes = PaneId.entries.associateWith { PaneState(listOf(DOWNLOADS)) },
            )
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme(style = style) {
                    BrowserScreen(state = state, onIntent = {})
                    InstallWarning(onContinue = {}, onDismiss = {})
                }
            }
        }
        compose.waitForIdle()
        // The dialog is a window of its own, so the whole screen is captured.
        captureScreenRoboImage(
            filePath = "src/test/screenshots/InstallWarning_${name}_${style.name.lowercase()}.png",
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

        private val DOWNLOADS =
            TabState(
                backStack = listOf(FsPath.root(VolumeId("v")).child("Download")),
                listing =
                    Listing(
                        listOf(
                            Entry("Manuals", Entry.Kind.Folder),
                            Entry("game.apk", Entry.Kind.File, size = 16_777_216),
                            Entry("Holiday photo.jpg", Entry.Kind.File, size = 4_194_304),
                        ),
                        complete = true,
                    ),
            )
    }
}
