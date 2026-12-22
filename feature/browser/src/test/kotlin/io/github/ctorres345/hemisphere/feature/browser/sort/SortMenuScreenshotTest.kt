package io.github.ctorres345.hemisphere.feature.browser.sort

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.VolumeId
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
 * Goldens of the open sort menu, by size and descending: from the app bar on a phone, and from the active
 * pane's header on a handheld in Dual. The menu is its own window, so the whole screen is captured.
 * Linux renders only, recorded by CI; see `BrowserScreenshotTest` for how to re-record.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class SortMenuScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-hdpi")
    fun phone() = capture("phone", PaneLayout.Single)

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-hdpi")
    fun handheld() = capture("handheld", PaneLayout.Dual)

    @OptIn(ExperimentalRoborazziApi::class) // captureScreenRoboImage
    private fun capture(
        name: String,
        layout: PaneLayout,
    ) {
        val uiState =
            BrowserUiState(
                shell = ShellState(activePane = PaneId.Left, layout = layout),
                panes = PaneId.entries.associateWith { PaneState(listOf(ROMS)) },
            )
        compose.setContent {
            HemisphereTheme(style = style) { BrowserScreen(state = uiState, onIntent = {}) }
        }
        compose.onAllNodesWithContentDescription("Sort").onFirst().performClick()
        compose.waitForIdle()
        captureScreenRoboImage(
            filePath = "src/test/screenshots/SortMenu_${name}_${style.name.lowercase()}.png",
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

        private val ROMS =
            TabState(
                backStack = listOf(FsPath.root(VolumeId("v")).child("ROMs")),
                listing =
                    Listing(
                        listOf(
                            Entry("GBA", Entry.Kind.Folder),
                            Entry("Legend of the Twin Hemispheres (USA).zip", Entry.Kind.File, size = 734_003_200),
                            Entry("Pocket Racer Turbo (USA).gba", Entry.Kind.File, size = 16_777_216),
                        ),
                        complete = true,
                        sort = FolderSort(FolderSort.Field.Size, descending = true),
                    ),
            )
    }
}
