package io.github.ctorres345.hemisphere.feature.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.domain.text.DeleteTextDraftUseCase
import io.github.ctorres345.hemisphere.core.domain.text.FindInTextUseCase
import io.github.ctorres345.hemisphere.core.domain.text.GetTextDraftUseCase
import io.github.ctorres345.hemisphere.core.domain.text.OpenTextFileUseCase
import io.github.ctorres345.hemisphere.core.domain.text.OpenTextResult
import io.github.ctorres345.hemisphere.core.domain.text.SaveTextCopyUseCase
import io.github.ctorres345.hemisphere.core.domain.text.SaveTextDraftUseCase
import io.github.ctorres345.hemisphere.core.domain.text.SaveTextFileUseCase
import io.github.ctorres345.hemisphere.core.domain.text.SaveTextResult
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.TextEncoding
import io.github.ctorres345.hemisphere.core.model.TextFormat
import io.github.ctorres345.hemisphere.core.model.decodeFsPath
import io.github.ctorres345.hemisphere.core.model.encode
import io.github.ctorres345.hemisphere.core.mvi.MviViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Edits one text file. What is not saved yet is also kept as a draft in a private file: soon after each change, and at
 * once when the app goes to the background. The draft goes when the text is saved or discarded.
 *
 * Only the path is in the [SavedStateHandle], as a copy the user saved is then the file that is open. The text never
 * is: it can be far larger than Android lets an app save there.
 */
