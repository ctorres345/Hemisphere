package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.test.platform.app.InstrumentationRegistry
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of an empty folder with a gamepad (HEM-157), in each theme. `BrowserScreenshotTest` has it by touch. Linux
 * renders only; see there for how to re-record.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w480dp-h400dp-land-hdpi")
class EmptyFolderScreenshotTest(
    private val style: ThemeStyle,
) {
    /** The folder alone, with the focus on its button. */
    @Test
    fun focused() =
        capture("focused") {
            val button = remember { FocusRequester() }
            LaunchedEffect(Unit) { button.requestFocus() }
            Surface { EmptyFolder(EMPTY, onIntent = {}, button) }
        }

    /** Beside a folder that could not be read. */
    @Test
    @Config(qualifiers = "w960dp-h540dp-land-hdpi")
    fun dual() =
        capture("dual_gamepad") {
            val panes = mapOf(PaneId.Left to PaneState(listOf(EMPTY)), PaneId.Right to PaneState(listOf(FAILED)))
            val shell = ShellState(activePane = PaneId.Left, layout = PaneLayout.Dual)
            BrowserScreen(state = BrowserUiState(shell = shell, panes = panes, volumes = listOf(VOLUME)), onIntent = {})
        }

    private fun capture(
        name: String,
        content: @Composable () -> Unit,
    ) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        captureRoboImage(
            filePath = "src/test/screenshots/Empty_${name}_${style.name.lowercase()}.png",
            // Exact match, as BrowserScreenshotTest. Built here because RoborazziOptions needs the sandbox.
            roborazziOptions =
                RoborazziOptions(
                    compareOptions =
                        RoborazziOptions.CompareOptions(
                            imageComparator = SimpleImageComparator(maxDistance = 0f),
                            changeThreshold = 0f,
                        ),
                ),
        ) {
            CompositionLocalProvider(LocalInputMode provides InputMode.Gamepad) {
                HemisphereTheme(style = style, content = content)
            }
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun parameters(): List<Array<Any>> = ThemeStyle.entries.map { arrayOf<Any>(it) }

        private val VOLUME = Volume(VolumeId("v"), "Internal storage", Volume.Kind.Internal)
        private val ROOT = FsPath.root(VOLUME.id)
        private val EMPTY =
            TabState(listOf(ROOT, ROOT.child("Movies")), listing = Listing(emptyList(), complete = true))
        private val FAILED =
            TabState(
                listOf(ROOT, ROOT.child("Music")),
                listing = Listing(emptyList(), complete = true, FsError.Timeout),
            )
    }
}
