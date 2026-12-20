package io.github.ctorres345.hemisphere.feature.browser

import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.layout.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.keyOf
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of locked folders in Dual, in each theme: the rows in both panes, stepped down in the
 * inactive one and beside checks in the one selecting, and the locked folder open in the inactive pane.
 * Single is in `BrowserScreenshotTest`. Linux renders only, recorded by CI; see there for how to re-record.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class LockedFolderScreenshotTest(
    private val style: ThemeStyle,
) {
    @Test
    fun rows() = capture("rows_dual", left = ANDROID, right = ANDROID)

    @Test
    fun selecting() =
        capture("rows_selecting_dual", ANDROID.copy(selection = setOf(ANDROID.keyOf(folder("media")))), ANDROID)

    @Test
    fun opened() = capture("folder_dual", left = ANDROID, right = DATA)

    /** The lock's stroke on the coarsest pixels, where it could look thin or heavy. */
    @Test
    fun rowsLowDensity() = capture("rows_dual_mdpi", left = ANDROID, right = ANDROID, density = "mdpi")

    private fun capture(
        name: String,
        left: TabState,
        right: TabState,
        density: String = "hdpi",
    ) {
        val uiState =
            BrowserUiState(
                shell = ShellState(activePane = PaneId.Left, layout = PaneLayout.Dual),
                panes = mapOf(PaneId.Left to PaneState(listOf(left)), PaneId.Right to PaneState(listOf(right))),
            )
        RuntimeEnvironment.setQualifiers("w960dp-h540dp-land-$density")
        captureRoboImage(
            filePath = "src/test/screenshots/Locked_${name}_${style.name.lowercase()}.png",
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
            HemisphereTheme(style = style) { BrowserScreen(state = uiState, onIntent = {}) }
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun parameters(): List<Array<Any>> = ThemeStyle.entries.map { arrayOf<Any>(it) }

        private val ROOT = FsPath.root(VolumeId("v"))
        private val ANDROID =
            TabState(
                backStack = listOf(ROOT, ROOT.child("Android")),
                listing = Listing(listOf(folder("data"), folder("media"), folder("obb")), complete = true),
                lock = FolderLock(lockedChildren = setOf("data", "obb")),
            )
        private val DATA =
            TabState(
                backStack = ANDROID.backStack + ANDROID.folder.child("data"),
                listing = Listing(emptyList(), complete = true),
                lock = FolderLock(locked = true),
            )
    }
}
