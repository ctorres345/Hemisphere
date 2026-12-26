package io.github.ctorres345.hemisphere.feature.editor

import io.github.ctorres345.hemisphere.core.domain.text.ReadOnlyReason
import io.github.ctorres345.hemisphere.core.domain.text.TextFile
import io.github.ctorres345.hemisphere.core.domain.text.TextRows
import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.TextDraft
import io.github.ctorres345.hemisphere.core.model.TextFormat

/** At [start], [removed] gave way to [added]. */
data class TextChange(
    val start: Int,
    val removed: String,
    val added: String,
) {
    val isEmpty: Boolean get() = removed.isEmpty() && added.isEmpty()

    fun applyTo(text: String): String = StringBuilder(text).replace(start, start + removed.length, added).toString()

    fun reversed() = TextChange(start, removed = added, added = removed)

    /** Without what is the same before and after: a keyboard can send a whole word for each letter typed. */
    fun trimmed(): TextChange {
        val head = removed.commonPrefixWith(added).length
        val oldRest = removed.substring(head)
        val newRest = added.substring(head)
        val tail = oldRest.commonSuffixWith(newRest).length
        return TextChange(start + head, oldRest.dropLast(tail), newRest.dropLast(tail))
    }
}

/**
 * The open text. [saved] is what the file holds, or null when that is not known, as with a draft of a file that
 * changed since. [canSave] is false for a draft of a file that can no longer be changed. [undo] and [redo] are the
 * changes to take back or make again, the next one last.
 *
 * [revision] grows when the text changes other than by typing. The text view sends it back with each edit, so an edit
 * made to a text that is no longer the one here is told apart.
 */
data class EditorDocument(
    val text: String,
    val saved: String?,
    val format: TextFormat,
    val version: FileVersion,
    val readOnly: ReadOnlyReason? = null,
    val rows: TextRows? = null,
    val canSave: Boolean = true,
    val undo: List<TextChange> = emptyList(),
    val redo: List<TextChange> = emptyList(),
    val revision: Int = 0,
) {
    val isDirty: Boolean by lazy { text != saved }

    val draft: TextDraft get() = TextDraft(text, format, version)

    companion object {
        fun of(file: TextFile) =
            EditorDocument(file.text, file.text, file.format, file.version, file.readOnly, file.rows)

        /** The user's [draft] of [file], which may have changed since, or be gone. */
        fun of(
            draft: TextDraft,
            file: TextFile?,
        ) = EditorDocument(
            text = draft.text,
            saved = file?.text?.takeIf { file.version == draft.version },
            format = draft.format,
            version = draft.version,
            canSave = file?.readOnly != ReadOnlyReason.Storage,
        )
    }
}

/** This text with [change], which can be taken back. Typing on joins the last change, one word at a time. */
internal fun EditorDocument.edited(change: TextChange): EditorDocument {
    val edit = change.trimmed()
    if (readOnly != null || edit.isEmpty || !text.startsWith(edit.removed, edit.start)) return this
    val joined = undo.lastOrNull()?.joinedWith(edit)
    val changes = if (joined == null) undo + edit else undo.dropLast(1) + joined
    return copy(text = edit.applyTo(text), undo = changes.withinLimit(), redo = emptyList())
}

internal fun EditorDocument.undone(): EditorDocument {
    val change = undo.lastOrNull() ?: return this
    return copy(
        text = change.reversed().applyTo(text),
        undo = undo.dropLast(1),
        redo = redo + change,
        revision = revision + 1,
    )
}

internal fun EditorDocument.redone(): EditorDocument {
    val change = redo.lastOrNull() ?: return this
    return copy(text = change.applyTo(text), undo = undo + change, redo = redo.dropLast(1), revision = revision + 1)
}

/** This and [next] as one change, when the user typed on, or deleted on; null when they are to be undone apart. */
private fun TextChange.joinedWith(next: TextChange): TextChange? =
    when {
        removed.isEmpty() && next.removed.isEmpty() && next.start == start + added.length &&
            !next.startsWordAfter(
                this,
            )
        -> {
            copy(added = added + next.added)
        }

        added.isEmpty() && next.added.isEmpty() && next.start + next.removed.length == start -> {
            TextChange(next.start, next.removed + removed, added = "")
        }

        else -> {
            null
        }
    }

/** Pasted text stays apart too, as does each line. */
private fun TextChange.startsWordAfter(last: TextChange): Boolean =
    added.length > 2 || added == "\n" || (last.added.last().isWhitespace() && !added.first().isWhitespace())

/** Without the oldest changes, once there are too many or they hold too much text. */
private fun List<TextChange>.withinLimit(): List<TextChange> {
    var chars = 0
    val kept =
        takeLast(MAX_CHANGES).takeLastWhile { change ->
            chars += change.removed.length + change.added.length
            chars <= MAX_UNDO_CHARS
        }
    return if (kept.size == size) this else kept
}

private const val MAX_CHANGES = 1_000
private const val MAX_UNDO_CHARS = 4 * 1024 * 1024
