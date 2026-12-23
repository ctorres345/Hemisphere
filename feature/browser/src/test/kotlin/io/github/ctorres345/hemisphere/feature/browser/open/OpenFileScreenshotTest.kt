package io.github.ctorres345.hemisphere.feature.browser.open

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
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
 * Goldens of the message for a file no app can open. It has no button, so nothing in it takes gamepad focus.
 * Linux renders only, recorded by CI; see `BrowserScreenshotTest` for how to re-record.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class OpenFileScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-hdpi")
    fun noAppPhone() = capture("phone", PaneLayout.Single)

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-hdpi")
    fun noAppHandheld() = capture("handheld", PaneLayout.Dual)

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(
        name: String,
        layout: PaneLayout,
    ) {
        val state =
            BrowserUiState(
                shell = ShellState(layout = layout),
                panes = PaneId.entries.associateWith { PaneState(listOf(DOWNLOADS)) },
                message = BrowserMessage(1, BrowserMessage.Kind.NotOpened(OpenProblem.NoApp)),
            )
        compose.setContent { HemisphereTheme(style = style) { BrowserScreen(state = state, onIntent = {}) } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/OpenFile_no_app_${name}_${style.name.lowercase()}.png",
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
                            Entry("Floor plan.dwg", Entry.Kind.File, size = 16_777_216),
                            Entry("Holiday photo.jpg", Entry.Kind.File, size = 4_194_304),
                        ),
                        complete = true,
                    ),
            )
    }
}
