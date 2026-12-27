package io.github.ctorres345.hemisphere.feature.settings

import android.content.res.Configuration
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.FaceButtonLayout
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.model.Accent
import io.github.ctorres345.hemisphere.core.model.FaceButtons
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.ThemeSetting
import io.github.ctorres345.hemisphere.core.model.ViewMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Each choice and swatch on the screen sends its own intent, and the saved values show selected. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val sent = mutableListOf<SettingsIntent>()

    @OptIn(ExperimentalComposeUiApi::class)
    private fun show(
        settings: Settings,
        input: InputMode = InputMode.Touch,
        device: SettingsDevice = SettingsDevice(version = "0.1.0"),
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides input) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (input.showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme {
                    SettingsScreen(
                        state = SettingsUiState(settings = settings),
                        device = device,
                        onIntent = { sent += it },
                        exits = SettingsExits(onBack = {}, onOpenLicenses = {}),
                    )
                }
            }
        }
    }

    @Test
    fun `a gamepad starts on the saved theme`() {
        show(Settings(theme = ThemeSetting.Light), input = InputMode.Gamepad)

        compose.onNodeWithText("Light").assertIsFocused()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h914dp")
    fun `the D-pad reaches every setting`() {
        show(Settings(theme = ThemeSetting.FollowSystem), input = InputMode.Gamepad)

        listOf("Light", "Dark", "AMOLED").forEach { theme ->
            pressKey(Key.DirectionRight)
            compose.onNodeWithText(theme).assertIsFocused()
        }
        repeat(3) { pressKey(Key.DirectionLeft) }
        // Teal is under System.
        pressKey(Key.DirectionDown)
        pressKey(Key.DirectionLeft)
        Accent.entries.forEachIndexed { index, accent ->
            if (index > 0) pressKey(Key.DirectionRight)
            compose.onNodeWithContentDescription(accent.name).assertIsFocused()
        }
        assertRowsBelow()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h640dp", fontScale = 2f)
    fun `the D-pad reaches every setting with large text`() {
        show(Settings(theme = ThemeSetting.FollowSystem), input = InputMode.Gamepad)

        // Two columns: right, down, then back left.
        listOf(
            "Light" to Key.DirectionRight,
            "AMOLED" to Key.DirectionDown,
            "Dark" to Key.DirectionLeft,
        ).forEach { (theme, key) ->
            pressKey(key)
            compose.onNodeWithText(theme).assertIsFocused().assertIsDisplayed()
        }
        // The swatches take two lines here.
        repeat(2) { pressKey(Key.DirectionDown) }
        assertRowsBelow()
    }

    private fun assertRowsBelow() {
        listOf(
            "Portrait",
            "Landscape",
            "Face buttons",
            "Show folders as",
            "Keep deleted files for",
            "Open-source licenses",
        ).forEach { row ->
            pressKey(Key.DirectionDown)
            compose.onNodeWithText(row).assertIsFocused().assertIsDisplayed()
        }
    }

    @OptIn(ExperimentalTestApi::class)
    private fun pressKey(key: Key) {
        compose.onNode(isRoot()).performKeyInput { pressKey(key) }
    }

    @Test
    fun `touch focuses nothing at start`() {
        show(Settings(theme = ThemeSetting.Light))

        compose.onNodeWithText("Light").assertIsNotFocused()
    }

    @Test
    fun `back from the licenses a gamepad goes on from their row`() {
        var opened = 0
        val tester = StateRestorationTester(compose)
        tester.setContent {
            CompositionLocalProvider(LocalInputMode provides InputMode.Gamepad) {
                HemisphereTheme {
                    SettingsScreen(
                        state = SettingsUiState(settings = Settings.DEFAULT),
                        device = SettingsDevice(version = "0.1.0"),
                        onIntent = {},
                        exits = SettingsExits(onBack = {}, onOpenLicenses = { opened++ }),
                    )
                }
            }
        }
        press("Open-source licenses")
        assertEquals(1, opened)

        tester.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Open-source licenses").assertIsFocused().assertIsDisplayed()
    }

    private fun press(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
    }

    /** Opens a picker row by its title and picks a choice in it. */
    private fun pick(
        row: String,
        choice: String,
    ) {
        press(row)
        compose.onNodeWithText(choice).performClick()
    }

    @Test
    fun `each choice sends its intent`() {
        show(Settings.DEFAULT)

        press("AMOLED")
        compose.onNodeWithContentDescription("Violet").performScrollTo().performClick()
        pick("Portrait", "Two panes")
        pick("Landscape", "One pane")
        pick("Face buttons", "Nintendo")
        pick("Show folders as", "Grid")
        pick("Keep deleted files for", "90 days")

        assertEquals(
            listOf(
                SettingsIntent.ThemeChosen(ThemeSetting.AMOLED),
                SettingsIntent.AccentChosen(Accent.Violet),
                SettingsIntent.LayoutPinChosen(Orientation.Portrait, LayoutPin.Dual),
                SettingsIntent.LayoutPinChosen(Orientation.Landscape, LayoutPin.Single),
                SettingsIntent.FaceButtonsChosen(FaceButtons.Nintendo),
                SettingsIntent.ViewModeChosen(ViewMode.Grid),
                SettingsIntent.TrashRetentionChosen(90),
            ),
            sent,
        )
    }

    @Test
    fun `the saved values show`() {
        show(
            Settings(
                theme = ThemeSetting.Dark,
                accent = Accent.Pink,
                layoutPinLandscape = LayoutPin.Single,
                faceButtons = FaceButtons.Xbox,
                trashRetentionDays = 7,
            ),
        )

        compose.onNodeWithText("Dark").assertIsSelected()
        compose.onNodeWithContentDescription("Pink").assertIsSelected()
        compose.onNodeWithText("Portrait").assert(hasText("Automatic"))
        compose.onNodeWithText("Landscape").assert(hasText("One pane"))
        compose.onNodeWithText("Face buttons").assert(hasText("Xbox"))
        compose.onNodeWithText("Keep deleted files for").assert(hasText("7 days"))
    }

    @Test
    fun `Auto names the layout it picks for the connected pad`() {
        show(Settings.DEFAULT, device = SettingsDevice("0.1.0", autoFaceButtons = FaceButtonLayout.Nintendo))

        compose.onNodeWithText("Face buttons").assert(hasText("Automatic (Nintendo)"))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h914dp")
    fun `the themes stand in one line when their names fit`() {
        show(Settings.DEFAULT)

        assertEquals(1, themeLines().size)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h640dp", fontScale = 2f)
    fun `large text puts the themes on more lines`() {
        show(Settings.DEFAULT)

        assertTrue(themeLines().toString(), themeLines().size > 1)
    }

    private fun themeLines(): Set<Dp> =
        listOf(
            "System",
            "Light",
            "Dark",
            "AMOLED",
        ).map { compose.onNodeWithText(it).getUnclippedBoundsInRoot().top }.toSet()

    @Test
    fun `columns go from all to two to one`() {
        assertEquals(4, columnsFor(count = 4, widest = 22, gap = 4, width = 100))
        assertEquals(2, columnsFor(count = 4, widest = 23, gap = 4, width = 100))
        assertEquals(1, columnsFor(count = 4, widest = 49, gap = 4, width = 100))
    }

    /** The screen over the real reducer, starting with one failed save. */
    private fun failing(): Pair<StateRestorationTester, () -> Unit> {
        var state by mutableStateOf(reduce(SettingsUiState(Settings.DEFAULT), SettingsResult.SaveFailed))
        val tester = StateRestorationTester(compose)
        tester.setContent {
            HemisphereTheme {
                SettingsScreen(
                    state = state,
                    device = SettingsDevice(version = "0.1.0"),
                    onIntent = {
                        if (it is SettingsIntent.SaveErrorShown) {
                            state = reduce(state, SettingsResult.SaveErrorCleared(it.number))
                        }
                    },
                    exits = SettingsExits(onBack = {}, onOpenLicenses = {}),
                )
            }
        }
        return tester to { state = reduce(state, SettingsResult.SaveFailed) }
    }

    @Test
    fun `a failed save shows the snackbar once`() {
        val (tester, _) = failing()
        compose.onNodeWithText(SAVE_FAILED).assertIsDisplayed()

        tester.emulateSavedInstanceStateRestore()

        compose.onNodeWithText(SAVE_FAILED).assertDoesNotExist()
    }

    @Test
    fun `a second failed save shows the snackbar again`() {
        val (_, failAgain) = failing()
        compose.mainClock.advanceTimeBy(SNACKBAR_GONE_MS)
        compose.onNodeWithText(SAVE_FAILED).assertDoesNotExist()

        failAgain()

        compose.onNodeWithText(SAVE_FAILED).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    fun `the last row can be scrolled clear of the snackbar`() {
        failing()

        compose.onNodeWithText("Open-source licenses").performScrollTo()

        val row = compose.onNodeWithText("Open-source licenses").getUnclippedBoundsInRoot()
        val snackbar = compose.onNodeWithText(SAVE_FAILED).getUnclippedBoundsInRoot()
        assertTrue("row $row, snackbar $snackbar", row.bottom <= snackbar.top)
    }

    @Test
    fun `a picker marks the saved choice`() {
        show(Settings(layoutPinLandscape = LayoutPin.Single))

        press("Landscape")

        compose.onAllNodesWithText("One pane").filterToOne(isSelected()).assertExists()
    }

    /** The bar's height, from the Back button centered in it: Single is taller than Dual. */
    private fun assertBar(expected: Dp) {
        val back = compose.onNodeWithContentDescription("Back").getUnclippedBoundsInRoot()
        val center = (back.top + back.bottom) / 2
        assertEquals((expected / 2).value, center.value, HALF_DP)
    }

    @Test
    @Config(qualifiers = HANDHELD)
    fun `a single pin keeps the app bar on a wide screen`() {
        var settings by mutableStateOf(Settings(layoutPinLandscape = LayoutPin.Single))
        compose.setContent { HemisphereTheme { Screen(settings) } }
        assertBar(HemisphereSizes.appBar)

        settings = Settings(layoutPinLandscape = LayoutPin.Auto)

        compose.waitForIdle()
        assertBar(HemisphereSizes.topBar)
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port")
    fun `a dual pin shows the lower bar on a phone`() {
        show(Settings(layoutPinPortrait = LayoutPin.Dual))

        assertBar(HemisphereSizes.topBar)
    }

    @Test
    @Config(qualifiers = HANDHELD)
    fun `the bar follows the pin of the new orientation after a rotation`() {
        val portrait = Configuration().apply { orientation = Configuration.ORIENTATION_PORTRAIT }
        val landscape = Configuration().apply { orientation = Configuration.ORIENTATION_LANDSCAPE }
        var turned by mutableStateOf(landscape)
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides turned) {
                HemisphereTheme {
                    Screen(Settings(layoutPinPortrait = LayoutPin.Single, layoutPinLandscape = LayoutPin.Dual))
                }
            }
        }
        assertBar(HemisphereSizes.topBar)

        turned = portrait

        compose.waitForIdle()
        assertBar(HemisphereSizes.appBar)
    }

    @Test
    fun `no bar shows before the saved pin is read`() {
        compose.setContent { HemisphereTheme { Screen(settings = null) } }

        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
    }

    @Composable
    private fun Screen(settings: Settings?) {
        SettingsScreen(
            state = SettingsUiState(settings = settings),
            device = SettingsDevice(version = "0.1.0"),
            onIntent = {},
            exits = SettingsExits(onBack = {}, onOpenLicenses = {}),
        )
    }

    private companion object {
        val THEMES = listOf("System", "Light", "Dark", "AMOLED")

        const val HANDHELD = "w960dp-h540dp-land"

        /** Rounding to whole pixels. */
        const val HALF_DP = 0.5f

        const val SAVE_FAILED = "Couldn't save the setting"

        /** Longer than a short snackbar and its fade. */
        const val SNACKBAR_GONE_MS = 10_000L
    }
}
