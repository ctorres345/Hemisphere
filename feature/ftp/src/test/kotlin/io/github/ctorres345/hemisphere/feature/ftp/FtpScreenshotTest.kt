package io.github.ctorres345.hemisphere.feature.ftp

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.platform.app.InstrumentationRegistry
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden images of "Share over Wi-Fi" in each theme, on a phone in touch mode and on a handheld with a gamepad, whose
 * focus shows: off, on, with the password shown, without Wi-Fi, and the folder picker. The goldens are Linux renders
 * recorded by CI, as for the Browser goldens (see `BrowserScreenshotTest`): never commit images recorded on a Mac.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class FtpScreenshotTest(
    private val device: Device,
    private val screen: Screen,
    private val style: ThemeStyle,
) {
    enum class Device(
        val qualifiers: String,
        val prefix: String,
        val input: InputMode,
        val landscapePin: LayoutPin = LayoutPin.Dual,
    ) {
        Phone("w411dp-h914dp-port-hdpi", "Ftp", InputMode.Touch),
        Handheld("w960dp-h540dp-land-hdpi", "Ftp_handheld", InputMode.Gamepad),
        HandheldSingle("w960dp-h540dp-land-hdpi", "Ftp_handheld_single", InputMode.Touch, LayoutPin.Single),
    }

    enum class Screen(
        internal val state: FtpUiState,
    ) {
        Off(FtpSamples.off),
        On(FtpSamples.sharing.copy(password = ShownPassword("k7m2pq9x"))),
        NoWifi(FtpSamples.noWifi),
        Picker(FtpSamples.picking),
    }

    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** The screen's size is set before the rule starts the activity. */
    @get:Rule
    val rules: TestRule =
        RuleChain
            .outerRule { base, _ ->
                object : Statement() {
                    override fun evaluate() {
                        RuntimeEnvironment.setQualifiers(device.qualifiers)
                        // Android gives a button no focus while the screen is in touch mode.
                        InstrumentationRegistry.getInstrumentation().setInTouchMode(device.input == InputMode.Touch)
                        base.evaluate()
                    }
                }
            }.around(compose)

    @Test
    fun ftp() {
        val state = screen.state.copy(settings = screen.state.settings?.copy(layoutPinLandscape = device.landscapePin))
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides device.input) {
                HemisphereTheme(style = style) { FtpScreen(state, onIntent = {}, exits = FtpExits()) }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(
            "src/test/screenshots/${device.prefix}_${screen.name.lowercase()}_${style.name.lowercase()}.png",
            // Exact match, as the Browser goldens.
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
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}-{2}")
        fun parameters(): List<Array<Any>> =
            Device.entries.flatMap { device ->
                Screen.entries.flatMap { screen ->
                    ThemeStyle.entries.map { style -> arrayOf<Any>(device, screen, style) }
                }
            }
    }
}
