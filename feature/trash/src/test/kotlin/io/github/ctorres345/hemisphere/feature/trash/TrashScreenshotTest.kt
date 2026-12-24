package io.github.ctorres345.hemisphere.feature.trash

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
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.iso
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.lost
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.zip
import org.junit.Assume.assumeTrue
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
 * Goldens of the Trash screen: the list, a selection, a selection that cannot be restored, the danger
 * dialog over the screen, and the empty state. On a phone with touch and on a handheld with a gamepad, whose
 * focus ring shows, also with Single pinned. Linux renders only, recorded by CI: see docs/agents/screenshot-goldens.md.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class TrashScreenshotTest(
    private val device: Device,
    private val style: ThemeStyle,
) {
    enum class Device(
        val qualifiers: String,
        val input: InputMode,
        val landscapePin: LayoutPin = LayoutPin.Auto,
        val fileName: String,
    ) {
        Phone("w411dp-h914dp-port-hdpi", InputMode.Touch, fileName = "phone"),
        Handheld("w960dp-h540dp-land-hdpi", InputMode.Gamepad, fileName = "handheld"),
        HandheldSingle("w960dp-h540dp-land-hdpi", InputMode.Gamepad, LayoutPin.Single, "handheld_single"),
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
    fun list() = capture("list", TrashSamples.state())

    @Test
    fun selection() = capture("selection", TrashSamples.state(zip, iso))

    @Test
    fun unknownOrigin() = capture("selection_unknown_origin", TrashSamples.state(zip, lost))

    @Test
    fun dangerDialog() =
        capture(
            "danger_dialog",
            reduce(TrashSamples.state(), TrashResult.EmptyAsked),
        )

    @Test
    fun empty() = capture("empty", reduce(TrashSamples.unread, TrashResult.Listed(emptyList(), TrashSamples.volumes)))

    private fun capture(
        name: String,
        state: TrashUiState,
    ) {
        assumeTrue(device != Device.HandheldSingle || name in SINGLE_PIN_GOLDENS)
        val pinned = state.copy(settings = Settings(layoutPinLandscape = device.landscapePin))
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides device.input) {
                HemisphereTheme(style = style) { TrashScreen(pinned, onIntent = {}, onBack = {}) }
            }
        }
        compose.waitForIdle()
        captureScreenWithDialogs("Trash_${name}_${device.fileName}_${style.name.lowercase()}")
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
        private val SINGLE_PIN_GOLDENS = setOf("list", "selection")

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}")
        fun parameters(): List<Array<Any>> =
            Device.entries.flatMap { device -> ThemeStyle.entries.map { style -> arrayOf<Any>(device, style) } }
    }
}
