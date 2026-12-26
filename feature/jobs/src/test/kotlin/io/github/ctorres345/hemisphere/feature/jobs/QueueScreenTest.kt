package io.github.ctorres345.hemisphere.feature.jobs

import android.content.Context
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.input.GamepadAction
import io.github.ctorres345.hemisphere.core.input.GamepadActions
import io.github.ctorres345.hemisphere.core.input.LocalGamepadActions
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.insideArchive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the user sees, presses and lands on with a gamepad, on the real composables. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class QueueScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val intents = mutableListOf<QueueIntent>()
    private val gamepad = GamepadActions()
    private var state by mutableStateOf(QueueUiState())
    private var mode by mutableStateOf(InputMode.Touch)

    @Test
    fun `the chip sits above the screen, covers nothing, and leaves with the last job`() {
        showFrame()
        compose.onNodeWithText(SCREEN).assertTopPositionInRootIsEqualTo(Dp.Hairline)

        state = JobSamples.state(JobSamples.running, JobSamples.queued).copy(sheetOpen = false)
        val chip = compose.onNodeWithContentDescription("2 operations, 46 percent. Open queue")
        chip.assertIsDisplayed()
        assertTrue(compose.onNodeWithText(SCREEN).getBoundsInRoot().top >= chip.getBoundsInRoot().bottom)
        chip.performClick()
        assertEquals(listOf<QueueIntent>(QueueIntent.Open), intents)

        state = JobSamples.state(JobSamples.done).copy(sheetOpen = false)
        compose.onNodeWithText(SCREEN).assertTopPositionInRootIsEqualTo(Dp.Hairline)
    }

    @Test
    fun `the chip says that a job waits for an answer`() {
        state = JobSamples.state(JobSamples.running, JobSamples.waiting).copy(sheetOpen = false)
        showFrame()

        val label = "2 operations. Waiting for answer. Open question"
        compose.onNodeWithContentDescription(label).assertIsDisplayed()
        compose.onNodeWithText("2 · Waiting for answer", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `after a copy failed the chip says so and why, and opens the sheet`() {
        state = JobSamples.state(JobSamples.failedCopy).copy(sheetOpen = false)
        showFrame()

        compose.onNodeWithText("1 failed · There is not enough space.", useUnmergedTree = true).assertIsDisplayed()
        compose
            .onNodeWithContentDescription("1 operation failed. There is not enough space. Open queue")
            .performClick()
        assertEquals(listOf<QueueIntent>(QueueIntent.Open), intents)
    }

    @Test
    fun `a copy that left files out says how many and why in the sheet, not that it finished`() {
        state = JobSamples.state(JobSamples.partlyFailed)
        showSheet()

        compose.onNodeWithText("2 items failed", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Hemisphere can't change files in this folder.", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Finished", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `an extraction says what was wrong with its archive`() {
        val reasons =
            mapOf(
                FsError.Damaged to "The archive is damaged or not complete.",
                FsError.PasswordNeeded to "The archive needs a password.",
                FsError.PasswordNotSupported to
                    "The archive is locked with a password. Hemisphere can't open locked rar files.",
                FsError.Unsafe to "The archive has unsafe contents or too many files. They were not extracted.",
                FsError.TooMuchMemory to "The archive needs more memory than this device can give.",
                FsError.InternalStorageFull to "Internal storage is too full to unpack this archive.",
                FsError.Unsupported to "This archive can't be opened here.",
            )
        val jobs =
            reasons.keys.mapIndexed { index, error ->
                ObservedJob(JobSamples.job(index + 1L, JobKind.Extract, JobStatus.Failed), failure = error)
            }
        state = JobSamples.state(*jobs.toTypedArray())
        showSheet()

        reasons.values.forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertExists() }
    }

    @Test
    fun `a zip that was not made says which file could not be read`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val failed = JobSamples.job(1, JobKind.Compress, JobStatus.Failed, items = 2)
        val unread = failed.copy(currentItem = failed.roots.last())
        state =
            JobSamples.state(
                ObservedJob(unread, failure = FsError.AccessDenied),
                ObservedJob(failed.copy(id = JobId(2)), failure = FsError.FileTooLarge),
            )
        showSheet()

        val text = "Could not read ${failed.roots.last().name}. The zip was not made."
        compose.onNodeWithText(text, useUnmergedTree = true).assertExists()
        compose.onNodeWithText("A file is too large for this storage.", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Hemisphere can't change", substring = true, useUnmergedTree = true).assertDoesNotExist()
        assertEquals(
            "Compressing 2 items: $text",
            ObservedJob(unread, failure = FsError.AccessDenied).announcement(context),
        )
    }

    @Test
    fun `a move that left originals behind says how many and why in the sheet, not that it finished`() {
        state = JobSamples.state(JobSamples.keptOriginals)
        showSheet()

        compose.onNodeWithText("3 originals not deleted", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("This storage is read-only.", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Finished", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `a move with failed items and originals left behind says both in the sheet`() {
        val both = JobSamples.keptOriginals.run { copy(state = state.copy(itemsFailed = 2, originalsKept = 1)) }
        state = JobSamples.state(both)
        showSheet()

        compose.onNodeWithText("2 items failed", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("1 original not deleted", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `the chip says how many originals a move left behind, also next to an active job`() {
        state = JobSamples.state(JobSamples.keptOriginals).copy(sheetOpen = false)
        showFrame()
        compose
            .onNodeWithText("3 originals not deleted · This storage is read-only.", useUnmergedTree = true)
            .assertIsDisplayed()
        compose
            .onNodeWithContentDescription("3 originals not deleted. This storage is read-only. Open queue")
            .assertIsDisplayed()

        state = with(JobSamples) { state(running, keptOriginals) }.copy(sheetOpen = false)
        compose.onNodeWithText("1 · 46% · 3 originals not deleted", useUnmergedTree = true).assertIsDisplayed()
        compose
            .onNodeWithContentDescription("3 originals not deleted. 1 operation, 46 percent. Open queue")
            .assertIsDisplayed()
    }

    @Test
    fun `failures with no shared reason are only counted, also next to the active jobs`() {
        state = with(JobSamples) { state(failed, failedCopy) }.copy(sheetOpen = false)
        showFrame()
        compose.onNodeWithText("2 failed", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("2 operations failed. Open queue").assertIsDisplayed()

        state = with(JobSamples) { state(running, failedCopy) }.copy(sheetOpen = false)
        compose.onNodeWithText("1 · 46% · 1 failed", useUnmergedTree = true).assertIsDisplayed()
        compose
            .onNodeWithContentDescription("1 operation failed. 1 operation, 46 percent. Open queue")
            .assertIsDisplayed()

        state = with(JobSamples) { state(waiting, failedCopy) }.copy(sheetOpen = false)
        compose.onNodeWithText("1 · Waiting for answer · 1 failed", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-port-hdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the longest reason is not cut off on a narrow phone`() {
        val gone = JobSamples.failedCopy.copy(failure = FsError.VolumeUnavailable)
        state = JobSamples.state(gone).copy(sheetOpen = false)
        showFrame()

        val layouts = mutableListOf<TextLayoutResult>()
        compose
            .onNodeWithText("1 failed · The storage isn't available. Is it still connected?", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test
    fun `focus goes from the chip to the screen when closing the sheet takes the failure off it`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        mode = InputMode.Gamepad
        state = JobSamples.state(JobSamples.running).copy(sheetOpen = false)
        showFrame()
        compose.onNodeWithContentDescription(CHIP).requestFocus()

        state = reduce(state, QueueResult.JobsLoaded(listOf(JobSamples.failedCopy)))
        compose
            .onNodeWithContentDescription("1 operation failed. There is not enough space. Open queue")
            .assertIsFocused()

        state = reduce(state, QueueResult.SheetOpened)
        compose.onNodeWithText("Close").assertIsFocused()
        state = reduce(state, QueueResult.SheetClosed)
        compose.onNodeWithText(SCREEN).assertIsFocused()
    }

    @Test
    fun `the open sheet shows over the screen on a phone and on a handheld`() {
        state = JobSamples.state(JobSamples.running)
        showFrame()

        compose.onNodeWithText("Copying 3 items to Backups").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        assertEquals(listOf<QueueIntent>(QueueIntent.Close), intents)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
    fun `the open sheet shows as a dialog on a handheld`() =
        `the open sheet shows over the screen on a phone and on a handheld`()

    @Test
    fun `each state offers its own actions`() {
        state = with(JobSamples) { state(running, paused, confirmCard, waiting, done) }
        showSheet()
        compose.onNodeWithText("Answer").performClick()

        compose.onNodeWithContentDescription("Pause: Copying 3 items to Backups").performClick()
        compose.onNodeWithText("Same card, resume").performClick()
        compose.onNodeWithContentDescription("Cancel: Copying 5 items to Backups").performClick()
        compose.onNodeWithContentDescription("Resume: Moving 2 items to Backups").performClick()
        compose.onNodeWithContentDescription("Resume: Moving 6 items to Backups").assertDoesNotExist()
        compose.onNodeWithContentDescription("Pause: Copying 5 items to Backups").assertDoesNotExist()
        compose.onNodeWithText("Clear").performClick()

        val expected =
            with(JobSamples) {
                listOf(
                    QueueIntent.ShowQuestion(waiting.state.id),
                    QueueIntent.Pause(running.state.id),
                    QueueIntent.ConfirmCard(confirmCard.state.id),
                    QueueIntent.Cancel(waiting.state.id),
                    QueueIntent.Resume(paused.state.id),
                    QueueIntent.ClearFinished,
                )
            }
        assertEquals(expected, intents)
    }

    @Test
    fun `with a gamepad focus starts on the first job, moves to Close when that job ends`() {
        mode = InputMode.Gamepad
        state = JobSamples.state(JobSamples.running, JobSamples.queued)
        showSheet()
        compose.onNodeWithContentDescription("Pause: Copying 3 items to Backups").assertIsFocused()

        val ended = JobSamples.running.copy(state = JobSamples.running.state.copy(status = JobStatus.Done))
        state = JobSamples.state(ended, JobSamples.queued)

        compose.onNodeWithText("Close").assertIsFocused()
    }

    @Test
    fun `focus never lands on Cancel by itself`() {
        mode = InputMode.Gamepad
        state = JobSamples.state(JobSamples.running)
        showSheet()
        compose.onNodeWithContentDescription("Pause: Copying 3 items to Backups").assertIsFocused()

        val asks = JobSamples.running.copy(state = JobSamples.running.state.copy(status = JobStatus.WaitingForConflict))
        state = JobSamples.state(asks)

        compose.onNodeWithText("Close").assertIsFocused()
    }

    @Test
    fun `a sheet whose first job only offers Cancel starts on Close`() {
        mode = InputMode.Gamepad
        val noQuestion = JobSamples.waiting.copy(state = JobSamples.waiting.state.copy(conflict = null))
        state = JobSamples.state(noQuestion, JobSamples.running)
        showSheet()

        compose.onNodeWithText("Answer").assertDoesNotExist()
        compose.onNodeWithText("Close").assertIsFocused()
    }

    @Test
    fun `a sheet whose first job waits for an answer starts on that button`() {
        mode = InputMode.Gamepad
        state = JobSamples.state(JobSamples.waiting, JobSamples.running)
        showSheet()

        compose.onNodeWithText("Answer").assertIsFocused()
    }

    @Test
    fun `focus goes from Pause to Answer when that job asks for the first time, and the question stays closed`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        mode = InputMode.Gamepad
        val running = JobSamples.waiting.copy(state = JobSamples.waiting.state.copy(status = JobStatus.Running))
        state = JobSamples.state(JobSamples.queued, running).copy(startOn = running.state.id)
        showFrame()
        compose.onNodeWithContentDescription("Pause: Copying 5 items to Backups").assertIsFocused()

        state = reduce(state, QueueResult.JobsLoaded(listOf(JobSamples.queued, JobSamples.waiting)))

        compose.onNodeWithText("Answer").assertIsFocused()
        assertEquals(emptyList<QueueIntent>(), intents)
    }

    @Test
    fun `after a question the sheet starts on that job, also far down the list`() {
        mode = InputMode.Gamepad
        val others = (10L..40L).map { ObservedJob(JobSamples.job(it, JobKind.Move, JobStatus.Queued)) }
        state =
            JobSamples
                .state(*others.toTypedArray(), JobSamples.waiting)
                .copy(startOn = JobSamples.waiting.state.id)
        showSheet()

        compose.onNodeWithText("Answer").assertIsFocused().assertIsDisplayed()
    }

    @Test
    fun `a sheet whose first job asks about its card starts on that button`() {
        mode = InputMode.Gamepad
        state = JobSamples.state(JobSamples.confirmCard)
        showSheet()

        compose.onNodeWithText("Same card, resume").assertIsFocused()
    }

    @Test
    fun `picking up a gamepad after every job ended puts focus on Close`() {
        state = JobSamples.state(JobSamples.running)
        showSheet()
        state = JobSamples.state(JobSamples.done)
        mode = InputMode.Gamepad

        compose.onNodeWithText("Close").assertIsFocused()
    }

    @Test
    fun `focus stays on the second job when the first one ends`() {
        mode = InputMode.Gamepad
        state = JobSamples.state(JobSamples.running, JobSamples.queued)
        showSheet()
        val second = compose.onNodeWithContentDescription("Pause: Moving 1 item to Backups")
        second.requestFocus()

        val ended = JobSamples.running.copy(state = JobSamples.running.state.copy(status = JobStatus.Done))
        state = JobSamples.state(ended, JobSamples.queued)

        second.assertIsFocused()
    }

    @Test
    fun `in its own window the sheet also starts on the first job`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        mode = InputMode.Gamepad
        state = JobSamples.state(JobSamples.running)
        showFrame()

        compose.onNodeWithContentDescription("Pause: Copying 3 items to Backups").assertIsFocused()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
    fun `in a handheld's dialog the sheet also starts on the first job`() =
        `in its own window the sheet also starts on the first job`()

    @Test
    fun `what happens to a job is said in words by a live region`() {
        showFrame()

        listOf(
            JobSamples.running to "Copying 3 items to Backups",
            JobSamples.waiting to "Copying 5 items to Backups: Waiting for answer",
            JobSamples.done to "Copied 12 items to Backups",
            JobSamples.failed to "Moving 1 item to Trash: Failed",
            JobSamples.partlyFailed to "Copying 5 items to Backups: 2 items failed",
            JobSamples.keptOriginals to "Moving 3 items to Backups: 3 originals not deleted",
            JobSamples.keptOriginals.run { copy(state = state.copy(itemsFailed = 2)) } to
                "Moving 3 items to Backups: 3 originals not deleted. 2 items failed",
        ).forEach { (job, words) ->
            state = QueueUiState(announced = job)
            compose
                .onNodeWithContentDescription(words)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        }
    }

    @Test
    fun `a change that could not be saved is said in the sheet`() {
        state = JobSamples.state(JobSamples.running).copy(changeFailed = true)
        showSheet()

        compose.onNodeWithText("That change could not be saved", substring = true).assertIsDisplayed()
    }

    @Test
    fun `a job that waits its turn again keeps its amount`() {
        val resumed = JobSamples.paused.copy(state = JobSamples.paused.state.copy(status = JobStatus.Queued))
        state = JobSamples.state(resumed)
        showSheet()

        compose.onNodeWithText("Waiting · 60 MB of 240 MB · 25% · ROMs › Backups").assertExists()
    }

    @Test
    fun `focus stays on the button when Pause turns into Resume`() {
        mode = InputMode.Gamepad
        state = JobSamples.state(JobSamples.running)
        showSheet()

        val held = JobSamples.running.copy(state = JobSamples.running.state.copy(status = JobStatus.Paused))
        state = JobSamples.state(held)

        compose.onNodeWithContentDescription("Resume: Copying 3 items to Backups").assertIsFocused()
    }

    @Test
    fun `focus goes from the chip to the screen when the last job ends, also from the sheet`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        mode = InputMode.Gamepad
        val ended = JobSamples.state(JobSamples.done).copy(sheetOpen = false)
        state = JobSamples.state(JobSamples.running).copy(sheetOpen = false)
        showFrame()
        compose.onNodeWithContentDescription(CHIP).requestFocus()
        state = ended
        compose.onNodeWithText(SCREEN).assertIsFocused()

        state = JobSamples.state(JobSamples.running).copy(sheetOpen = false)
        compose.onNodeWithContentDescription(CHIP).requestFocus()
        state = state.copy(sheetOpen = true)
        compose.waitForIdle()
        state = ended.copy(sheetOpen = true)
        compose.waitForIdle()
        state = ended
        compose.onNodeWithText(SCREEN).assertIsFocused()
    }

    @Test
    fun `an empty sheet starts on Close`() {
        mode = InputMode.Gamepad
        showSheet()

        compose.onNodeWithText("Nothing is running.").assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsFocused()
    }

    @Test
    fun `lines say how far a job is, and never the queue's raw error`() {
        val failed = JobSamples.failed.copy(state = JobSamples.failed.state.copy(error = "I/O error"))
        state = with(JobSamples) { state(running, queued, needsCard, failed) }
        showSheet()

        compose.onNodeWithText("553 MB of 1.2 GB · 46% · 18 MB/s · 36 s left").assertExists()
        compose.onNodeWithText("Waiting · ROMs › Backups").assertExists()
        compose.onNodeWithText("60 MB of 240 MB · 25% · Paused").assertExists()
        compose.onNodeWithText("Needs this card").assertExists()
        compose.onNodeWithText("Failed", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Hemisphere can't change files in this folder.", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("I/O error", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `every kind of job has a title, also one onto a whole volume or that cannot be read`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        fun title(
            kind: JobKind,
            status: JobStatus = JobStatus.Running,
        ) = JobSamples.job(1, kind, status).title(context)

        assertEquals("Moving 1 item to Trash", title(JobKind.Trash))
        assertEquals("Deleting 1 item", title(JobKind.Delete))
        assertEquals("Deleted from Trash", title(JobKind.DeleteFromTrash, JobStatus.Done))
        assertEquals("Restored 1 item", title(JobKind.Restore, JobStatus.Done))
        assertEquals("Extracting game0.gba", title(JobKind.Extract))
        assertEquals("Extracted game0.gba", title(JobKind.Extract, JobStatus.Done))
        assertEquals("Compressing 1 item", title(JobKind.Compress))
        assertEquals("Compressed 1 item", title(JobKind.Compress, JobStatus.Done))
        assertEquals("Renaming game0.gba", title(JobKind.Rename))
        assertEquals("Created folder game0.gba", title(JobKind.CreateFolder, JobStatus.Done))
        assertEquals("Created file game0.gba", title(JobKind.CreateFile, JobStatus.Done))
        assertEquals("Undid the last change", title(JobKind.UndoNewFile, JobStatus.Done))
        assertEquals("Undoing the last change", title(JobKind.Undo))
        assertEquals("Undid the last change", title(JobKind.UndoNewFolder, JobStatus.Done))
        val toRoot = JobSamples.job(1, JobKind.Move, JobStatus.Done).copy(destination = FsPath.root(VolumeId("sd")))
        assertEquals("Moved 1 item", toRoot.title(context))
        assertEquals("File operation", toRoot.copy(roots = emptyList()).title(context))
    }

    @Test
    fun `Start opens the queue, also when no job is active`() {
        showFrame()

        assertTrue(compose.runOnIdle { gamepad.dispatch(GamepadAction.Start) })
        assertFalse(compose.runOnIdle { gamepad.dispatch(GamepadAction.Select) })

        assertEquals(listOf<QueueIntent>(QueueIntent.Open), intents)
    }

    private fun showFrame() =
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode, LocalGamepadActions provides gamepad) {
                HemisphereTheme(style = ThemeStyle.Dark) {
                    QueueFrame(state, intents::add) { Text(SCREEN, Modifier.focusable()) }
                }
            }
        }

    private fun showSheet() =
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                HemisphereTheme(style = ThemeStyle.Dark) { Column { QueueSheetContent(state, intents::add) } }
            }
        }

    private companion object {
        const val SCREEN = "the screen below"
        const val CHIP = "1 operation, 46 percent. Open queue"
    }

    @Test
    fun `a copy out of an archive says which one it comes from`() {
        val archive = FsPath.root(VolumeId("primary")).child("Saves.zip")
        val copy = JobSamples.queued.state.copy(kind = JobKind.Copy, roots = listOf(archive.insideArchive().child("a")))
        state = JobSamples.state(JobSamples.queued.copy(state = copy))
        showSheet()

        compose.onNodeWithText("Waiting · Saves.zip › Backups").assertExists()
    }

    @Test
    fun `a job that waits for a password asks for it from its row, over the sheet`() {
        mode = InputMode.Gamepad
        state = JobSamples.state(JobSamples.needsPassword)
        showFrame()

        compose.onNodeWithText("Needs the password of the archive").assertIsDisplayed()
        compose.onNodeWithText("Enter password").assertIsFocused().performClick()
        val job = JobSamples.needsPassword.state
        assertEquals(QueueIntent.EnterPassword(job.id), intents.single())

        state = state.copy(password = JobPassword(job))
        compose.onNodeWithText("“Saves 2026.zip” is locked with a password.").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertIsFocused().performTextInput("secret")
        compose.onNodeWithText("Unlock").performClick()
        assertEquals("secret", (intents.last() as QueueIntent.Unlock).password.text)

        state = state.copy(password = JobPassword(job, refusal = FsError.PasswordNeeded))
        compose.onNodeWithText("That password doesn't open it.", substring = true).assertIsDisplayed()
        state = state.copy(password = JobPassword(job, refusal = FsError.NotFound))
        compose.onNodeWithText("The files are not there any more.").assertIsDisplayed()
    }
}
