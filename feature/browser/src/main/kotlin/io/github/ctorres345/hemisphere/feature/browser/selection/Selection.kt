package io.github.ctorres345.hemisphere.feature.browser.selection

import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.archive
import io.github.ctorres345.hemisphere.core.model.isExtractable
import io.github.ctorres345.hemisphere.feature.browser.edit.mayBeText
import io.github.ctorres345.hemisphere.feature.browser.open.hasUnknownType
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/**
 * What the user can do with the selected rows, in the order a row's menu shows them, the deletes last.
 * [ShowInFolder] is for a search result only: it opens the folder that has it. [OpenInNewTab] is for a folder. The
 * action bar and the Dual header keep [DeleteForever] under More, out of the way of a quick press. [OpenWith],
 * [OpenInNewTab], [OpenAs], [EditText] and [AddBookmark] are in a row's menu only, as is [LookInside], for the image
 * of a disc: a tap on one opens another app, and on any other archive looks inside.
 */
enum class SelectionAction {
    LookInside,
    OpenInNewTab,
    OpenWith,
    OpenAs,
    EditText,
    ShowInFolder,
    Copy,
    Move,
    Rename,
    AddBookmark,
    Share,
    Extract,
    Compress,
    Details,
    Delete,
    DeleteForever,
}

/** What also works on something inside an archive, which is only read. */
private val READING_ACTIONS =
    setOf(
        SelectionAction.OpenInNewTab,
        SelectionAction.OpenWith,
        SelectionAction.OpenAs,
        SelectionAction.ShowInFolder,
        SelectionAction.Copy,
        SelectionAction.Share,
        SelectionAction.Details,
    )

/** Whether this can be done with something that is [readOnly] or not. */
internal fun SelectionAction.worksIn(readOnly: Boolean): Boolean = !readOnly || this in READING_ACTIONS

/** Whether this is the image of a disc, which emulators open whole. */
internal val Entry.isDiscImage: Boolean get() = kind == Entry.Kind.File && ArchiveType.of(name) == ArchiveType.Iso

/** Whether nothing can be changed or added where this tab is: inside an archive. */
internal val TabState.isReadOnly: Boolean get() = folder.archive != null

/** Whether the open folder is empty and shows a New folder button. */
internal val TabState.offersNewFolder: Boolean get() =
    hasNoRows && search == null && !lock.locked && !isReadOnly && listing.hiddenLeftOut == 0

/** Whether this row is in an archive. A search from inside one can find what is not. */
internal val LocatedEntry.isReadOnly: Boolean get() = folder.archive != null

/**
 * What a row's menu offers for this entry, [found] by a search or not, or in an archive and so [readOnly]. Some are for
 * files only, one for folders.
 */
internal fun Entry.rowActions(
    found: Boolean,
    readOnly: Boolean = false,
): List<SelectionAction> =
    SelectionAction.entries.filter { it.worksIn(readOnly) }.filter { action ->
        when (action) {
            SelectionAction.LookInside -> isDiscImage
            SelectionAction.OpenWith, SelectionAction.Share -> kind == Entry.Kind.File
            SelectionAction.OpenInNewTab, SelectionAction.AddBookmark -> kind == Entry.Kind.Folder
            SelectionAction.OpenAs -> hasUnknownType
            SelectionAction.EditText -> mayBeText
            SelectionAction.ShowInFolder -> found
            SelectionAction.Extract -> isExtractable
            else -> true
        }
    }

internal val SelectionAction.deletes: Boolean
    get() = this == SelectionAction.Delete || this == SelectionAction.DeleteForever

/** What can change one tab's selection. Wrapped in `PaneResult.Selection`. */
sealed interface SelectionResult {
    /**
     * A row was long-pressed. With nothing selected it starts the selection; otherwise it adds every
     * row between the anchor and this one, in listing order, and becomes the next range's anchor.
     */
    data class LongPressed(
        val key: EntryKey,
    ) : SelectionResult

    /** A row was tapped while selecting, or marked with Ⓨ: it joins or leaves the selection. */
    data class Toggled(
        val key: EntryKey,
    ) : SelectionResult

    data object SelectedAll : SelectionResult

    /** Clear, the header's close button, or Back. */
    data object Cleared : SelectionResult
}

