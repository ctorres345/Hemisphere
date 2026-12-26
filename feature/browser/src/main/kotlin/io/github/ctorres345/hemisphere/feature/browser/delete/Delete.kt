package io.github.ctorres345.hemisphere.feature.browser.delete

import io.github.ctorres345.hemisphere.core.domain.files.NoTrashReason
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.actionTarget
import io.github.ctorres345.hemisphere.feature.browser.selection.deletes

/** [items], shown in [pane] while it has [folder] open, to delete. */
data class Deletion(
    val pane: PaneId,
    val folder: FsPath,
    val items: List<LocatedEntry>,
) {
    init {
        require(items.isNotEmpty()) { "a delete names at least one entry" }
    }

    val entries: List<Entry> get() = items.map { it.entry }
    val paths: List<FsPath> get() = items.map { it.path }
}

/**
 * The open danger dialog. Its yes deletes [what] for good: the entries it showed, whatever is selected by then.
 * [noTrash] says why there is no Trash for them; null when the user chose Delete forever.
 */
data class DeleteDialog(
    val what: Deletion,
    val noTrash: NoTrashReason? = null,
)

/** What the user can do in the danger dialog and on the message after a delete. Wrapped in `BrowserIntent.Delete`. */
sealed interface DeleteIntent {
    data object Confirm : DeleteIntent

    data object Dismiss : DeleteIntent

    /** Undo the delete that [job] does or did. */
    data class Undo(
        val job: JobId,
    ) : DeleteIntent

    /** The user went to the Trash screen, where what was deleted can be put back or deleted for good. */
    data object OpenTrash : DeleteIntent
}

/** What a delete can change. Wrapped in `BrowserResult.Delete`. */
sealed interface DeleteResult {
    /** The user has to agree first: [dialog] opens. */
    data class Asked(
        val dialog: DeleteDialog,
    ) : DeleteResult

    /** The dialog closed, with a yes or without. */
    data object Closed : DeleteResult

    /** [job] moves [what] to Trash. */
    data class Trashed(
        val what: Deletion,
        val job: JobId,
    ) : DeleteResult

    /** A job deletes [what] for good. */
    data class DeletedForever(
        val what: Deletion,
    ) : DeleteResult

    /** Nothing was queued. [undo] is the job whose Undo this was, when it can be tried again. */
    data class Refused(
        val reason: DeleteRefusal,
        val undo: JobId? = null,
    ) : DeleteResult

    /** A job puts back what was deleted. */
    data object UndoQueued : DeleteResult

    /** The Trash screen opened: from now on Undo may be out of date, so the message with it goes. */
    data object TrashOpened : DeleteResult
}

/** Why nothing was deleted, or put back. */
sealed interface DeleteRefusal {
    /** Android keeps one of the entries private. */
    data object Private : DeleteRefusal

    /** A job that is not finished uses one of the paths. */
    data object InUse : DeleteRefusal

    /** The queue could not save the job, as when the device's own storage is full. */
    data object NotSaved : DeleteRefusal

    /** It is too late to undo, or another job came after. */
    data object TooLate : DeleteRefusal

    /** The volume is gone, or the app cannot change it. */
    data class Unwritable(
        val error: FsError,
    ) : DeleteRefusal
}

/** What a message about a delete says. */
sealed interface DeleteNotice {
    /** The job its Undo button is for; null for a message without one. */
    val undoes: JobId? get() = null

    /** With Undo for [job]. */
    data class Trashed(
        val count: Int,
        val job: JobId,
    ) : DeleteNotice {
        override val undoes get() = job
    }

    data class DeletedForever(
        val count: Int,
    ) : DeleteNotice

    /** With Undo for the job [undo], if any. */
    data class Refused(
        val reason: DeleteRefusal,
        val undo: JobId? = null,
    ) : DeleteNotice {
        override val undoes get() = undo
    }

    data object UndoQueued : DeleteNotice
}

/** A press of Delete or, with [forever], of Delete forever. */
internal data class DeleteRequest(
    val what: Deletion,
    val forever: Boolean,
)

/** The delete [intent] asks for in this tab of [pane]. Null for any other intent, or a tap to drop ([actionTarget]). */
internal fun TabState.deleteRequestFor(
    pane: PaneId,
    intent: PaneIntent,
): DeleteRequest? {
    if (intent !is PaneIntent.Act || !intent.action.deletes) return null
    return actionTarget(intent)?.let { target ->
        DeleteRequest(
            what = Deletion(pane, target.folder, target.items),
            forever = target.action == SelectionAction.DeleteForever,
        )
    }
}
