package io.github.ctorres345.hemisphere.feature.browser.preview

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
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
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesSamples
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of rows with a preview (HEM-145), beside those that keep their type's icon, on a phone in Single and a
 * handheld in Dual, by touch and with the gamepad's focus. Linux renders only, recorded by CI; see
 * `BrowserScreenshotTest` for how to re-record.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class PreviewScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun phone() = capture("phone", PaneLayout.Single, InputMode.Touch)

    @Test
    fun phoneGamepad() = capture("phone_gamepad", PaneLayout.Single, InputMode.Gamepad)

    @Test
    @Config(qualifiers = HANDHELD)
    fun handheld() = capture("handheld", PaneLayout.Dual, InputMode.Touch)

    @Test
    @Config(qualifiers = HANDHELD)
    fun handheldGamepad() = capture("handheld_gamepad", PaneLayout.Dual, InputMode.Gamepad)

    private fun show(
        state: BrowserUiState,
        mode: InputMode,
    ) = compose.setContent {
        val modes = LocalInputModeManager.current
        LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
        CompositionLocalProvider(LocalInputMode provides mode, LocalFilePreviews provides SamplePreviews) {
            HemisphereTheme(style = style) {
                BrowserScreen(state = state, onIntent = {})
            }
        }
    }

    private fun capture(
        name: String,
        layout: PaneLayout,
        mode: InputMode,
    ) {
        val state = PlacesSamples.state(layout)
        show(state.copy(panes = state.panes + (PaneId.Left to PaneState(listOf(PICTURES)))), mode)
        if (mode.showsFocus) compose.onAllNodes(hasText("beach.jpg")).onFirst().requestFocus()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/Preview_${name}_${style.name.lowercase()}.png",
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

        private val PICTURES =
            TabState(
                backStack = listOf(PlacesSamples.home),
                listing =
                    Listing(
                        listOf(
                            "beach.jpg",
                            "broken photo.jpg",
                            "trailer.mp4",
                            "emulator.apk",
                            "manual.pdf",
                        ).map { Entry(it, Entry.Kind.File, size = 2_048_000) },
                        complete = true,
                    ),
            )

        private const val HANDHELD = "w960dp-h540dp-land-hdpi"
    }
}
