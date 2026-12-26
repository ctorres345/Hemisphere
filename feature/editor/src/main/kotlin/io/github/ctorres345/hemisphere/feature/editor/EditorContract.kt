package io.github.ctorres345.hemisphere.feature.editor

import io.github.ctorres345.hemisphere.core.domain.text.SaveTextResult
import io.github.ctorres345.hemisphere.core.domain.text.TextFile
import io.github.ctorres345.hemisphere.core.domain.text.TextMatches
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.TextDraft
import io.github.ctorres345.hemisphere.core.model.TextFormat

/**
 * Everything the editor shows. [document] is null until the file at [path] is read, or when [problem] says why it did
 * not open. [settings] is null until the saved settings are read; the layout pin in them picks the bars.
 *
 * [question] is the dialog on screen. While [leaving], the screen closes once the text is saved; [closed] is when it
 * is to close now.
 *
 * [message] is the one-off message to show in the snackbar, cleared by [EditorIntent.MessageShown]. [lastMessageId]
 * only grows, so a message never has the id of one already shown.
 */
data class EditorUiState(
    val path: FsPath,
    val settings: Settings? = null,
    val document: EditorDocument? = null,
    val problem: OpenProblem? = null,
    val find: FindState? = null,
    val saving: Boolean = false,
    val question: EditorQuestion? = null,
    val leaving: Boolean = false,
    val closed: Boolean = false,
    val message: EditorMessage? = null,
    val lastMessageId: Int = 0,
) {
    val name: String get() = path.name.orEmpty()

    /** Whether there is something to save, and it can be. A text that can only be read has nothing. */
    val canSave: Boolean get() = document?.isDirty == true && document.canSave && !saving

    /** Where the match that Find is at is in the text, or null while there is none. */
    val currentMatch: IntRange? get() = find?.rangeIn(document?.text.orEmpty())
}

/** Why the file did not open. */
sealed interface OpenProblem {
    data object NotText : OpenProblem

    data class Failed(
        val error: FsError,
    ) : OpenProblem
}

/** Find is open. [current] is the index of the match it is at, and [anchor] where the next search starts from. */
data class FindState(
    val query: String = "",
    val matches: TextMatches = TextMatches(),
    val current: Int = 0,
    val anchor: Int = 0,
    /** Whether [matches] are those of [query]. */
    val searched: Boolean = false,
    /** Grows each time the text is to scroll to the match, so that it does not when only the text changed. */
    val jumps: Int = 0,
) {
    /** Null when the text changed there since the search. */
    fun rangeIn(text: String): IntRange? {
        val start = matches.starts.getOrNull(current)
        val fits = start != null && query.isNotEmpty() && text.startsWith(query, start, ignoreCase = true)
        return if (start != null && fits) start until start + query.length else null
    }
}

/** What a save does with the file. */
enum class SaveAs {
    /** Takes the place of the file, unless it changed since it was opened. */
    File,

    /** Takes the place of whatever is there. */
    Replace,

    /** Makes a new file beside it. */
    Copy,
}

/** What a dialog asks. */
sealed interface EditorQuestion {
    /** Leaving with unsaved text. */
    data object Unsaved : EditorQuestion

    /** The file is no longer what was opened. */
    data object Changed : EditorQuestion

    /** The file's encoding does not have one of the characters. [saveAs] is what the save was to do. */
    data class CannotEncode(
        val saveAs: SaveAs,
    ) : EditorQuestion
}

data class EditorMessage(
    val id: Int,
    val kind: Kind,
) {
    sealed interface Kind {
        data object Saved : Kind

        data class SavedCopy(
            val name: String,
        ) : Kind

        /** The text is what the user left unsaved before. */
        data object Restored : Kind

        data object InUse : Kind

        /** No encoding can hold the text. */
        data object BrokenText : Kind

        /** The unsaved text could not be kept in case Android closes the app. */
        data object DraftNotKept : Kind

        data class NotSaved(
            val error: FsError,
        ) : Kind
    }
}

/** Everything the user can do in the editor. */
sealed interface EditorIntent {
    /** The text view made [change] to the text of [revision]. */
    data class Edit(
        val change: TextChange,
        val revision: Int,
    ) : EditorIntent

    data object Undo : EditorIntent

    data object Redo : EditorIntent

    data object Save : EditorIntent

    /** The back button or system Back: closes Find first, and asks before unsaved text is lost. */
    data object Back : EditorIntent

    /** Something in Find. */
    data class Find(
        val intent: FindIntent,
    ) : EditorIntent

    /** What the user picked in the dialog. */
    data class Answer(
        val answer: EditorAnswer,
    ) : EditorIntent

    /** The app went to the background, where Android can close it. */
    data object Stopped : EditorIntent

    /** The snackbar finished showing the message [id]. */
    data class MessageShown(
        val id: Int,
    ) : EditorIntent
}

sealed interface FindIntent {
    /** Opens Find. It looks from [cursor] on. */
    data class Open(
        val cursor: Int,
    ) : FindIntent

    data class Type(
        val query: String,
    ) : FindIntent

    data object Next : FindIntent

    data object Previous : FindIntent

    data object Close : FindIntent
}

enum class EditorAnswer { Save, Discard, Replace, SaveCopy, SaveUtf8, Dismiss }

/** Everything that can change [EditorUiState]. */
sealed interface EditorResult {
    data class SettingsLoaded(
        val settings: Settings,
    ) : EditorResult

    /** The file was read. [draft] is the text that the user left unsaved, which then shows instead. */
    data class Opened(
        val file: TextFile?,
        val draft: TextDraft?,
    ) : EditorResult

    data class NotOpened(
        val problem: OpenProblem,
    ) : EditorResult

    /** What only the text changes by. */
    sealed interface OfText : EditorResult

    data class Edited(
        val change: TextChange,
        val revision: Int,
    ) : OfText

    data object Undone : OfText

    data object Redone : OfText

    data class SaveStarted(
        val leaving: Boolean,
    ) : EditorResult

    /** The save of [text] in [format] ended with [result]. */
    data class SaveEnded(
        val text: String,
        val format: TextFormat,
        val saveAs: SaveAs,
        val result: SaveTextResult,
    ) : EditorResult

    /** The user leaves while a save is running. */
    data object LeaveAfterSave : EditorResult

    data class Asked(
        val question: EditorQuestion,
    ) : EditorResult

    data object QuestionClosed : EditorResult

    data object Closed : EditorResult

    /** Something changed in Find. */
    data class Find(
        val result: FindResult,
    ) : EditorResult

    data class MessageRaised(
        val kind: EditorMessage.Kind,
    ) : EditorResult

    data class MessageCleared(
        val id: Int,
    ) : EditorResult
}

sealed interface FindResult {
    data class Opened(
        val cursor: Int,
    ) : FindResult

    data class Typed(
        val query: String,
    ) : FindResult

    /** [text] has [query] at [matches]. With [jump] the text scrolls to the first one. */
    data class Found(
        val text: String,
        val query: String,
        val matches: TextMatches,
        val jump: Boolean,
    ) : FindResult

    /** To the match [by] further on, round the end. */
    data class Moved(
        val by: Int,
    ) : FindResult

    data object Closed : FindResult
}
