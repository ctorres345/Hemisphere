package io.github.ctorres345.hemisphere.feature.settings

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

/** Each chip and swatch on the screen sends its own intent, and the saved values show selected. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val sent = mutableListOf<SettingsIntent>()

    private fun show(
        settings: Settings,
        input: InputMode = InputMode.Touch,
        device: SettingsDevice = SettingsDevice(version = "0.1.0"),
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides input) {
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
        pick("Portrait", "Dual")
        pick("Landscape", "Single")
        pick("Face buttons", "Nintendo")
        pick("Show folders as", "Grid")
        pick("Keep deleted files", "90 days")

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
        compose.onNodeWithText("Portrait").assert(hasText("Auto"))
        compose.onNodeWithText("Landscape").assert(hasText("Single"))
        compose.onNodeWithText("Face buttons").assert(hasText("Xbox"))
        compose.onNodeWithText("Keep deleted files").assert(hasText("7 days"))
    }

    @Test
    fun `Auto names the layout it picks for the connected pad`() {
        show(Settings.DEFAULT, device = SettingsDevice("0.1.0", autoFaceButtons = FaceButtonLayout.Nintendo))

        compose.onNodeWithText("Face buttons").assert(hasText("Auto (Nintendo)"))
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

        compose.onAllNodesWithText("Single").filterToOne(isSelected()).assertExists()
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
        const val HANDHELD = "w960dp-h540dp-land"

        /** Rounding to whole pixels. */
        const val HALF_DP = 0.5f

        const val SAVE_FAILED = "Couldn't save the setting"

        /** Longer than a short snackbar and its fade. */
        const val SNACKBAR_GONE_MS = 10_000L
    }
}
