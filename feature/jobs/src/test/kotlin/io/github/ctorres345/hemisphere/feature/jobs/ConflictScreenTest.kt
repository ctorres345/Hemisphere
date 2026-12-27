package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.focusable
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictId
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.VolumeId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The conflict sheet in its own window, over the queue sheet it leads back to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
@OptIn(ExperimentalTestApi::class)
class ConflictScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val intents = mutableListOf<QueueIntent>()
    private var state by mutableStateOf(QueueUiState())
    private var mode by mutableStateOf(InputMode.Touch)
    private val id = JobSamples.waiting.state.id
    private val old = JobSamples.file(5, JobSamples.OLD)
    private val new = JobSamples.file(9, JobSamples.NEW)

    @Test
    fun `a file onto a file shows both, what each answer does, and sends it`() {
        show(JobSamples.state(JobSamples.waiting))

        listOf(
            "Backups already has this file",
            "Pocket Racer Turbo (USA).gba",
            "In Backups",
            "Copying in",
            "8.4 MB",
            "8.1 MB",
            "The copy gets “(2)” in its name",
            "The one in Backups goes to Trash",
            "This file is not copied",
        ).forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
        compose.onNodeWithContentDescription("Size. In Backups: 8.1 MB. Copying in: 8.4 MB").assertIsDisplayed()
        ANSWERS.forEach { answer(it).performClick() }

        val sent = listOf(ConflictChoice.KeepBoth, ConflictChoice.Replace, ConflictChoice.Skip)
        assertEquals(sent.map { QueueIntent.Answer(id, ConflictId(40), it, false) }, intents)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
    fun `on a handheld it shows as a dialog`() = `a file onto a file shows both, what each answer does, and sends it`()

    @Test
    fun `the row of the checkbox answers for all`() {
        show(JobSamples.state(JobSamples.waiting))
        val row = compose.onNodeWithText("Do the same for all remaining conflicts")
        row.assertIsOff().performClick()
        state = reduce(state, QueueResult.ApplyToAllSet(on = true))
        row.assertIsOn()
        answer("Skip").performClick()

        val answer = QueueIntent.Answer(id, ConflictId(40), ConflictChoice.Skip, applyToAll = true)
        assertEquals(listOf(QueueIntent.SetApplyToAll(on = true), answer), intents)
    }

    @Test
    fun `folders and a file onto a folder offer no Replace`() {
        val folder = JobSamples.folder(JobSamples.OLD)
        show(JobSamples.state(JobSamples.waiting))
        listOf(folder to folder, old to folder, folder to old).forEach { (incoming, existing) ->
            state = open(JobSamples.state(JobSamples.asking(JobSamples.onto(incoming, existing))))
            val kind = if (existing == folder) "folder" else "file"
            val same = if (incoming == folder) "folder" else "file"
            val which = if (kind == same) "this $kind" else "a $kind with this name"
            compose.onNodeWithText("Backups already has $which").assertIsDisplayed()
            answer("Skip").assertIsDisplayed()
            answer("Keep both").assertIsDisplayed()
            answer("Replace").assertDoesNotExist()
        }
    }

    @Test
    fun `without Trash it says that Replace deletes for good`() {
        show(JobSamples.state(JobSamples.asking(JobSamples.onto(new, old, permanent = true))))

        compose.onNodeWithText(DELETES, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("goes to Trash", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `each answer says what it does for the kind of job that asks`() {
        val folder = JobSamples.folder(JobSamples.NEW)
        val skipped =
            mapOf(
                JobKind.Copy to ("This file is not copied" to "This folder is not copied"),
                JobKind.Move to ("This file is not moved" to "This folder is not moved"),
                JobKind.Restore to ("This file stays in Trash" to "This folder stays in Trash"),
                JobKind.Extract to ("This file is not extracted" to "This folder is not extracted"),
                JobKind.Rename to ("It keeps its old name" to "It keeps its old name"),
                JobKind.Compress to ("The zip is not made" to "The zip is not made"),
                JobKind.Receive to ("This file is not saved" to "This file is not saved"),
            )
        val kept =
            mapOf(
                JobKind.Copy to "copy",
                JobKind.Move to "moved one",
                JobKind.Restore to "restored one",
                JobKind.Extract to "extracted one",
                JobKind.Rename to "renamed one",
                JobKind.Compress to "new zip",
                JobKind.Receive to "saved one",
            )
        show(JobSamples.state(JobSamples.waiting))

        skipped.forEach { (kind, texts) ->
            listOf(new to texts.first, folder to texts.second).forEach { (incoming, text) ->
                val asking = JobSamples.asking(JobSamples.onto(incoming, old))
                state = open(JobSamples.state(asking.copy(state = asking.state.copy(kind = kind))))
                compose.onNodeWithText(text, useUnmergedTree = true).assertExists()
                val one = kept.getValue(kind)
                compose.onNodeWithText("The $one gets “(2)” in its name", useUnmergedTree = true).assertExists()
            }
        }
    }

    @Test
    fun `a new name that was cut short is shown whole`() {
        val details = JobSamples.onto(new, old).copy(keepBothName = "Pocket Rac (2).gba")
        show(JobSamples.state(JobSamples.asking(details)))

        compose
            .onNodeWithText(
                "The one coming in is named Pocket Rac (2).gba",
                useUnmergedTree = true,
            ).assertIsDisplayed()

        state = open(JobSamples.state(JobSamples.asking(details.copy(keepBothName = null))))
        compose.onNodeWithText("There is no free name for it", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `a file and a folder are told apart, and a size that is missing is said`() {
        show(JobSamples.state(JobSamples.asking(JobSamples.onto(new, JobSamples.folder(JobSamples.OLD)))))

        compose.onNodeWithContentDescription("Type. In Backups: Folder. Copying in: File").assertIsDisplayed()
        compose.onNodeWithContentDescription("Size. In Backups: Not known. Copying in: 9 B").assertIsDisplayed()
    }

    @Test
    fun `a rename shows both names and has nothing to do for all`() {
        val root = FsPath.root(VolumeId("sd"))
        val details = JobSamples.onto(new, old).copy(source = root.child("a.txt"), target = root.child("b.txt"))
        val asking = JobSamples.asking(details)
        val rename = asking.state.copy(kind = JobKind.Rename, roots = listOf(details.source), destination = null)
        show(JobSamples.state(asking.copy(state = rename)))

        compose.onNodeWithText("a.txt", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Already there", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Do the same for all remaining conflicts").assertDoesNotExist()
    }

    @Test
    fun `an entry that cannot be shown is said to be not known`() {
        show(JobSamples.state(JobSamples.asking(JobSamples.onto(new, null))))

        compose.onNodeWithText("This name is already taken").assertIsDisplayed()
        compose.onNodeWithContentDescription("Size. In Backups: Not known. Copying in: 9 B").assertIsDisplayed()

        state = open(JobSamples.state(JobSamples.asking(JobSamples.onto(ConflictSide(new.kind), null))))
        compose.onNodeWithText("No details available").assertIsDisplayed()
    }

    @Test
    fun `an answer that was not saved is said in the sheet`() {
        show(JobSamples.state(JobSamples.waiting))
        state = state.copy(changeFailed = true)

        compose.onNodeWithText("That change could not be saved", substring = true).assertIsDisplayed()
    }

    @Test
    fun `Back leaves the question open`() {
        show(JobSamples.state(JobSamples.waiting))
        Espresso.pressBack()
        compose.waitForIdle()

        assertEquals(listOf<QueueIntent>(QueueIntent.AnswerLater), intents)
    }

    @Test
    fun `with a gamepad focus starts on Keep both, and on Answer once the question is left`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        mode = InputMode.Gamepad
        show(JobSamples.state(JobSamples.running, JobSamples.waiting))
        answer("Keep both").assertIsFocused()
        compose.onNodeWithText("Do the same for all remaining conflicts").requestFocus()

        state = reduce(state, QueueResult.QuestionLeft)

        compose.onNodeWithText("Answer").assertIsFocused()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
    fun `in a handheld's dialog focus starts and goes on the same way`() =
        `with a gamepad focus starts on Keep both, and on Answer once the question is left`()

    @Test
    @Config(sdk = [34], qualifiers = "w640dp-h300dp-land-hdpi")
    fun `on a short screen a gamepad scrolls to all of the text`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        mode = InputMode.Gamepad
        show(JobSamples.state(JobSamples.asking(JobSamples.onto(new, old, permanent = true))))
        answer("Keep both").assertIsFocused().assertIsDisplayed()

        press(Key.DirectionDown)
        answer("Replace").assertIsFocused()
        compose.onNodeWithText(DELETES, useUnmergedTree = true).assertIsDisplayed()
        press(Key.DirectionDown)
        answer("Skip").assertIsFocused().assertIsDisplayed()
        repeat(times = 3) { press(Key.DirectionUp) }
        compose.onNodeWithText("Do the same for all remaining conflicts").assertIsFocused().assertIsDisplayed()
        press(Key.DirectionUp)
        compose.onNodeWithText("In Backups", useUnmergedTree = true).assertIsDisplayed()
        press(Key.DirectionUp)
        compose.onNodeWithText("Backups already has this file").assertIsDisplayed()
        repeat(times = 3) { press(Key.DirectionDown) }
        answer("Keep both").assertIsFocused()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w640dp-h300dp-land-hdpi", fontScale = 2f)
    fun `with large text and a long name every answer is reached on a short screen`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        mode = InputMode.Gamepad
        val details = JobSamples.onto(new, old, permanent = true).copy(keepBothName = "n".repeat(200) + " (2).gba")
        show(JobSamples.state(JobSamples.asking(details)))
        answer("Keep both").assertIsFocused()

        listOf("Replace", "Skip").forEach {
            press(Key.DirectionDown)
            answer(it).assertIsFocused().assertIsDisplayed()
        }
    }

    @Test
    fun `where all of the text shows, D-pad up goes straight to the checkbox`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        mode = InputMode.Gamepad
        show(JobSamples.state(JobSamples.waiting))
        answer("Keep both").assertIsFocused()

        press(Key.DirectionUp)

        compose.onNodeWithText("Do the same for all remaining conflicts").assertIsFocused()
    }

    @Test
    fun `Tab goes through every answer and on to the rest of the sheet`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        mode = InputMode.Keyboard
        show(JobSamples.state(JobSamples.waiting))
        answer("Keep both").assertIsFocused()

        listOf("Replace", "Skip", "Do the same for all remaining conflicts", "Keep both").forEach(::tabTo)

        val source = listOfNotNull(JobSamples.waiting.state.conflict).map { it.details.source }
        state = open(JobSamples.state(JobSamples.waiting.copy(state = JobSamples.waiting.state.copy(roots = source))))
        listOf("Replace", "Skip", "Keep both").forEach(::tabTo)
    }

    private fun tabTo(text: String) {
        press(Key.Tab)
        compose.onNode(hasClickAction() and hasText(text)).assertIsFocused()
    }

    private fun answer(name: String) = compose.onNode(hasClickAction() and hasText(name))

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
    }

    @Test
    fun `picking up a gamepad puts focus on Keep both`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        show(JobSamples.state(JobSamples.waiting))
        mode = InputMode.Gamepad

        answer("Keep both").assertIsFocused()
    }

    private fun open(jobs: QueueUiState) = reduce(jobs, QueueResult.QuestionShown(id))

    private fun show(jobs: QueueUiState) {
        state = open(jobs)
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                HemisphereTheme(style = ThemeStyle.Dark) {
                    QueueFrame(state, intents::add) { Text("the screen below", Modifier.focusable()) }
                }
            }
        }
    }

    private companion object {
        val ANSWERS = listOf("Keep both", "Replace", "Skip")
        const val DELETES = "The one in Backups is deleted for good. This storage has no Trash."
    }
}