/**
 * What the selection header and action bar show: "[count] selected", plus [fileBytes] when every
 * selected row is a file of known size (folder sizes are not counted in the MVP). Rename takes one item, Share
 * ([canShare]) only files, Extract ([canExtract]) one archive, and Show in folder one search result, [found] among
 * others. When one is [readOnly] only what reads them can run.
 */
data class SelectionSummary(
    val count: Int,
    val fileBytes: Long?,
    val canShare: Boolean = false,
    val canExtract: Boolean = false,
    val found: Boolean = false,
    val readOnly: Boolean = false,
) {
    val canRename: Boolean get() = count == 1

    /** Whether [action] can run on this selection. */
    fun allows(action: SelectionAction): Boolean = action.worksIn(readOnly) && fits(action)

    private fun fits(action: SelectionAction): Boolean =
        when (action) {
            SelectionAction.LookInside, SelectionAction.OpenWith, SelectionAction.OpenAs, SelectionAction.OpenInNewTab,
            SelectionAction.AddBookmark, SelectionAction.EditText,
            -> false

            SelectionAction.Rename -> canRename

            SelectionAction.Share -> canShare

            SelectionAction.ShowInFolder -> found && count == 1

            SelectionAction.Extract -> canExtract

            else -> count > 0
        }
}

/** The key that [entry], a row of the open folder, is selected by. */
fun TabState.keyOf(entry: Entry): EntryKey = folder.child(entry.name, entry.ref).key

/** The row that shows [entry] of the folder [from], or null when it does not show any more. */
internal fun TabState.rowOf(
    entry: Entry,
    from: FsPath,
): LocatedEntry? {
    val row = LocatedEntry(from, entry)
    val shows = if (search == null) from == folder else row.path.key.let { key -> rows.any { it.path.key == key } }
    return row.takeIf { shows }
}

/**
 * Whether Android keeps [entry], a row shown, private: it opens, but is never selected. A search finds nothing private.
 */
fun TabState.isLocked(entry: Entry): Boolean =
    search == null && entry.kind == Entry.Kind.Folder && lock.isChildLocked(entry.name)

/** True while any row is selected: taps toggle rows and Back clears the selection. */
val TabState.selecting: Boolean get() = selection.isNotEmpty()

/** The header and action bar for this tab's selection. */
fun TabState.selectionSummary(): SelectionSummary {
    val rows = rows.filter { it.path.key in selection }
    val selected = rows.map { it.entry }
    // While a refresh has not read every selected row yet, a sum would leave some out.
    val allRead = selecting && selected.size == selection.size
    return SelectionSummary(
        count = selection.size,
        fileBytes = if (allRead) selected.fileBytes() else null,
        canShare = allRead && selected.all { it.kind == Entry.Kind.File },
        canExtract = allRead && selected.singleOrNull()?.isExtractable == true,
        found = search != null,
        readOnly = rows.any { it.isReadOnly },
    )
}

/** The size of these entries when all are files of known size, else null: folder sizes are not counted. */
internal fun List<Entry>.fileBytes(): Long? {
    val sizes = map { if (it.kind == Entry.Kind.File) it.size else null }
    return if (sizes.all { it != null }) sizes.sumOf { it ?: 0L } else null
}

/**
 * Whether system Back stays in the app: it clears the selection first, else goes up a folder. At a
 * root with nothing selected the system takes it.
 */
val TabState.handlesBack: Boolean get() = selecting || canGoBack

/**
 * The selection change [intent] makes on this tab, or null when it is not a selection intent. While
 * selecting, a tap toggles the row and Back clears; a press from a folder no longer open is dropped.
 */
fun TabState.selectionResultFor(intent: PaneIntent): SelectionResult? =
    when {
        intent is PaneIntent.LongPress -> {
            rowOf(intent.entry, intent.from)?.let { SelectionResult.LongPressed(it.path.key) }
        }

        intent is PaneIntent.Mark -> {
            rowOf(intent.entry, intent.from)?.let { SelectionResult.Toggled(it.path.key) }
        }

        intent is PaneIntent.OpenEntry && selecting -> {
            rowOf(intent.entry, intent.from)?.let { SelectionResult.Toggled(it.path.key) }
        }

        intent is PaneIntent.SelectAll -> {
            SelectionResult.SelectedAll
        }

        intent is PaneIntent.ClearSelection || (intent is PaneIntent.Back && selecting) -> {
            SelectionResult.Cleared
        }

        else -> {
            null
        }
    }
