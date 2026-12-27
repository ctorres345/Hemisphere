package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import io.github.ctorres345.hemisphere.core.designsystem.SheetGrab
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

/**
 * Goldens of the progress chip in its row (`JobChip_*`) and of the queue sheet's content (`QueueSheet_states_*`:
 * running, waiting for its turn, paused, waiting for an answer, a card that is out, and done;
 * `QueueSheet_finished_*` and `QueueSheet_empty_*`) and of the conflict sheet's (`ConflictSheet_*`), on a
 * phone with touch and a handheld with a gamepad. The sheet's own window is not drawn; `QueueScreenTest` and
 * `ConflictScreenTest` open it. Linux renders only, recorded by CI: see docs/agents/screenshot-goldens.md.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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
            with(JobSamples) { listOf(running, queued, paused, waiting, confirmCard, done) },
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
    fun chipWaiting() =
        capture("JobChip_waiting") {
            Box(Modifier.background(HemisphereTheme.colors.surfaceCanvas).padding(HemisphereSpacing.l)) {
                JobChip(ChipState(jobs = 2, percent = 40, waiting = true), onClick = {})
            }
        }

    /** Every job is paused, so the bar is gray. */
    @Test
    fun chipPaused() =
        capture("JobChip_paused") {
            Box(Modifier.background(HemisphereTheme.colors.surfaceCanvas).padding(HemisphereSpacing.l)) {
                JobChip(ChipState(jobs = 1, percent = 40), onClick = {})
            }
        }

    /** Over a screen, as nothing else says that the copy failed. */
    @Test
    fun chipFailed() =
        capture("JobChip_failed") {
            QueueFrame(JobSamples.state(JobSamples.failedCopy).copy(sheetOpen = false), {}) {
                Box(Modifier.fillMaxSize().background(HemisphereTheme.colors.surfaceCanvas))
            }
        }

    /** A failure while another job runs, then one with focus. */
    @Test
    fun chipFailedStates() =
        capture("JobChip_failed_states") {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            Column(
                Modifier.background(HemisphereTheme.colors.surfaceCanvas).padding(HemisphereSpacing.l),
                verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.l),
            ) {
                JobChip(ChipState(jobs = 2, percent = 40, running = true, failed = 1), onClick = {})
                JobChip(ChipState(jobs = 0, percent = null, failed = 1, originalsKept = 3), onClick = {})
                JobChip(ChipState(jobs = 2, percent = 40, running = true, failed = 1, originalsKept = 3), onClick = {})
                JobChip(ChipState(jobs = 0, percent = null, failed = 2), onClick = {}, Modifier.focusRequester(focus))
            }
        }

    /** A file onto a file, with its answer for all ticked. */
    @Test
    fun conflictFile() = captureConflict("file", JobSamples.onto(newFile, oldFile), applyToAll = true)

    @Test
    fun conflictFolder() =
        captureConflict("folder", JobSamples.onto(JobSamples.folder(JobSamples.NEW), JobSamples.folder(JobSamples.OLD)))

    /** A file onto a folder. */
    @Test
    fun conflictMixed() = captureConflict("mixed", JobSamples.onto(newFile, JobSamples.folder(JobSamples.OLD)))

    /** A file onto a file on a volume without Trash. */
    @Test
    fun conflictPermanent() = captureConflict("permanent", JobSamples.onto(oldFile, newFile, permanent = true))

    @Test
    fun sheet() = captureSheet("QueueSheet_states", JobSamples.state(*device.jobsThatFit.toTypedArray()))

    @Test
    fun finishedSheet() =
        captureSheet(
            "QueueSheet_finished",
            with(JobSamples) { state(needsCard, done, partlyFailed, keptOriginals, failed, cancelled) },
        )

    @Test
    fun passwordSheet() = captureSheet("QueueSheet_password", JobSamples.state(JobSamples.needsPassword))

    @Test
    fun emptySheet() = captureSheet("QueueSheet_empty", JobSamples.state())

    private fun captureConflict(
        name: String,
        details: ConflictDetails,
        applyToAll: Boolean = false,
    ) {
        val question = checkNotNull(JobSamples.asking(details).question()).copy(applyToAll = applyToAll)
        captureSheet("ConflictSheet_$name") { ConflictSheetContent(question, changeFailed = false, onIntent = {}) }
    }

    private fun captureSheet(
        name: String,
        state: QueueUiState,
    ) = captureSheet(name) { QueueSheetContent(state, {}) }

    private fun captureSheet(
        name: String,
        content: @Composable () -> Unit,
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
                    if (device == Device.Phone) SheetGrab()
                    content()
                }
            }
        }
    }

    private fun capture(
        name: String,
        content: @Composable () -> Unit,
    ) {
        RuntimeEnvironment.setQualifiers(device.qualifiers)
        // The conflict sheet shows times.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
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

    private val oldFile = JobSamples.file(8_100_000, JobSamples.OLD)
    private val newFile = JobSamples.file(8_400_000, JobSamples.NEW)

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
