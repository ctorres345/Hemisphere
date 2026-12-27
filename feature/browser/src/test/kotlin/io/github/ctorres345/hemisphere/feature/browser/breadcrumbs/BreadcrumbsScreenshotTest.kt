package io.github.ctorres345.hemisphere.feature.browser.breadcrumbs

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.requestFocus
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Volume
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the breadcrumbs (prototype artboards "Phone · Single" and "Handheld · Dual"): a short path, a
 * long one scrolled to its end, one the app has no grant for, and one with gamepad focus. On the handheld
 * the right pane shows the inactive look. Linux renders only, recorded by CI; see `BrowserScreenshotTest`
 * for how to re-record.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class BreadcrumbsScreenshotTest(
    private val device: Device,
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createComposeRule()

    enum class Device(
        val qualifiers: String,
        val layout: PaneLayout,
    ) {
        Phone("w411dp-h914dp-port-hdpi", PaneLayout.Single),
        Handheld("w960dp-h540dp-land-hdpi", PaneLayout.Dual),
    }

    @Test
    fun short() = capture("short", SHORT)

    @Test
    fun longScrolledEnd() = capture("long_scrolled_end", LONG)

    @Test
    fun noGrant() = capture("no_grant", SHORT, access = Volume.Access.NeedsGrant)

    /** The row alone, with a gamepad's focus on its second crumb. */
    @Test
    fun focused() {
        RuntimeEnvironment.setQualifiers(device.qualifiers)
        compose.setContent {
            CompositionLocalProvider(
                LocalInputMode provides InputMode.Gamepad,
                LocalInputModeManager provides KeyboardMode,
            ) {
                HemisphereTheme(style = style) {
                    Surface {
                        Breadcrumbs(
                            HeaderInfo(crumbsOf(SHORT, VOLUME), VOLUME.kind, items = 2),
                            onOpen = {},
                            onPathCopied = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Download").requestFocus()
        compose.onRoot().captureRoboImage(path("focused"), roborazziOptions = exactMatch())
    }

    private fun capture(
        name: String,
        folder: FsPath,
        access: Volume.Access = Volume.Access.Ready,
    ) {
        val uiState =
            BrowserUiState(
                shell = ShellState(activePane = PaneId.Left, layout = device.layout),
                panes = PaneId.entries.associateWith { pane(folder) },
                volumes = listOf(VOLUME.copy(access = access)),
            )
        RuntimeEnvironment.setQualifiers(device.qualifiers)
        captureRoboImage(path(name), roborazziOptions = exactMatch()) {
            HemisphereTheme(style = style) { BrowserScreen(state = uiState, onIntent = {}) }
        }
    }

    private fun path(name: String) =
        "src/test/screenshots/Breadcrumbs_${name}_${device.name.lowercase()}_${style.name.lowercase()}.png"

    /** As BrowserScreenshotTest. A function, because RoborazziOptions needs the Robolectric sandbox. */
    private fun exactMatch() =
        RoborazziOptions(
            compareOptions =
                RoborazziOptions.CompareOptions(
                    imageComparator = SimpleImageComparator(maxDistance = 0f),
                    changeThreshold = 0f,
                ),
        )

    private fun pane(folder: FsPath) =
        PaneState(listOf(TabState(backStack = listOf(folder), listing = Listing(ENTRIES, complete = true))))

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}")
        fun parameters(): List<Array<Any>> =
            Device.entries.flatMap { device -> ThemeStyle.entries.map { style -> arrayOf<Any>(device, style) } }

        private val VOLUME = Volume(VolumeId("v"), "Internal storage", Volume.Kind.Internal)
        private val SHORT = FsPath.root(VOLUME.id).child("Download").child("ROMs")
        private val LONG =
            SHORT
                .child("Nintendo - Game Boy Advance")
                .child("Translations and patches")
                .child("Work in progress")
                .child("2026")

        private val ENTRIES =
            listOf(
                Entry("GBA", Entry.Kind.Folder),
                Entry("Legend of the Twin Hemispheres (USA).zip", Entry.Kind.File, size = 2_048_000),
            )
    }
}
