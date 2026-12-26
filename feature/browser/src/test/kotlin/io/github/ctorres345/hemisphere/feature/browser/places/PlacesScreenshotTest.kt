package io.github.ctorres345.hemisphere.feature.browser.places

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of Places (prototype artboards "Phone · Single" and "Handheld · Dual"): the open drawer on a
 * phone, the rail on a handheld, collapsed and expanded, and a card that needs a grant; touch and
 * gamepad focus. Linux renders only, recorded by CI; see `BrowserScreenshotTest` for how to re-record.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class PlacesScreenshotTest(
    private val style: ThemeStyle,
) {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun drawerPhone() {
        show(PaneLayout.Single)
        openDrawerWithoutTouch()
        capture("drawer_phone")
    }

    @Test
    fun drawerPhoneGamepad() {
        show(PaneLayout.Single, InputMode.Gamepad)
        openDrawerWithoutTouch()
        capture("drawer_phone_gamepad")
    }

    @Test
    fun needsGrantPhone() {
        show(PaneLayout.Single, access = Volume.Access.NeedsGrant)
        openDrawerWithoutTouch()
        capture("needs_grant_phone")
    }

    @Test
    @Config(qualifiers = HANDHELD)
    fun railHandheld() {
        show(PaneLayout.Dual)
        capture("rail_handheld")
    }

    @Test
    @Config(qualifiers = HANDHELD)
    fun railHandheldTapped() {
        show(PaneLayout.Dual)
        compose.onNodeWithContentDescription("SD card").performClick()
        capture("rail_handheld_expanded")
    }

    @Test
    @Config(qualifiers = HANDHELD)
    fun railHandheldGamepad() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithContentDescription("SD card").requestFocus()
        capture("rail_handheld_gamepad")
    }

    @Test
    @Config(qualifiers = HANDHELD)
    fun needsGrantHandheld() {
        show(PaneLayout.Dual, access = Volume.Access.NeedsGrant)
        compose.onNodeWithContentDescription("Internal storage").performClick()
        capture("needs_grant_handheld")
    }

    @Test
    fun needsStoragePhone() {
        show(PaneLayout.Single, internalAccess = Volume.Access.NeedsGrant)
        openDrawerWithoutTouch()
        capture("needs_storage_phone")
    }

    @Test
    @Config(qualifiers = HANDHELD)
    fun needsStorageHandheldGamepad() {
        show(PaneLayout.Dual, InputMode.Gamepad, internalAccess = Volume.Access.NeedsGrant)
        compose.onNodeWithContentDescription("Grant access to Internal storage").requestFocus()
        capture("needs_storage_handheld_gamepad")
    }

    @Test
    fun bookmarksPhone() {
        show(PlacesSamples.withFolders(PaneLayout.Single))
        openDrawerWithoutTouch()
        capture("bookmarks_phone")
    }

    @Test
    fun bookmarksPhoneGamepad() {
        show(PlacesSamples.withFolders(PaneLayout.Single), InputMode.Gamepad)
        openDrawerWithoutTouch()
        compose.onNodeWithContentDescription("Actions for ROMs").requestFocus()
        capture("bookmarks_phone_gamepad")
    }

    @Test
    @Config(qualifiers = HANDHELD)
    fun bookmarksHandheld() {
        show(PlacesSamples.withFolders(PaneLayout.Dual))
        capture("bookmarks_handheld")
    }

    @Test
    @Config(qualifiers = HANDHELD)
    fun bookmarksHandheldGamepad() {
        show(PlacesSamples.withFolders(PaneLayout.Dual), InputMode.Gamepad)
        compose.onNodeWithContentDescription("ROMs").requestFocus()
        capture("bookmarks_handheld_gamepad")
    }

    @Test
    fun bookmarkGonePhone() {
        show(PlacesSamples.bookmarkGone(PaneLayout.Single))
        capture("bookmark_gone_phone")
    }

    private fun openDrawerWithoutTouch() =
        compose.onNodeWithContentDescription("Places").performSemanticsAction(SemanticsActions.OnClick)

    private fun show(
        layout: PaneLayout,
        mode: InputMode = InputMode.Touch,
        access: Volume.Access = Volume.Access.Ready,
        internalAccess: Volume.Access = Volume.Access.Ready,
    ) = show(PlacesSamples.state(layout, access, internalAccess), mode)

    private fun show(
        state: BrowserUiState,
        mode: InputMode = InputMode.Touch,
    ) = compose.setContent {
        val modes = LocalInputModeManager.current
        LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
        CompositionLocalProvider(LocalInputMode provides mode) {
            HemisphereTheme(style = style) {
                BrowserScreen(state = state, onIntent = {})
            }
        }
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/Places_${name}_${style.name.lowercase()}.png",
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

        private const val HANDHELD = "w960dp-h540dp-land-hdpi"
    }
}
