package io.github.ctorres345.hemisphere.feature.browser.clipboard

import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.actionTarget
import io.github.ctorres345.hemisphere.feature.browser.selection.fileBytes

enum class ClipboardAction { Copy, Move }

/**
 * [items] to copy or move. In Single they wait on the clipboard tray (`ShellState.clipboard`)
 * until they are pasted; in Dual they go straight to the other pane and are never kept.
 */
data class Clipboard(
    val action: ClipboardAction,
    val items: List<LocatedEntry>,
) {
    val fileBytes: Long? get() = items.map { it.entry }.fileBytes()

    /** The folder all of them are in; null for search results from several. */
    val from: FsPath? get() = items.map { it.folder }.distinct().singleOrNull()
}

/** What the user can do on the clipboard tray. Wrapped in `BrowserIntent.Clipboard`. */
sealed interface ClipboardIntent {
    /** Paste into [into], the folder shown. Dropped unless it is still the open folder. */
    data class Paste(
        val into: FsPath,
    ) : ClipboardIntent

    data object Clear : ClipboardIntent
}

/** What Copy, Move and the clipboard tray can change. Wrapped in `BrowserResult.Clipboard`. */
sealed interface ClipboardResult {
    /** [clipboard], chosen in [pane], is on the tray, in place of what was there. */
    data class Filled(
        val pane: PaneId,
        val clipboard: Clipboard,
    ) : ClipboardResult

    /**
     * A job copies or moves [count] entries of [clipboard] into [into]; [skipped] more were gone. [pane] is
     * where they were chosen when they went straight to the other pane, null for a paste.
     */
    data class Queued(
        val clipboard: Clipboard,
        val into: FsPath,
        val count: Int,
        val skipped: Int = 0,
        val pane: PaneId? = null,
    ) : ClipboardResult

    /** Nothing was queued for [clipboard]. */
    data class Refused(
        val clipboard: Clipboard,
        val reason: ClipboardRefusal,
    ) : ClipboardResult

    data object Cleared : ClipboardResult
}

/** Why nothing was copied or moved. */
sealed interface ClipboardRefusal {
    /** Android keeps the destination, or one of the entries, private. */
    data object Private : ClipboardRefusal

    /** The destination is inside an archive, which is only read. */
    data object IntoArchive : ClipboardRefusal

    /** The destination is one of the entries or inside one. */
    data object IntoItself : ClipboardRefusal

    /** A move into the folder the entries are in. */
    data object AlreadyThere : ClipboardRefusal

    /** A job that is not finished uses one of the paths. */
    data object InUse : ClipboardRefusal

    /** Every entry was deleted or moved away since. */
    data object Gone : ClipboardRefusal

    /** The queue could not save the job, as when the device's own storage is full. */
    data object NotSaved : ClipboardRefusal

    /** A folder that the entries are in could not be read, so it is not known which are still there. */
    data class Unreadable(
        val error: FsError,
    ) : ClipboardRefusal
}

/** What a message about the clipboard says. */
sealed interface ClipboardNotice {
    data class Filled(
        val count: Int,
    ) : ClipboardNotice

    /** The job was queued. [folder] is the destination's name, null when it is not known. */
    data class Queued(
        val action: ClipboardAction,
        val count: Int,
        val folder: String?,
        val skipped: Int,
    ) : ClipboardNotice

    data class Refused(
        val action: ClipboardAction,
        val reason: ClipboardRefusal,
    ) : ClipboardNotice
}

/** What [intent] copies or moves; null for any other intent, and for a tap that must be dropped ([actionTarget]). */
internal fun TabState.clipboardFor(intent: PaneIntent): Clipboard? {
    val action =
        when ((intent as? PaneIntent.Act)?.action) {
            SelectionAction.Copy -> ClipboardAction.Copy
            SelectionAction.Move -> ClipboardAction.Move
            else -> return null
        }
    return actionTarget(intent)?.let { Clipboard(action, it.items) }
}
