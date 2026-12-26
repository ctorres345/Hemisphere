package io.github.ctorres345.hemisphere.feature.editor

import io.github.ctorres345.hemisphere.core.domain.text.ReadOnlyReason
import io.github.ctorres345.hemisphere.core.domain.text.SaveTextResult
import io.github.ctorres345.hemisphere.core.domain.text.TextMatches
import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.TextDraft
import io.github.ctorres345.hemisphere.core.model.TextEncoding
import io.github.ctorres345.hemisphere.core.model.TextFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorReducerTest {
    private val opened = EditorSamples.opened("one two")

    private fun EditorUiState.typed(
        text: String,
        at: Int = document?.text.orEmpty().length,
    ) = text.foldIndexed(this) { index, state, char ->
        state.edit(TextChange(at + index, removed = "", added = char.toString()))
    }

    private fun EditorUiState.edit(change: TextChange) =
        reduce(this, EditorResult.Edited(change, checkNotNull(document).revision))

    private fun EditorUiState.undo() = reduce(this, EditorResult.Undone)

    private fun EditorUiState.redo() = reduce(this, EditorResult.Redone)

    private val EditorUiState.text get() = document?.text

    private fun EditorUiState.ended(
        result: SaveTextResult,
        saveAs: SaveAs = SaveAs.File,
        text: String = document?.text.orEmpty(),
        encoding: TextEncoding = TextEncoding.Utf8,
    ) = reduce(this, EditorResult.SaveEnded(text, TextFormat(encoding), saveAs, result))

    @Test
    fun `typing is taken back a word at a time and made again`() {
        val typed = opened.typed(" three four")
        assertEquals("one two three four", typed.text)
        assertTrue(typed.canSave)

        val once = typed.undo()
        assertEquals("one two three ", once.text)
        assertEquals("one two ", once.undo().text)
        assertEquals("one two", once.undo().undo().text)
        assertFalse(once.undo().undo().canSave)
        assertEquals(
            once
                .undo()
                .undo()
                .document
                ?.text,
            once
                .undo()
                .undo()
                .undo()
                .text,
        )
        assertEquals(
            "one two three four",
            once
                .undo()
                .undo()
                .redo()
                .redo()
                .redo()
                .text,
        )
    }

    @Test
    fun `a new change after an undo leaves nothing to make again`() {
        val changed = opened.typed("!").undo().typed("?")
        assertEquals("one two?", changed.text)
        assertEquals("one two?", changed.redo().text)
    }

    @Test
    fun `deleting backwards is one change, and pasted text is one of its own`() {
        val deleted =
            opened
                .edit(TextChange(6, removed = "o", added = ""))
                .edit(TextChange(5, removed = "w", added = ""))
        assertEquals("one t", deleted.text)
        assertEquals("one two", deleted.undo().text)

        val pasted = opened.typed("a").edit(TextChange(8, removed = "", added = "pasted text"))
        assertEquals("one twoa", pasted.undo().text)
    }

    @Test
    fun `a keyboard that sends the whole word for each letter counts as typing`() {
        val typed =
            opened
                .edit(TextChange(4, removed = "two", added = "twos"))
                .edit(TextChange(4, removed = "twos", added = "twose"))
        assertEquals("one twose", typed.text)
        assertEquals("one two", typed.undo().text)
        assertEquals(1, typed.document?.undo?.size)
    }

    @Test
    fun `an edit made to a text that is no longer shown is dropped`() {
        val undone = opened.typed("abc").undo()
        val late = reduce(undone, EditorResult.Edited(TextChange(0, "", "x"), revision = 0))
        assertEquals("one two", late.text)
        assertEquals("one two", undone.edit(TextChange(0, removed = "nope", added = "x")).text)
    }

    @Test
    fun `the oldest changes go once they hold too much text`() {
        val big = "x".repeat(1024 * 1024)
        val changed = (1..6).fold(opened) { state, _ -> state.edit(TextChange(0, "", big)) }
        assertEquals(4, changed.document?.undo?.size)
    }

    @Test
    fun `a text that can only be read stays as it is`() {
        val file = EditorSamples.file("text", ReadOnlyReason.Storage)
        val state = reduce(EditorSamples.unread, EditorResult.Opened(file, draft = null))
        assertEquals("text", state.typed("x").text)
        assertFalse(state.typed("x").canSave)
    }

    @Test
    fun `unsaved text comes back, and one that was saved after all does not count`() {
        val file = EditorSamples.file("file")

        fun open(draft: TextDraft) = reduce(EditorSamples.unread, EditorResult.Opened(file, draft))

        val back = open(TextDraft("mine", TextFormat(), file.version))
        assertEquals("mine", back.text)
        assertEquals("file", back.document?.saved)
        assertEquals(EditorMessage.Kind.Restored, back.message?.kind)

        val changedSince = open(TextDraft("mine", TextFormat(), FileVersion("older")))
        assertNull(changedSince.document?.saved)
        assertEquals(FileVersion("older"), changedSince.document?.version)

        val same = open(TextDraft("file", TextFormat(), FileVersion("older")))
        assertFalse(same.canSave)
        assertNull(same.message)

        val readOnlyNow =
            reduce(
                EditorSamples.unread,
                EditorResult.Opened(
                    EditorSamples.file("file", ReadOnlyReason.Storage),
                    TextDraft("mine", TextFormat(), file.version),
                ),
            )
        assertEquals("mine", readOnlyNow.text)
        assertTrue(readOnlyNow.document?.isDirty == true)
        assertFalse(readOnlyNow.canSave)

        val fileGone =
            reduce(EditorSamples.unread, EditorResult.Opened(null, TextDraft("mine", TextFormat(), file.version)))
        assertEquals("mine", fileGone.text)
        assertTrue(fileGone.canSave)
    }

    @Test
    fun `a save makes the text the file's, except for what was typed meanwhile`() {
        val saving = reduce(opened.typed("!"), EditorResult.SaveStarted(leaving = true))
        assertTrue(saving.saving)
        val saved = saving.ended(SaveTextResult.Saved(EditorSamples.path, FileVersion("2")))
        assertFalse(saved.saving)
        assertFalse(saved.canSave)
        assertTrue(saved.leaving)
        assertEquals(FileVersion("2"), saved.document?.version)

        val typedOn =
            saving
                .typed(
                    "?",
                ).ended(SaveTextResult.Saved(EditorSamples.path, FileVersion("2")), text = "one two!")
        assertTrue(typedOn.canSave)
        assertFalse(typedOn.leaving)
        assertEquals(EditorQuestion.Unsaved, typedOn.question)
    }

    @Test
    fun `what stops a save asks or says why, and keeps the text`() {
        val changed = opened.typed("!")
        assertEquals(EditorQuestion.Changed, changed.ended(SaveTextResult.Changed).question)
        assertEquals(
            EditorQuestion.CannotEncode(SaveAs.Copy),
            changed.ended(SaveTextResult.CannotEncode, SaveAs.Copy, encoding = TextEncoding.Latin1).question,
        )
        val halfOfAnEmoji = changed.ended(SaveTextResult.CannotEncode)
        assertNull(halfOfAnEmoji.question)
        assertEquals(EditorMessage.Kind.BrokenText, halfOfAnEmoji.message?.kind)

        val leaving = reduce(changed, EditorResult.SaveStarted(leaving = true))
        for ((result, kind) in listOf(
            SaveTextResult.InUse to EditorMessage.Kind.InUse,
            SaveTextResult.Failed(FsError.NoSpace) to EditorMessage.Kind.NotSaved(FsError.NoSpace),
        )) {
            val ended = leaving.ended(result)
            assertEquals(kind, ended.message?.kind)
            assertFalse(ended.leaving)
            assertTrue(ended.canSave)
            assertEquals("one two!", ended.text)
        }
    }

    private fun EditorUiState.find(result: FindResult) = reduce(this, EditorResult.Find(result))

    @Test
    fun `find starts at the cursor and goes round`() {
        val text = "a b a b a"
        val found =
            EditorSamples
                .opened(text)
                .find(FindResult.Opened(cursor = 2))
                .find(FindResult.Typed("a"))
                .find(FindResult.Found(text, "a", TextMatches(listOf(0, 4, 8)), jump = true))
        assertEquals(4..4, found.currentMatch)
        val next = found.find(FindResult.Moved(1))
        assertEquals(8..8, next.currentMatch)
        assertEquals(0..0, next.find(FindResult.Moved(1)).currentMatch)
        assertEquals(8..8, next.find(FindResult.Moved(1)).find(FindResult.Moved(-1)).currentMatch)
        assertNull(next.find(FindResult.Closed).find)
    }

    @Test
    fun `matches of another text or other words are dropped, and none shows where the text changed`() {
        val finding = opened.find(FindResult.Opened(0)).find(FindResult.Typed("two"))
        val matches = TextMatches(listOf(4))
        assertNull(finding.find(FindResult.Found("other", "two", matches, jump = true)).currentMatch)
        assertNull(finding.find(FindResult.Found("one two", "one", matches, jump = true)).currentMatch)

        val found = finding.find(FindResult.Found("one two", "two", matches, jump = true))
        assertEquals(4..6, found.currentMatch)
        assertNull(found.edit(TextChange(0, "", "x")).currentMatch)
        val searchedAgain =
            found
                .edit(
                    TextChange(0, "", "x"),
                ).find(FindResult.Found("xone two", "two", TextMatches(listOf(5)), false))
        assertEquals(5..7, searchedAgain.currentMatch)
        assertEquals(found.find?.jumps, searchedAgain.find?.jumps)
    }

    @Test
    fun `only the message shown is cleared`() {
        val shown = reduce(opened, EditorResult.MessageRaised(EditorMessage.Kind.Saved))
        val newer = reduce(shown, EditorResult.MessageRaised(EditorMessage.Kind.InUse))
        assertEquals(newer, reduce(newer, EditorResult.MessageCleared(checkNotNull(shown.message).id)))
        assertNull(reduce(newer, EditorResult.MessageCleared(checkNotNull(newer.message).id)).message)
    }
}
