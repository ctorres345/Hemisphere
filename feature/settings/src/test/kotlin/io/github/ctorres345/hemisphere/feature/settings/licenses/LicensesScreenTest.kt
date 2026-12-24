package io.github.ctorres345.hemisphere.feature.settings.licenses

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.License
import io.github.ctorres345.hemisphere.core.model.LicensedLibrary
import io.github.ctorres345.hemisphere.core.model.Licenses
import io.github.ctorres345.hemisphere.core.model.Settings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the user sees, presses and lands on with a gamepad, over the real reducer. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class LicensesScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val libraries =
        (1..40).map { LicensedLibrary("g:lib$it", "Library $it", "1.$it", listOf(License("License $it", "Terms $it"))) }
    private val longText = (1..200).joinToString("\n\n") { "Paragraph $it" }
    private var state by mutableStateOf(LicensesUiState(Licenses(longText, libraries), settings = Settings.DEFAULT))
    private var backs = 0
    private lateinit var inputModes: InputModeManager

    private val restoration = StateRestorationTester(compose)

    private fun show(mode: InputMode = InputMode.Touch) {
        restoration.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) {
                    inputModes = modes
                    if (mode.showsFocus) modes.requestInputMode(Keyboard)
                }
                HemisphereTheme { LicensesScreen(state, ::reduceIntent, onBack = { backs++ }) }
            }
        }
        compose.waitForIdle()
    }

    private fun reduceIntent(intent: LicensesIntent) {
        state =
            reduce(
                state,
                when (intent) {
                    is LicensesIntent.Open -> LicensesResult.Opened(intent.owner)
                    LicensesIntent.Close -> LicensesResult.Closed
                },
            )
    }

    private fun press(key: Key) {
        compose.onNode(isRoot()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test
    fun `every library shows with its license and version, under the app's own license`() {
        show()

        compose.onNodeWithText("Hemisphere Explorer").assert(hasText("no warranty", substring = true))
        libraries.forEach { library ->
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(library.name))
            compose
                .onNodeWithText(library.name)
                .assert(hasText(library.licenses.single().name))
                .assert(hasText(library.version))
        }
    }

    @Test
    fun `a library opens its license text, and Back returns to the list, then leaves`() {
        show()
        compose.onNodeWithText("Library 2").performClick()
        compose.onNodeWithText("Terms 2").assertIsDisplayed()

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Library 2").assertIsDisplayed()
        assertEquals(0, backs)

        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun `system Back closes a license text`() {
        show()
        compose.onNodeWithText("Hemisphere Explorer").performClick()
        compose.onNodeWithText("Paragraph 1").assertIsDisplayed()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

        compose.onNodeWithText("Library 1").assertIsDisplayed()
    }

    @Test
    fun `the D-pad walks the rows and comes back to the one it opened`() {
        show(InputMode.Gamepad)
        compose.onNodeWithText("Hemisphere Explorer").assertIsFocused()

        repeat(30) { press(Key.DirectionDown) }
        compose.onNodeWithText("Library 30").assertIsFocused()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Terms 30").assertIsDisplayed()
        press(Key.DirectionUp)
        press(Key.DirectionCenter)

        compose.onNodeWithText("Library 30").assertIsFocused()
    }

    @Test
    fun `after a rotation focus is on the row it was on, not the one opened last`() {
        show(InputMode.Gamepad)
        repeat(30) { press(Key.DirectionDown) }
        press(Key.DirectionCenter)
        press(Key.DirectionUp)
        press(Key.DirectionCenter)
        repeat(28) { press(Key.DirectionUp) }
        compose.onNodeWithText("Library 2").assertIsFocused()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Library 2").assertIsFocused()
    }

    @Test
    fun `a rotation that leaves the row out of view scrolls back to it`() {
        show(InputMode.Gamepad)
        repeat(30) { press(Key.DirectionDown) }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Hemisphere Explorer"))
        compose.onNodeWithText("Library 30").assertIsNotDisplayed()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Library 30").assertIsFocused().assertIsDisplayed()
    }

    @Test
    fun `after a scroll by touch the D-pad starts at a row in view, not at Back`() {
        show()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Library 30"))
        compose.onNodeWithText("Hemisphere Explorer").assertDoesNotExist()

        compose.runOnUiThread { inputModes.requestInputMode(Keyboard) }
        press(Key.DirectionDown)

        compose.onNode(isFocused()).assert(hasText("Library", substring = true)).assertIsDisplayed()
    }

    @Test
    fun `the D-pad scrolls a long text to its end and back up to the Back button`() {
        show(InputMode.Gamepad)
        press(Key.DirectionCenter)

        repeat(40) { press(Key.DirectionDown) }
        compose.onNodeWithText("Paragraph 200").assertIsDisplayed()

        repeat(41) { press(Key.DirectionUp) }
        compose.onNodeWithText("Paragraph 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertIsFocused()
    }

    /** The bar's height, from the Back button centered in it: Single is taller than Dual. */
    private fun assertBar(expected: Dp) {
        compose.waitForIdle()
        val back = compose.onNodeWithContentDescription("Back").getUnclippedBoundsInRoot()
        assertEquals((expected / 2).value, ((back.top + back.bottom) / 2).value, ONE_DP)
    }

    private fun pin(settings: Settings) {
        state = reduce(state, LicensesResult.SettingsLoaded(settings))
    }

    @Test
    @Config(sdk = [34], qualifiers = HANDHELD)
    fun `a single pin keeps the app bar on a wide screen`() {
        pin(Settings(layoutPinLandscape = LayoutPin.Single))
        show()
        assertBar(HemisphereSizes.appBar)
        compose.onNodeWithText("Library 2").performClick()
        assertBar(HemisphereSizes.appBar)

        pin(Settings(layoutPinLandscape = LayoutPin.Auto))
        assertBar(HemisphereSizes.topBar)
    }

    @Test
    @Config(sdk = [34], qualifiers = HANDHELD)
    fun `the bar follows the pin of the new orientation after a rotation`() {
        fun turnedTo(value: Int) = Configuration(compose.activity.resources.configuration).apply { orientation = value }
        pin(Settings(layoutPinPortrait = LayoutPin.Single, layoutPinLandscape = LayoutPin.Dual))
        var turned by mutableStateOf(turnedTo(Configuration.ORIENTATION_LANDSCAPE))
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides turned) {
                HemisphereTheme { LicensesScreen(state, onIntent = {}, onBack = {}) }
            }
        }
        assertBar(HemisphereSizes.topBar)

        turned = turnedTo(Configuration.ORIENTATION_PORTRAIT)
        assertBar(HemisphereSizes.appBar)
    }

    @Test
    fun `nothing shows or takes focus until the saved pin is read`() {
        state = state.copy(settings = null)
        show(InputMode.Gamepad)
        press(Key.DirectionDown)
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        compose.onNodeWithText("Hemisphere Explorer").assertDoesNotExist()

        pin(Settings.DEFAULT)
        compose.waitForIdle()
        compose.onNodeWithText("Hemisphere Explorer").assertIsFocused()
    }

    private companion object {
        const val HANDHELD = "w960dp-h540dp-land-hdpi"

        /** Rounding to whole pixels. */
        const val ONE_DP = 1f
    }
}
