package io.github.ctorres345.hemisphere.feature.browser.places

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.layout.PaneLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The drawer and the rail on screen: opening, closing, choosing, and the D-pad. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class PlacesScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val intents = mutableListOf<BrowserIntent>()
    private var trash = 0
    private var settings = 0
    private val sdCard = VolumeId("sd")

    private fun show(
        layout: PaneLayout,
        mode: InputMode = InputMode.Touch,
        access: Volume.Access = Volume.Access.Ready,
    ) {
        val state = PlacesSamples.state(layout, access)
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                if (mode.showsFocus) {
                    val modes = LocalInputModeManager.current
                    LaunchedEffect(modes) { modes.requestInputMode(Keyboard) }
                }
                HemisphereTheme {
                    BrowserScreen(
                        state = state,
                        onIntent = { intents += it },
                        onOpenTrash = { trash++ },
                        onOpenSettings = { settings++ },
                    )
                }
            }
        }
        compose.waitForIdle()
        intents.clear()
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun systemBack() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** Presses the button without a touch, which would take the window out of keyboard focus mode. */
    private fun openDrawerByKey() {
        compose.onNodeWithContentDescription("Places").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun tap(description: String) {
        compose.onNodeWithContentDescription(description).performClick()
        compose.waitForIdle()
    }

    /** A row of Places by its label; the pane's own title can carry the same text. */
    private fun row(label: String) = compose.onNode(hasText(label) and hasClickAction())

    private fun opened() = intents.filterIsInstance<BrowserIntent.OpenPlace>().map { it.volume }

    @Test
    fun `the drawer opens a place and closes`() {
        show(PaneLayout.Single)
        tap("Places")
        assertTrue(BrowserIntent.PlacesShown in intents)

        row("SD card").performClick()

        assertEquals(listOf(sdCard), opened())
        row("SD card").assertDoesNotExist()
    }

    @Test
    fun `a place remembers where the list was`() {
        show(PaneLayout.Single)
        tap("Places")
        row("SD card").performClick()

        val leaving = intents.filterIsInstance<BrowserIntent.OpenPlace>().single().leaving
        assertEquals("entry:Folder:name:Albums", leaving?.firstVisibleRow)
    }

    @Test
    fun `system back closes the drawer`() {
        show(PaneLayout.Single)
        tap("Places")

        systemBack()

        row("SD card").assertDoesNotExist()
        assertTrue(intents.none { it is BrowserIntent.Pane })
    }

    @Test
    fun `Trash and Settings open from the drawer`() {
        show(PaneLayout.Single)
        tap("Places")
        row("Trash").performClick()
        tap("Places")
        row("Settings").performClick()

        assertEquals(1 to 1, trash to settings)
    }

    @Test
    fun `the D-pad stays in the open drawer`() {
        show(PaneLayout.Single, InputMode.Gamepad)
        openDrawerByKey()
        row("Internal storage").assertIsFocused()

        repeat(6) { press(Key.DirectionDown) }
        row("Settings").assertIsFocused()
        press(Key.DirectionRight)
        row("Settings").assertIsFocused()
    }

    @Test
    fun `closing the drawer gives focus back to its button`() {
        show(PaneLayout.Single, InputMode.Gamepad)
        openDrawerByKey()

        systemBack()

        compose.onNodeWithContentDescription("Places").assertIsFocused()
    }

    @Test
    fun `a tap expands the rail, and the next one opens the place`() {
        show(PaneLayout.Dual)
        tap("SD card")
        assertEquals(emptyList<VolumeId>(), opened())
        assertTrue(BrowserIntent.PlacesShown in intents)

        row("SD card").assertIsDisplayed().performClick()

        assertEquals(listOf(sdCard), opened())
        row("SD card").assertDoesNotExist()
    }

    @Test
    fun `a tap outside only closes the expanded rail`() {
        show(PaneLayout.Dual)
        tap("SD card")
        intents.clear()

        compose.onRoot().performTouchInput { click(Offset(width * 0.75f, height * 0.4f)) }

        row("SD card").assertDoesNotExist()
        assertEquals(emptyList<BrowserIntent>(), intents)
    }

    @Test
    fun `the D-pad reaches the rail from a pane, opens a place and lands back in the pane`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithText("Albums").requestFocus()

        press(Key.DirectionLeft)
        row("SD card").assertIsDisplayed()
        row("SD card").requestFocus()
        press(Key.DirectionCenter)

        assertEquals(listOf(sdCard), opened())
        row("SD card").assertDoesNotExist()
        compose.onNodeWithText("Albums").assertIsFocused()
    }

    @Test
    fun `the D-pad leaves the rail to the right, and it collapses`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithText("Albums").requestFocus()
        press(Key.DirectionLeft)

        press(Key.DirectionRight)

        row("SD card").assertDoesNotExist()
    }

    @Test
    fun `a card without a grant offers only Grant access`() {
        show(PaneLayout.Single, access = Volume.Access.NeedsGrant)
        tap("Places")
        row("SD card").assertDoesNotExist()

        row("Grant access to SD card").performClick()

        assertEquals(
            sdCard,
            intents
                .filterIsInstance<BrowserIntent.RequestGrant>()
                .single()
                .volume.id,
        )
    }

    @Test
    fun `a card that is read-only opens, and offers Grant access too`() {
        show(PaneLayout.Single, access = Volume.Access.ReadOnly)
        tap("Places")

        row("SD card").assertIsDisplayed()
        row("Grant access to SD card").assertIsDisplayed()
    }
}
