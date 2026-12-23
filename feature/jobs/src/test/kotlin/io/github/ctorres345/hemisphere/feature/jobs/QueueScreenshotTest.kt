package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.test.platform.app.InstrumentationRegistry
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the progress chip in its row (`JobChip_*`) and of the queue sheet's content (`QueueSheet_states_*`:
 * running, waiting for its turn, paused, waiting for an answer, a card that is out, and done;
 * `QueueSheet_finished_*` and `QueueSheet_empty_*`), on a phone with
 * touch and a handheld with a gamepad. The sheet's own window is not drawn; `QueueScreenTest` opens it. Linux
 * renders only, recorded by CI: see docs/agents/screenshot-goldens.md.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class QueueScreenshotTest(
    private val device: Device,
    private val style: ThemeStyle,
) {
    enum class Device(
        val qualifiers: String,
        val input: InputMode,
        internal val jobsThatFit: List<ObservedJob>,
    ) {
        Phone(
            "w411dp-h914dp-port-hdpi",
            InputMode.Touch,
            with(JobSamples) { listOf(running, queued, paused, waiting, confirmCard, done, failed) },
        ),
        Handheld(
            "w960dp-h540dp-land-hdpi",
            InputMode.Gamepad,
            with(JobSamples) { listOf(running, paused, waiting, done) },
        ),
    }

    @Test
    fun chip() =
        capture("JobChip") {
            QueueFrame(JobSamples.state(JobSamples.running, JobSamples.queued).copy(sheetOpen = false), {}) {
                Box(Modifier.fillMaxSize().background(HemisphereTheme.colors.surfaceCanvas))
            }
        }

    @Test
    fun chipFocused() =
        capture("JobChip_focused") {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            Box(Modifier.background(HemisphereTheme.colors.surfaceCanvas).padding(HemisphereSpacing.l)) {
                JobChip(ChipState(jobs = 1, percent = null), onClick = {}, Modifier.focusRequester(focus))
            }
        }

    @Test
    fun sheet() = captureSheet("QueueSheet_states", JobSamples.state(*device.jobsThatFit.toTypedArray()))

    @Test
    fun finishedSheet() =
        captureSheet("QueueSheet_finished", with(JobSamples) { state(needsCard, done, failed, cancelled) })

    @Test
    fun emptySheet() = captureSheet("QueueSheet_empty", JobSamples.state())

    private fun captureSheet(
        name: String,
        state: QueueUiState,
    ) = capture(name) {
        Box(
            Modifier.fillMaxSize().background(HemisphereTheme.colors.surfaceCanvas),
            contentAlignment = if (device == Device.Phone) Alignment.BottomCenter else Alignment.TopCenter,
        ) {
            Surface(
                shape = HemisphereShapes.sheet,
                color = HemisphereTheme.colors.surfaceOverlay,
                contentColor = HemisphereTheme.colors.textPrimary,
            ) {
                val width =
                    if (device == Device.Phone) {
                        Modifier.fillMaxWidth()
                    } else {
                        Modifier.width(HemisphereSizes.sheetWidth).padding(top = HemisphereSpacing.l)
                    }
                Column(width, horizontalAlignment = Alignment.CenterHorizontally) {
                    if (device == Device.Phone) Grab()
                    QueueSheetContent(state, {})
                }
            }
        }
    }

    private fun capture(
        name: String,
        content: @Composable () -> Unit,
    ) {
        RuntimeEnvironment.setQualifiers(device.qualifiers)
        // Android gives a button no focus while the screen is in touch mode.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(device.input == InputMode.Touch)
        captureRoboImage(
            filePath = "src/test/screenshots/${name}_${device.name.lowercase()}_${style.name.lowercase()}.png",
            roborazziOptions = exactMatch,
        ) {
            CompositionLocalProvider(LocalInputMode provides device.input) {
                HemisphereTheme(style = style, content = content)
            }
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}")
        fun parameters(): List<Array<Any>> =
            Device.entries.flatMap { device -> ThemeStyle.entries.map { style -> arrayOf<Any>(device, style) } }
    }
}

private val exactMatch =
    RoborazziOptions(
        compareOptions =
            RoborazziOptions.CompareOptions(
                imageComparator = SimpleImageComparator(maxDistance = 0f),
                changeThreshold = 0f,
            ),
    )
