package io.github.ctorres345.hemisphere.feature.crash

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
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
 * Goldens of the crash report: on a phone with touch, on a handheld with a gamepad, whose focus ring shows, and on a
 * short handheld. Linux renders only, recorded by CI: see docs/agents/screenshot-goldens.md.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class CrashReportScreenshotTest(
    private val device: Device,
    private val style: ThemeStyle,
) {
    enum class Device(
        val qualifiers: String,
        val input: InputMode,
        val fileName: String,
    ) {
        Phone("w411dp-h914dp-port-hdpi", InputMode.Touch, "phone"),
        Handheld("w960dp-h540dp-land-hdpi", InputMode.Gamepad, "handheld"),
        ShortHandheld("w640dp-h360dp-land-xhdpi", InputMode.Gamepad, "handheld_short"),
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
    fun report() {
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides device.input) {
                HemisphereTheme(style = style) { CrashReportDialog(CrashUiState(CrashSamples.report), onIntent = {}) }
            }
        }
        compose.waitForIdle()
        captureScreenWithDialogs("CrashReport_${device.fileName}_${style.name.lowercase()}")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreenWithDialogs(name: String) =
        captureScreenRoboImage(
            filePath = "src/test/screenshots/$name.png",
            roborazziOptions =
                RoborazziOptions(
                    compareOptions =
                        RoborazziOptions.CompareOptions(
                            imageComparator = SimpleImageComparator(maxDistance = 0f),
                            changeThreshold = 0f,
                        ),
                ),
        )

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}")
        fun parameters(): List<Array<Any>> =
            Device.entries.flatMap { device -> ThemeStyle.entries.map { style -> arrayOf<Any>(device, style) } }
    }
}
