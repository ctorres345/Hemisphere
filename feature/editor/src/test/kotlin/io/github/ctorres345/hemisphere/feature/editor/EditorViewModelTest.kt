package io.github.ctorres345.hemisphere.feature.editor

import androidx.lifecycle.SavedStateHandle
import io.github.ctorres345.hemisphere.core.data.text.FileWriteResult
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.domain.text.DeleteTextDraftUseCase
import io.github.ctorres345.hemisphere.core.domain.text.FindInTextUseCase
import io.github.ctorres345.hemisphere.core.domain.text.GetTextDraftUseCase
import io.github.ctorres345.hemisphere.core.domain.text.OpenTextFileUseCase
import io.github.ctorres345.hemisphere.core.domain.text.SaveTextCopyUseCase
import io.github.ctorres345.hemisphere.core.domain.text.SaveTextDraftUseCase
import io.github.ctorres345.hemisphere.core.domain.text.SaveTextFileUseCase
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.TextEncoding
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import io.github.ctorres345.hemisphere.core.testing.FakeTextDraftRepository
import io.github.ctorres345.hemisphere.core.testing.FakeTextFileRepository
import io.github.ctorres345.hemisphere.core.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EditorViewModelTest {
    @get:Rule
    val main = MainDispatcherRule(StandardTestDispatcher())

    private val files = FakeTextFileRepository()
    private val drafts = FakeTextDraftRepository()
    private val root = FsPath.root(FakeVolumeRepository.TEST_VOLUME)
    private val volumes = FakeVolumeRepository(InMemoryProvider(), root)
    private val path = root.child("a.cfg")
    private val copy = root.child("a (2).cfg")
    private var saved = SavedStateHandle()

    /** A new one each time, as after Android closed the app. */
    private fun TestScope.open(text: String? = null): EditorViewModel {
        if (text != null) files.files[path] = text.encodeToByteArray()
        val dispatcher = StandardTestDispatcher(testScheduler)
        return EditorViewModel(
            path = path,
            savedState = saved,
            observeSettings = ObserveSettingsUseCase(FakeSettingsRepository()),
            openTextFile = OpenTextFileUseCase(files, dispatcher),
            saveTextFile = SaveTextFileUseCase(files, dispatcher),
            saveTextCopy = SaveTextCopyUseCase(files, volumes, dispatcher),
            getTextDraft = GetTextDraftUseCase(drafts),
            saveTextDraft = SaveTextDraftUseCase(drafts),
            deleteTextDraft = DeleteTextDraftUseCase(drafts),
            findInText = FindInTextUseCase(dispatcher),
        ).also { advanceUntilIdle() }
    }

    private fun EditorViewModel.type(text: String) {
        val document = checkNotNull(state.value.document)
        onIntent(EditorIntent.Edit(TextChange(document.text.length, "", text), document.revision))
    }

    private fun TestScope.send(
        viewModel: EditorViewModel,
        vararg intents: EditorIntent,
    ) {
        intents.forEach(viewModel::onIntent)
        advanceUntilIdle()
    }

    private fun answer(answer: EditorAnswer) = EditorIntent.Answer(answer)

    private val EditorViewModel.text get() = state.value.document?.text

    private fun textOf(file: FsPath) = files.files[file]?.decodeToString()

    @Test
    fun `a change is saved in the file and the draft goes`() =
        runTest {
            val viewModel = open("old")
            viewModel.type("!")
            advanceUntilIdle()
            assertEquals("old!", drafts.drafts[path]?.text)

            send(viewModel, EditorIntent.Save)

            assertEquals("old!", textOf(path))
            assertEquals(emptyMap<FsPath, Any>(), drafts.drafts)
            assertEquals(
                EditorMessage.Kind.Saved,
                viewModel.state.value.message
                    ?.kind,
            )
            viewModel.type("?")
            send(viewModel, EditorIntent.Save)
            assertEquals("old!?", textOf(path))
        }

    @Test
    fun `without a change Save does nothing and Back leaves`() =
        runTest {
            val viewModel = open("old")
            files.nextWrite = FileWriteResult.InUse
            send(viewModel, EditorIntent.Save)
            assertNull(viewModel.state.value.message)
            send(viewModel, EditorIntent.Back)
            assertTrue(viewModel.state.value.closed)
        }

    @Test
    fun `a file that changed since it was opened asks before it is replaced`() =
        runTest {
            val viewModel = open("old")
            viewModel.type("!")
            files.files[path] = "theirs".encodeToByteArray()

            send(viewModel, EditorIntent.Save)
            assertEquals(EditorQuestion.Changed, viewModel.state.value.question)
            assertEquals("theirs", textOf(path))

            send(viewModel, answer(EditorAnswer.Dismiss))
            assertNull(viewModel.state.value.question)
            assertEquals("theirs", textOf(path))
            assertEquals("old!", viewModel.text)

            send(viewModel, EditorIntent.Save, answer(EditorAnswer.Dismiss))
            send(viewModel, EditorIntent.Save)
            send(viewModel, answer(EditorAnswer.Replace))
            assertEquals("old!", textOf(path))
            assertFalse(viewModel.state.value.canSave)
        }

    @Test
    fun `a copy leaves the changed file alone and is then the file that is open, also after a restart`() =
        runTest {
            val viewModel = open("old")
            viewModel.type("!")
            advanceUntilIdle()
            files.files[path] = "theirs".encodeToByteArray()
            send(viewModel, EditorIntent.Save)
            send(viewModel, answer(EditorAnswer.SaveCopy))

            assertEquals("theirs", textOf(path))
            assertEquals("old!", textOf(copy))
            assertEquals(copy, viewModel.state.value.path)
            assertEquals(
                EditorMessage.Kind.SavedCopy("a (2).cfg"),
                viewModel.state.value.message
                    ?.kind,
            )
            assertEquals(emptyMap<FsPath, Any>(), drafts.drafts)

            assertEquals(copy, open().state.value.path)
        }

    @Test
    fun `leaving with unsaved text asks, and Keep editing stays`() =
        runTest {
            val viewModel = open("old")
            viewModel.type("!")
            send(viewModel, EditorIntent.Back)
            assertEquals(EditorQuestion.Unsaved, viewModel.state.value.question)
            assertFalse(viewModel.state.value.closed)

            send(viewModel, answer(EditorAnswer.Dismiss))
            assertNull(viewModel.state.value.question)
            assertFalse(viewModel.state.value.closed)
            assertEquals("old!", viewModel.text)
            assertEquals("old", textOf(path))
        }

    @Test
    fun `leaving with Save saves and closes, and with Discard drops the text and its draft`() =
        runTest {
            val saving = open("old")
            saving.type("!")
            send(saving, EditorIntent.Back)
            send(saving, answer(EditorAnswer.Save))
            assertTrue(saving.state.value.closed)
            assertEquals("old!", textOf(path))

            val discarding = open()
            discarding.type("?")
            advanceUntilIdle()
            send(discarding, EditorIntent.Back)
            send(discarding, answer(EditorAnswer.Discard), EditorIntent.Stopped)
            assertTrue(discarding.state.value.closed)
            assertEquals("old!", textOf(path))
            assertEquals(emptyMap<FsPath, Any>(), drafts.drafts)
        }

    @Test
    fun `leaving stays when the save fails, and goes on after a question`() =
        runTest {
            val viewModel = open("old")
            viewModel.type("!")
            send(viewModel, EditorIntent.Back)
            files.nextWrite = FileWriteResult.Failed(FsError.VolumeUnavailable)
            send(viewModel, answer(EditorAnswer.Save))
            assertFalse(viewModel.state.value.closed)
            assertEquals(
                EditorMessage.Kind.NotSaved(FsError.VolumeUnavailable),
                viewModel.state.value.message
                    ?.kind,
            )
            assertEquals("old!", viewModel.text)
            assertEquals("old!", drafts.drafts[path]?.text)

            files.files[path] = "theirs".encodeToByteArray()
            send(viewModel, EditorIntent.Back)
            send(viewModel, answer(EditorAnswer.Save))
            assertEquals(EditorQuestion.Changed, viewModel.state.value.question)
            send(viewModel, answer(EditorAnswer.Replace))
            assertTrue(viewModel.state.value.closed)
            assertEquals("old!", textOf(path))
        }

    @Test
    fun `unsaved text of a file that is read only now can leave as a copy`() =
        runTest {
            val before = open("old")
            before.type("!")
            advanceUntilIdle()
            files.readOnly += path

            val viewModel = open()
            assertEquals("old!", viewModel.text)
            assertFalse(viewModel.state.value.canSave)
            send(viewModel, EditorIntent.Save, EditorIntent.Back)
            assertEquals("old", textOf(path))
            assertEquals(EditorQuestion.Unsaved, viewModel.state.value.question)

            send(viewModel, answer(EditorAnswer.SaveCopy))
            assertTrue(viewModel.state.value.closed)
            assertEquals("old", textOf(path))
            assertEquals("old!", textOf(viewModel.state.value.path))
            assertTrue(drafts.drafts.isEmpty())
        }

    @Test
    fun `Back while a save runs closes when it is done`() =
        runTest {
            val viewModel = open("old")
            viewModel.type("!")
            val gate = CompletableDeferred<Unit>()
            files.gate = gate
            send(viewModel, EditorIntent.Save, EditorIntent.Back)
            assertFalse(viewModel.state.value.closed)
            gate.complete(Unit)
            advanceUntilIdle()
            assertTrue(viewModel.state.value.closed)
            assertEquals("old!", textOf(path))
        }

    @Test
    fun `unsaved text comes back after Android closed the app, but is never in saved state`() =
        runTest {
            val viewModel = open("old")
            viewModel.type("secret")
            viewModel.onIntent(EditorIntent.Stopped)
            runCurrent()
            assertEquals("oldsecret", drafts.drafts[path]?.text)
            assertTrue(saved.keys().none { "secret" in saved.get<Any>(it).toString() })

            val again = open()
            assertEquals("oldsecret", again.text)
            assertEquals(
                EditorMessage.Kind.Restored,
                again.state.value.message
                    ?.kind,
            )
            send(again, EditorIntent.Save)
            assertEquals("oldsecret", textOf(path))
            assertEquals(emptyMap<FsPath, Any>(), drafts.drafts)
        }

    @Test
    fun `unsaved text comes back when its file is gone or no longer text`() =
        runTest {
            open("old").type("!")
            advanceUntilIdle()
            files.files -= path
            assertEquals("old!", open().text)

            files.files[path] = ByteArray(10)
            val viewModel = open()
            assertEquals("old!", viewModel.text)
            send(viewModel, EditorIntent.Save)
            assertEquals(EditorQuestion.Changed, viewModel.state.value.question)
        }

    @Test
    fun `undoing every change takes the draft away`() =
        runTest {
            val viewModel = open("old")
            viewModel.type("!")
            advanceUntilIdle()
            send(viewModel, EditorIntent.Undo)
            assertEquals("old", viewModel.text)
            assertEquals(emptyMap<FsPath, Any>(), drafts.drafts)
            send(viewModel, EditorIntent.Redo)
            assertEquals("old!", drafts.drafts[path]?.text)
        }

    @Test
    fun `a change made while the draft is written gets into the next one`() =
        runTest {
            val viewModel = open("old")
            val gate = CompletableDeferred<Unit>()
            drafts.gate = gate
            viewModel.type("1")
            advanceTimeBy(1_500)
            viewModel.type("2")
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals("old12", drafts.drafts[path]?.text)
        }

    @Test
    fun `a draft that waits while a copy is saved does not come back for the first file`() =
        runTest {
            val viewModel = open("old")
            files.files[path] = "theirs".encodeToByteArray()
            val gate = CompletableDeferred<Unit>()
            drafts.gate = gate
            viewModel.type("!")
            advanceTimeBy(1_500)
            viewModel.onIntent(EditorIntent.Save)
            runCurrent()
            viewModel.onIntent(answer(EditorAnswer.SaveCopy))
            runCurrent()
            viewModel.onIntent(EditorIntent.Stopped)
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals("old!", textOf(viewModel.state.value.path))
            assertTrue(drafts.drafts.isEmpty())
        }

    @Test
    fun `a draft that says it all is not written again`() =
        runTest {
            val viewModel = open("old")
            viewModel.type("!")
            advanceUntilIdle()
            send(viewModel, EditorIntent.Stopped)
            assertEquals(1, drafts.saves)
        }

    @Test
    fun `a device too full for the draft is said once`() =
        runTest {
            val viewModel = open("old")
            drafts.fails = true
            viewModel.type("!")
            advanceUntilIdle()
            val message = viewModel.state.value.message
            assertEquals(EditorMessage.Kind.DraftNotKept, message?.kind)
            viewModel.type("!")
            advanceUntilIdle()
            assertEquals(message, viewModel.state.value.message)
        }

    @Test
    fun `a character that ISO-8859-1 does not have offers UTF-8`() =
        runTest {
            files.files[path] = byteArrayOf(0xE9.toByte())
            val viewModel = open()
            assertEquals(
                TextEncoding.Latin1,
                viewModel.state.value.document
                    ?.format
                    ?.encoding,
            )
            viewModel.type("€")
            send(viewModel, EditorIntent.Save)
            assertEquals(EditorQuestion.CannotEncode(SaveAs.File), viewModel.state.value.question)
            assertEquals(1, files.files[path]?.size)

            send(viewModel, answer(EditorAnswer.SaveUtf8))
            assertEquals("é€", textOf(path))
            assertEquals(
                TextEncoding.Utf8,
                viewModel.state.value.document
                    ?.format
                    ?.encoding,
            )
        }

    @Test
    fun `what cannot open says why`() =
        runTest {
            assertEquals(OpenProblem.Failed(FsError.NotFound), open().state.value.problem)
            files.files[path] = ByteArray(10)
            val viewModel = open()
            assertEquals(OpenProblem.NotText, viewModel.state.value.problem)
            send(viewModel, EditorIntent.Back)
            assertTrue(viewModel.state.value.closed)
        }

    @Test
    fun `find follows what is typed and what is edited, and Back closes it first`() =
        runTest {
            val viewModel = open("one two one")
            send(viewModel, EditorIntent.Find(FindIntent.Open(cursor = 1)), EditorIntent.Find(FindIntent.Type("ONE")))
            assertEquals(8..10, viewModel.state.value.currentMatch)
            send(viewModel, EditorIntent.Find(FindIntent.Next))
            assertEquals(0..2, viewModel.state.value.currentMatch)
            send(viewModel, EditorIntent.Find(FindIntent.Previous))
            assertEquals(8..10, viewModel.state.value.currentMatch)
            viewModel.type(" one")
            advanceUntilIdle()
            assertEquals(
                3,
                viewModel.state.value.find
                    ?.matches
                    ?.starts
                    ?.size,
            )

            send(viewModel, EditorIntent.Back)
            assertNull(viewModel.state.value.find)
            assertFalse(viewModel.state.value.closed)
        }
}
