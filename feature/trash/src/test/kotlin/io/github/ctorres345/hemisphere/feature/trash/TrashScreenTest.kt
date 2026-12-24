package io.github.ctorres345.hemisphere.feature.trash

import android.content.res.Configuration
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.iso
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.items
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.lost
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.volumes
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.zip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the user sees, presses and lands on with a gamepad, on the real composables. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = PHONE)
class TrashScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val intents = mutableListOf<TrashIntent>()
    private var state by mutableStateOf(TrashSamples.state())
    private var backs = 0
    private lateinit var view: View

    private fun show(mode: InputMode = InputMode.Touch) {
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                view = LocalView.current
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme { TrashScreen(state, ::recordAndReduce, onBack = { backs++ }) }
            }
        }
        compose.waitForIdle()
    }

    private fun recordAndReduce(intent: TrashIntent) {
        intents += intent
        val result =
            when (intent) {
                is TrashIntent.Toggle -> TrashResult.Toggled(intent.item.key)
                is TrashIntent.LongPress -> TrashResult.LongPressed(intent.item.key)
                TrashIntent.ClearSelection -> TrashResult.SelectionCleared
                TrashIntent.DeleteForever -> TrashResult.DeleteAsked
                TrashIntent.EmptyTrash -> TrashResult.EmptyAsked
                TrashIntent.Dismiss, TrashIntent.Confirm -> TrashResult.ConfirmClosed
                else -> return
            }
        state = reduce(state, result)
    }

    private fun row(name: String) = compose.onNode(hasText(name) and hasClickAction())

    private fun press(key: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun longPressAndSettle(name: String) {
        row(name).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
    }

    @Test
    fun `each row says its name, folder, size and date`() {
        show()

        row(zip.name).assertIsDisplayed()
        compose.onNodeWithContentDescription("From Download › ROMs", useUnmergedTree = true).assertIsDisplayed()
        row(lost.name).assertIsDisplayed()
        compose.onNodeWithText("Unknown origin", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `an item from a volume's root names the volume`() {
        show()
        compose.onNodeWithContentDescription("From Internal storage", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `an item of unknown origin turns Restore off and leaves Delete forever on`() {
        show()
        row(zip.name).performClick()
        compose.onNodeWithText("Restore").assertIsEnabled()

        row(lost.name).performClick()
        row(lost.name).assertIsSelected()
        compose.onNodeWithText("Restore").assertIsNotEnabled()
        compose.onNodeWithText("Delete forever").assertIsEnabled().performClick()
        compose.onNodeWithText("Delete forever?").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = HANDHELD)
    fun `on a handheld too, an item of unknown origin turns only Restore off`() =
        `an item of unknown origin turns Restore off and leaves Delete forever on`()

    @Test
    fun `Empty Trash says how much goes, and deletes only on yes`() {
        show()
        compose.onNodeWithText("Empty Trash").performClick()
        val text = "5 items (1.3 GB, not counting folders) will be deleted forever. You can't undo this."
        compose.onNodeWithText(text).assertIsDisplayed()

        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText(text).assertDoesNotExist()
        assertEquals(listOf(TrashIntent.EmptyTrash, TrashIntent.Dismiss), intents)
    }

    @Test
    fun `Back leaves the selection first`() {
        show()
        longPressAndSettle(zip.name)
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        assertEquals(listOf(TrashIntent.LongPress(zip), TrashIntent.ClearSelection), intents)

        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun `an empty Trash says so, and nothing does until Trash is read`() {
        state = TrashSamples.unread
        show()
        compose.onNodeWithText("Trash is empty").assertDoesNotExist()

        state = reduce(state, TrashResult.Listed(emptyList(), volumes))
        compose.onNodeWithText("Trash is empty").assertIsDisplayed()
        compose.onNodeWithText("Empty Trash").assertDoesNotExist()
    }

    @Test
    fun `with a gamepad focus starts on the first item, once Trash is read`() {
        state = TrashSamples.unread
        show(InputMode.Gamepad)
        state = TrashSamples.state()
        row(zip.name).assertIsFocused()
    }

    @Test
    fun `with a gamepad focus starts on Back when Trash is empty`() {
        state = reduce(TrashSamples.unread, TrashResult.Listed(emptyList(), volumes))
        show(InputMode.Gamepad)
        compose.onNodeWithContentDescription("Back").assertIsFocused()
    }

    @Test
    fun `the D-pad reaches the actions from the list, and the dialog starts on Cancel`() {
        show(InputMode.Gamepad)
        press(Key.DirectionCenter)
        row(zip.name).assertIsSelected().assertIsFocused()

        repeat(items.size) { press(Key.DirectionDown) }
        press(Key.DirectionRight)
        compose.onNodeWithText("Delete forever").assertIsFocused()
        confirmStartsOnCancel()
    }

    @Test
    @Config(sdk = [34], qualifiers = HANDHELD)
    fun `on a handheld the D-pad reaches the actions in the app bar`() {
        show(InputMode.Gamepad)
        press(Key.DirectionCenter)
        press(Key.DirectionUp)
        repeat(3) { press(Key.DirectionRight) }
        compose.onNodeWithText("Delete forever").assertIsFocused()
        confirmStartsOnCancel()
    }

    private fun pin(
        portrait: LayoutPin = LayoutPin.Auto,
        landscape: LayoutPin = LayoutPin.Auto,
    ) {
        val settings = Settings(layoutPinPortrait = portrait, layoutPinLandscape = landscape)
        state = reduce(state, TrashResult.SettingsLoaded(settings))
        compose.waitForIdle()
    }

    /** The bar's height, from its first button, which is centered in it: Single is taller than Dual. */
    private fun assertBar(
        expected: Dp,
        button: String = "Leave selection",
    ) {
        val bounds = compose.onNodeWithContentDescription(button).getUnclippedBoundsInRoot()
        assertEquals((expected / 2).value, ((bounds.top + bounds.bottom) / 2).value, ONE_DP)
    }

    /** Whether Restore sits below the first item, not above it in the app bar. */
    private fun actionsAtBottom(): Boolean {
        val restore = compose.onNodeWithText("Restore").assertIsDisplayed().getUnclippedBoundsInRoot()
        return restore.top > row(zip.name).getUnclippedBoundsInRoot().bottom
    }

    @Test
    @Config(sdk = [34], qualifiers = HANDHELD)
    fun `a single pin keeps the app bar and the bottom actions on a wide screen`() {
        state = TrashSamples.state(zip)
        show()
        pin(landscape = LayoutPin.Single)
        assertBar(HemisphereSizes.appBar)
        assertTrue(actionsAtBottom())

        pin(landscape = LayoutPin.Auto)
        assertBar(HemisphereSizes.topBar)
        assertFalse(actionsAtBottom())
    }

    @Test
    fun `a dual pin on a phone keeps the actions at the bottom`() {
        state = TrashSamples.state(zip)
        show()
        pin(portrait = LayoutPin.Dual)

        assertBar(HemisphereSizes.topBar)
        assertTrue(actionsAtBottom())
        compose.onNodeWithText("Restore").performClick()
        assertEquals(listOf<TrashIntent>(TrashIntent.Restore), intents)
        compose.onNodeWithText("Delete forever").assertIsDisplayed().performClick()
        compose.onNodeWithText("Delete forever?").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = HANDHELD)
    fun `the bar follows the pin of the new orientation after a rotation`() {
        fun turnedTo(value: Int) = Configuration(compose.activity.resources.configuration).apply { orientation = value }
        state = TrashSamples.state()
        pin(portrait = LayoutPin.Single, landscape = LayoutPin.Dual)
        var turned by mutableStateOf(turnedTo(Configuration.ORIENTATION_LANDSCAPE))
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides turned) {
                HemisphereTheme { TrashScreen(state, onIntent = {}, onBack = {}) }
            }
        }
        assertBar(HemisphereSizes.topBar, button = "Back")

        turned = turnedTo(Configuration.ORIENTATION_PORTRAIT)
        compose.waitForIdle()
        assertBar(HemisphereSizes.appBar, button = "Back")
    }

    @Test
    fun `nothing shows or takes focus until the saved pin is read`() {
        state = reduce(TrashUiState(), TrashResult.Listed(emptyList(), volumes))
        show(InputMode.Gamepad)
        returnFocus()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        compose.onNodeWithText("Trash is empty").assertDoesNotExist()

        pin()
        compose.onNodeWithContentDescription("Back").assertIsFocused()
    }

    private fun confirmStartsOnCancel() {
        press(Key.DirectionCenter)
        compose.onNodeWithText("Cancel").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(TrashIntent.Dismiss, intents.last())
        assertTrue(TrashIntent.Confirm !in intents)
    }

    @Test
    fun `when the focused row or button goes away, focus goes to the list, then to Back`() {
        show(InputMode.Gamepad)
        state = reduce(TrashSamples.state(zip), TrashResult.Listed(items, volumes))
        compose.waitForIdle()
        compose.onNodeWithText("Restore").requestFocus()
        state = reduce(state, TrashResult.SelectionCleared)
        compose.waitForIdle()
        returnFocus()
        row(zip.name).assertIsFocused()

        state = reduce(state, TrashResult.Listed(items - zip, volumes))
        compose.waitForIdle()
        returnFocus()
        row("notes.txt").assertIsFocused()

        state = reduce(state, TrashResult.Listed(emptyList(), volumes))
        compose.waitForIdle()
        returnFocus()
        compose.onNodeWithContentDescription("Back").assertIsFocused()
        assertTrue(iso !in state.items)
    }

    /** What Android does outside touch mode when the focused view loses its focus. */
    private fun returnFocus() {
        compose.runOnIdle { if (!view.hasFocus()) view.requestFocus(View.FOCUS_DOWN) }
        compose.waitForIdle()
    }
}

/** Rounding to whole pixels. */
private const val ONE_DP = 1f

private const val PHONE = "w411dp-h914dp-port-hdpi"
private const val HANDHELD = "w960dp-h540dp-land-hdpi"
