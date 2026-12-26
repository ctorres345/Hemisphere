package io.github.ctorres345.hemisphere.feature.browser.search

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesSamples
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of a search (HEM-141): while it runs, its results and one without any, on a phone in Single and in the active
 * pane of a handheld in Dual, by touch and with the gamepad's focus. Linux renders only, recorded by CI; see
 * `BrowserScreenshotTest` for how to re-record.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SearchScreenshotTest(
    private val style: ThemeStyle,
    private val mode: InputMode,
) {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(qualifiers = PHONE)
    fun `typing on a phone`() = capture("typing_phone", PaneLayout.Single, TYPING)

    @Test
    @Config(qualifiers = HANDHELD)
    fun `typing on a handheld`() = capture("typing_handheld", PaneLayout.Dual, TYPING)

    @Test
    @Config(qualifiers = PHONE)
    fun `results on a phone`() = capture("results_phone", PaneLayout.Single, RESULTS, focused = "ROMs")

    @Test
    @Config(qualifiers = HANDHELD)
    fun `results on a handheld`() = capture("results_handheld", PaneLayout.Dual, RESULTS, focused = "ROMs")

    @Test
    @Config(qualifiers = PHONE)
    fun `no results on a phone`() = capture("nothing_phone", PaneLayout.Single, NOTHING)

    @Test
    @Config(qualifiers = HANDHELD)
    fun `no results on a handheld`() = capture("nothing_handheld", PaneLayout.Dual, NOTHING)

    /** The gamepad's focus is on the row [focused], else in the field, which has the cursor by touch too. */
    private fun capture(
        name: String,
        layout: PaneLayout,
        search: SearchState,
        focused: String? = null,
    ) {
        val nested = PlacesSamples.nested(layout)
        val pane = nested.panes.getValue(PaneId.Left)
        val state = nested.copy(panes = nested.panes + (PaneId.Left to pane.withTab(pane.tab.withSearch(search))))
        compose.setContent {
            val modes = LocalInputModeManager.current
            LaunchedEffect(modes) { if (mode == InputMode.Gamepad) modes.requestInputMode(Keyboard) }
            CompositionLocalProvider(LocalInputMode provides mode) {
                HemisphereTheme(style = style) { BrowserScreen(state = state, onIntent = {}) }
            }
        }
        if (focused == null) {
            compose.onNode(hasSetTextAction()).requestFocus()
        } else if (mode == InputMode.Gamepad) {
            compose.onNode(hasText(focused) and hasText("SD card")).requestFocus()
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/Search_${name}_${mode.name.lowercase()}_${style.name.lowercase()}.png",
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
        private const val PHONE = "w411dp-h914dp-port-hdpi"
        private const val HANDHELD = "w960dp-h540dp-land-hdpi"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1}")
        fun parameters(): List<Array<Any>> =
            ThemeStyle.entries.flatMap { style ->
                listOf(InputMode.Touch, InputMode.Gamepad).map { arrayOf<Any>(style, it) }
            }

        private val roms = PlacesSamples.home.child("Download").child("ROMs")
        private val card = FsPath.root(VolumeId("sd"))
        private val FOUND =
            listOf(
                LocatedEntry(roms, Entry("Pocket Racer Turbo (USA).gba", Entry.Kind.File, size = 16_777_216)),
                LocatedEntry(roms.child("PS1"), Entry("Racer 64 (Europe).zip", Entry.Kind.File, size = 734_003_200)),
            )
        private val TYPING = SearchState(text = "rac", results = FOUND, running = true)
        private val RESULTS =
            SearchState(
                text = "ro",
                everywhere = true,
                results =
                    listOf(
                        LocatedEntry(PlacesSamples.home.child("Download"), Entry("ROMs", Entry.Kind.Folder)),
                        LocatedEntry(card, Entry("ROMs", Entry.Kind.Folder)),
                        LocatedEntry(
                            card
                                .child("Backups")
                                .child("Handheld")
                                .child("December")
                                .child("Save states and pictures"),
                            Entry(
                                "Robot Rally (Japan) (Rev 2) with a long name.zip",
                                Entry.Kind.File,
                                size = 8_388_608,
                            ),
                        ),
                    ),
            )
        private val NOTHING = SearchState(text = "racer 65")
    }
}