@HiltViewModel(assistedFactory = EditorViewModelFactory::class)
class EditorViewModel
    @AssistedInject
    @Suppress("LongParameterList") // One use case per action (architecture §6.2), and Hilt fills them in.
    constructor(
        @Assisted path: FsPath,
        private val savedState: SavedStateHandle,
        observeSettings: ObserveSettingsUseCase,
        private val openTextFile: OpenTextFileUseCase,
        private val saveTextFile: SaveTextFileUseCase,
        private val saveTextCopy: SaveTextCopyUseCase,
        private val getTextDraft: GetTextDraftUseCase,
        saveTextDraft: SaveTextDraftUseCase,
        deleteTextDraft: DeleteTextDraftUseCase,
        private val findInText: FindInTextUseCase,
    ) : MviViewModel<EditorUiState, EditorIntent, EditorResult>(
            EditorUiState(savedState.savedPath() ?: path),
            ::reduce,
        ) {
        private val drafts =
            DraftKeeper(
                state = state,
                save = saveTextDraft::invoke,
                delete = deleteTextDraft::invoke,
                onNotKept = { emit(EditorResult.MessageRaised(EditorMessage.Kind.DraftNotKept)) },
            )
        private var searching: Job? = null

        init {
            viewModelScope.launch {
                observeSettings().collect { emit(EditorResult.SettingsLoaded(it)) }
            }
            viewModelScope.launch { open(state.value.path) }
        }

        override fun onIntent(intent: EditorIntent) {
            when (intent) {
                is EditorIntent.Edit -> change(EditorResult.Edited(intent.change, intent.revision))
                EditorIntent.Undo -> change(EditorResult.Undone)
                EditorIntent.Redo -> change(EditorResult.Redone)
                EditorIntent.Save -> if (state.value.canSave) save(SaveAs.File)
                EditorIntent.Back -> back()
                is EditorIntent.Find -> onFind(intent.intent)
                is EditorIntent.Answer -> answered(intent.answer)
                EditorIntent.Stopped -> viewModelScope.launch { drafts.keep() }
                is EditorIntent.MessageShown -> emit(EditorResult.MessageCleared(intent.id))
            }
        }

        /** The user's unsaved text comes back whatever became of the file; saving then says what is wrong with it. */
        private suspend fun open(path: FsPath) {
            val draft = getTextDraft(path)
            val opened = openTextFile(path)
            emit(
                when {
                    opened is OpenTextResult.Opened -> EditorResult.Opened(opened.file, draft)
                    draft != null -> EditorResult.Opened(file = null, draft)
                    opened is OpenTextResult.Failed -> EditorResult.NotOpened(OpenProblem.Failed(opened.error))
                    else -> EditorResult.NotOpened(OpenProblem.NotText)
                },
            )
        }

        private fun change(result: EditorResult) {
            val before = state.value.document?.text
            emit(result)
            if (state.value.document?.text == before) return
            drafts.keepSoon(viewModelScope)
            if (state.value.find != null) search(jump = false)
        }

        private fun back() {
            val current = state.value
            when {
                current.find != null -> onFind(FindIntent.Close)
                current.saving -> emit(EditorResult.LeaveAfterSave)
                current.document?.isDirty == true -> emit(EditorResult.Asked(EditorQuestion.Unsaved))
                else -> viewModelScope.launch { close() }
            }
        }

        private fun answered(answer: EditorAnswer) {
            val question = state.value.question ?: return
            val leaving = state.value.leaving || question == EditorQuestion.Unsaved
            when (answer) {
                EditorAnswer.Save -> {
                    save(SaveAs.File, leaving)
                }

                EditorAnswer.Discard -> {
                    viewModelScope.launch { drafts.drop { emit(EditorResult.Closed) } }
                }

                EditorAnswer.Replace -> {
                    save(SaveAs.Replace, leaving)
                }

                EditorAnswer.SaveCopy -> {
                    save(SaveAs.Copy, leaving)
                }

                EditorAnswer.SaveUtf8 -> {
                    if (question is EditorQuestion.CannotEncode) save(question.saveAs, leaving, TextEncoding.Utf8)
                }

                EditorAnswer.Dismiss -> {
                    emit(EditorResult.QuestionClosed)
                }
            }
        }

        /** Goes on when the screen goes away meanwhile, so that a text that was saved leaves no draft. */
        private fun save(
            saveAs: SaveAs,
            leaving: Boolean = false,
            encoding: TextEncoding? = null,
        ) {
            val current = state.value
            val document = current.document ?: return
            if (current.saving) return
            val format = encoding?.let { document.format.copy(encoding = it, hasMark = false) } ?: document.format
            emit(EditorResult.SaveStarted(leaving))
            viewModelScope.launch {
                withContext(NonCancellable) {
                    val result = write(current.path, document, format, saveAs)
                    val end = { emit(EditorResult.SaveEnded(document.text, format, saveAs, result)) }
                    if (result is SaveTextResult.Saved) savedState[PATH_KEY] = result.path.encode()
                    // Under the drafts' lock, or a waiting draft goes back to the file the copy was made from.
                    if (result is SaveTextResult.Saved && saveAs == SaveAs.Copy) drafts.drop(end) else end()
                    drafts.keep()
                }
                if (state.value.leaving && state.value.document?.isDirty == false) close()
            }
        }

        private suspend fun write(
            path: FsPath,
            document: EditorDocument,
            format: TextFormat,
            saveAs: SaveAs,
        ): SaveTextResult =
            when (saveAs) {
                SaveAs.File -> saveTextFile(path, document.text, format, document.version)
                SaveAs.Replace -> saveTextFile(path, document.text, format, version = null)
                SaveAs.Copy -> saveTextCopy(path, document.text, format)
            }

        private suspend fun close() {
            drafts.keep()
            emit(EditorResult.Closed)
        }

        private fun onFind(intent: FindIntent) {
            emit(EditorResult.Find(intent.result()))
            if (intent is FindIntent.Type) search(jump = true)
        }

        /** Looks again after a short wait, as the user may type on. */
        private fun search(jump: Boolean) {
            searching?.cancel()
            searching =
                viewModelScope.launch {
                    delay(SEARCH_DELAY_MS)
                    val text = state.value.document?.text ?: return@launch
                    val query = state.value.find?.query ?: return@launch
                    emit(EditorResult.Find(FindResult.Found(text, query, findInText(text, query), jump)))
                }
        }

        private companion object {
            const val SEARCH_DELAY_MS = 150L
        }
    }

/** Hilt fills in the rest of [EditorViewModel]. */
@AssistedFactory
interface EditorViewModelFactory {
    fun create(path: FsPath): EditorViewModel
}

private fun FindIntent.result(): FindResult =
    when (this) {
        is FindIntent.Open -> FindResult.Opened(cursor)
        is FindIntent.Type -> FindResult.Typed(query)
        FindIntent.Next -> FindResult.Moved(by = 1)
        FindIntent.Previous -> FindResult.Moved(by = -1)
        FindIntent.Close -> FindResult.Closed
    }

private const val PATH_KEY = "path"

private fun SavedStateHandle.savedPath(): FsPath? =
    get<String>(PATH_KEY)?.let { (decodeFsPath(it) as? FsResult.Ok)?.value }
