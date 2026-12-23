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
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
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
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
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
    fun `a file onto a file shows both, what the answers do, and sends each answer`() {
        show(JobSamples.state(JobSamples.waiting))

        listOf(
            "A file with this name already exists",
            "Pocket Racer Turbo (USA).gba",
            "Copying to Backups",
            "Already in Backups",
            "8.4 MB",
            "8.1 MB",
            "Newer · Larger",
            "Replace moves the old file to Trash.",
            "Keep both saves the incoming one as Pocket Racer Turbo (USA) (2).gba.",
        ).forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
        listOf("Skip", "Replace", "Keep both").forEach { compose.onNodeWithText(it).performClick() }

        assertEquals(ConflictChoice.entries.map { QueueIntent.Answer(id, ConflictId(40), it, false) }, intents)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
    fun `on a handheld it shows as a dialog`() =
        `a file onto a file shows both, what the answers do, and sends each answer`()

    @Test
    fun `the row of the checkbox answers for all`() {
        show(JobSamples.state(JobSamples.waiting))
        val row = compose.onNodeWithText("Do this for all remaining conflicts")
        row.assertIsOff().performClick()
        state = reduce(state, QueueResult.ApplyToAllSet(on = true))
        row.assertIsOn()
        compose.onNodeWithText("Skip").performClick()

        val answer = QueueIntent.Answer(id, ConflictId(40), ConflictChoice.Skip, applyToAll = true)
        assertEquals(listOf(QueueIntent.SetApplyToAll(on = true), answer), intents)
    }

    @Test
    fun `folders and a file onto a folder offer no Replace`() {
        val folder = JobSamples.folder(JobSamples.OLD)
        show(JobSamples.state(JobSamples.waiting))
        listOf(folder to folder, old to folder, folder to old).forEach { (incoming, existing) ->
            state = open(JobSamples.state(JobSamples.asking(JobSamples.onto(incoming, existing))))
            val title = if (existing == folder) "A folder" else "A file"
            compose.onNodeWithText("$title with this name already exists").assertIsDisplayed()
            compose.onNodeWithText("Skip").assertIsDisplayed()
            compose.onNodeWithText("Keep both").assertIsDisplayed()
            compose.onNodeWithText("Replace", substring = true).assertDoesNotExist()
        }
    }

    @Test
    fun `without Trash it says that Replace deletes for good`() {
        show(JobSamples.state(JobSamples.asking(JobSamples.onto(new, old, permanent = true))))

        compose
            .onNodeWithText("Replace deletes the old file for good. This storage has no Trash.")
            .assertIsDisplayed()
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
        compose.onNodeWithText("Do this for all remaining conflicts").assertDoesNotExist()
    }

    @Test
    fun `an entry that cannot be shown is said to have no details`() {
        show(JobSamples.state(JobSamples.asking(JobSamples.onto(new, null))))

        compose.onNodeWithText("This name is already taken").assertIsDisplayed()
        compose.onNodeWithText("No details available", useUnmergedTree = true).assertIsDisplayed()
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
        compose.onNodeWithText("Keep both").assertIsFocused()
        compose.onNodeWithText("Do this for all remaining conflicts").requestFocus()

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
        compose.onNodeWithText("Keep both").assertIsFocused()
        compose
            .onNodeWithText("Replace deletes the old file for good. This storage has no Trash.")
            .assertIsDisplayed()

        press(Key.DirectionUp)
        compose.onNodeWithText("Keep both saves", substring = true, useUnmergedTree = true).assertIsDisplayed()
        press(Key.DirectionUp)
        compose.onNodeWithText("Do this for all remaining conflicts").assertIsFocused().assertIsDisplayed()
        press(Key.DirectionUp)
        compose.onNodeWithText("Already in Backups", useUnmergedTree = true).assertIsDisplayed()
        press(Key.DirectionUp)
        compose.onNodeWithText("A file with this name already exists").assertIsDisplayed()
        repeat(times = 4) { press(Key.DirectionDown) }
        compose.onNodeWithText("Keep both").assertIsFocused()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w640dp-h300dp-land-hdpi", fontScale = 2f)
    fun `large text and a long name leave the buttons on a short screen`() {
        val details = JobSamples.onto(new, old, permanent = true).copy(keepBothName = "n".repeat(200) + " (2).gba")
        show(JobSamples.state(JobSamples.asking(details)))

        compose
            .onNodeWithText("Replace deletes the old file for good. This storage has no Trash.")
            .assertIsDisplayed()
        listOf("Skip", "Replace", "Keep both").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
    }

    @Test
    fun `where all of the text shows, D-pad up goes straight to the checkbox`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        mode = InputMode.Gamepad
        show(JobSamples.state(JobSamples.waiting))
        compose.onNodeWithText("Keep both").assertIsFocused()

        press(Key.DirectionUp)

        compose.onNodeWithText("Do this for all remaining conflicts").assertIsFocused()
    }

    @Test
    fun `Tab goes through every answer and on to the rest of the sheet`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        mode = InputMode.Keyboard
        show(JobSamples.state(JobSamples.waiting))
        compose.onNodeWithText("Keep both").assertIsFocused()

        listOf("Do this for all remaining conflicts", "Skip", "Replace", "Keep both").forEach(::tabTo)

        val source = listOfNotNull(JobSamples.waiting.state.conflict).map { it.details.source }
        state = open(JobSamples.state(JobSamples.waiting.copy(state = JobSamples.waiting.state.copy(roots = source))))
        listOf("Skip", "Replace", "Keep both").forEach(::tabTo)
    }

    private fun tabTo(text: String) {
        press(Key.Tab)
        compose.onNodeWithText(text).assertIsFocused()
    }

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
    }

    @Test
    fun `picking up a gamepad puts focus on Keep both`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        show(JobSamples.state(JobSamples.waiting))
        mode = InputMode.Gamepad

        compose.onNodeWithText("Keep both").assertIsFocused()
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
}
