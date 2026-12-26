package io.github.ctorres345.hemisphere.feature.editor

import io.github.ctorres345.hemisphere.core.domain.text.SaveTextResult
import io.github.ctorres345.hemisphere.core.model.TextEncoding

/** Pure: no I/O, no coroutines, no clock. */
fun reduce(
    state: EditorUiState,
    result: EditorResult,
): EditorUiState =
    when (result) {
        is EditorResult.SettingsLoaded -> state.copy(settings = result.settings)
        is EditorResult.Opened -> state.opened(result)
        is EditorResult.NotOpened -> state.copy(problem = result.problem)
        is EditorResult.OfText -> state.changed { it.after(result) }
        is EditorResult.SaveStarted -> state.copy(saving = true, question = null, leaving = result.leaving)
        is EditorResult.SaveEnded -> state.copy(saving = false).saveEnded(result)
        EditorResult.LeaveAfterSave -> state.copy(leaving = true)
        is EditorResult.Asked -> state.copy(question = result.question)
        EditorResult.QuestionClosed -> state.copy(question = null, leaving = false)
        EditorResult.Closed -> state.copy(closed = true, question = null)
        is EditorResult.Find -> state.copy(find = reduceFind(state, result.result))
        is EditorResult.MessageRaised -> state.withMessage(result.kind)
        is EditorResult.MessageCleared -> state.copy(message = state.message?.takeIf { it.id != result.id })
    }

private fun EditorDocument.after(result: EditorResult.OfText): EditorDocument =
    when (result) {
        is EditorResult.Edited -> if (revision == result.revision) edited(result.change) else this
        EditorResult.Undone -> undone()
        EditorResult.Redone -> redone()
    }

private fun EditorUiState.changed(change: (EditorDocument) -> EditorDocument) = copy(document = document?.let(change))

private fun EditorUiState.withMessage(kind: EditorMessage.Kind): EditorUiState {
    val id = lastMessageId + 1
    return copy(message = EditorMessage(id, kind), lastMessageId = id)
}

/** A draft that says the same as the file is one that a crash left right after its save. */
private fun EditorUiState.opened(result: EditorResult.Opened): EditorUiState {
    val (file, draft) = result
    return when {
        draft != null && draft.text != file?.text -> {
            copy(document = EditorDocument.of(draft, file)).withMessage(EditorMessage.Kind.Restored)
        }

        file != null -> {
            copy(document = EditorDocument.of(file))
        }

        else -> {
            this
        }
    }
}

private fun EditorUiState.saveEnded(ended: EditorResult.SaveEnded): EditorUiState =
    when (val result = ended.result) {
        is SaveTextResult.Saved -> {
            val saved = changed { it.savedAs(ended, result) }
            val copied = ended.saveAs == SaveAs.Copy
            val message =
                if (copied) {
                    EditorMessage.Kind.SavedCopy(
                        result.path.name.orEmpty(),
                    )
                } else {
                    EditorMessage.Kind.Saved
                }
            saved.copy(path = result.path).withMessage(message).askingAgain()
        }

        SaveTextResult.Changed -> {
            copy(question = EditorQuestion.Changed)
        }

        SaveTextResult.CannotEncode -> {
            if (ended.format.encoding == TextEncoding.Latin1) {
                copy(question = EditorQuestion.CannotEncode(ended.saveAs))
            } else {
                notSaved(EditorMessage.Kind.BrokenText)
            }
        }

        SaveTextResult.InUse -> {
            notSaved(EditorMessage.Kind.InUse)
        }

        is SaveTextResult.Failed -> {
            notSaved(EditorMessage.Kind.NotSaved(result.error))
        }
    }

/** This text once [result] says it is on storage. The file is one that can be saved to, whatever it was before. */
private fun EditorDocument.savedAs(
    ended: EditorResult.SaveEnded,
    result: SaveTextResult.Saved,
) = copy(saved = ended.text, format = ended.format, version = result.version, canSave = true)

private fun EditorUiState.notSaved(kind: EditorMessage.Kind) = copy(leaving = false).withMessage(kind)

/** What was typed while the save ran is not saved, so leaving asks once more. */
private fun EditorUiState.askingAgain(): EditorUiState =
    if (leaving && document?.isDirty == true) copy(leaving = false, question = EditorQuestion.Unsaved) else this
