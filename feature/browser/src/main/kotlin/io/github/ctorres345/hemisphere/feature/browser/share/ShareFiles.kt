package io.github.ctorres345.hemisphere.feature.browser.share

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.archive
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.open.ANY_TYPE
import io.github.ctorres345.hemisphere.feature.browser.open.mimeTypeOf
import io.github.ctorres345.hemisphere.feature.browser.open.withoutUnpacking
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.actionTarget
import io.github.ctorres345.hemisphere.feature.browser.selection.isReadOnly
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting
import io.github.ctorres345.hemisphere.feature.browser.selection.withoutSelected
import io.github.ctorres345.hemisphere.feature.browser.withMessage

/**
 * The [files] that the user wants to send to another app, shown in [pane] with [folder] open. Never empty.
 * [selected] is whether they are the selection, not the one row whose menu was used.
 */
data class FilesToShare(
    val pane: PaneId,
    val folder: FsPath,
    val files: List<LocatedEntry>,
    val selected: Boolean,
) {
    internal val paths: List<FsPath> get() = files.map { it.path }

    /** The type every file has: their own when they agree, else any image, any video and so on, else any type. */
    internal val mimeType: String
        get() {
            val types = files.mapTo(LinkedHashSet()) { mimeTypeOf(it.entry.name) }
            val families = types.mapTo(HashSet()) { it.substringBefore('/') }
            return types.singleOrNull() ?: families.singleOrNull()?.let { "$it/*" } ?: ANY_TYPE
        }
}

/** [what] waiting for the screen to open the share sheet. A new [id] for each press, so the same files go again. */
data class Sharing(
    val id: Int,
    val what: FilesToShare,
)

/** Why no share sheet opened. Nothing was sent, not even the files that were fine. */
sealed interface ShareProblem {
    /** More files than Android lets one app hand to another. */
    data object TooMany : ShareProblem

    /** One of the files could not be handed over. [single] is whether it was the only one. */
    data class Failed(
        val error: FsError,
        val single: Boolean,
    ) : ShareProblem
}

/** What can change `BrowserUiState.sharing`. Wrapped in `BrowserResult.Share`. */
sealed interface ShareResult {
    /** The user pressed Share: the screen is to open the share sheet. */
    data class Asked(
        val what: FilesToShare,
    ) : ShareResult

    /** The sharing [id] ended: the share sheet opened, or [problem] says why not. */
    data class Ended(
        val id: Int,
        val problem: ShareProblem?,
    ) : ShareResult
}

/**
 * The files [intent] shares from this tab of [pane]; null for another intent, a folder, or a tap to drop
 * ([actionTarget]).
 */
internal fun TabState.filesToShare(
    pane: PaneId,
    intent: PaneIntent,
): FilesToShare? {
    if (intent !is PaneIntent.Act || intent.action != SelectionAction.Share) return null
    return actionTarget(intent)
        ?.takeIf { target -> target.items.all { it.entry.kind == Entry.Kind.File } }
        ?.let { FilesToShare(pane, it.folder, it.items, selected = intent.entry == null) }
}

/** Pure: no I/O, no coroutines, no clock. New files replace those still waiting, whose end is then ignored. */
internal fun reduceShare(
    state: BrowserUiState,
    result: ShareResult,
): BrowserUiState =
    when (result) {
        is ShareResult.Asked -> {
            val id = state.lastSharingId + 1
            val asked = state.copy(sharing = Sharing(id, result.what), lastSharingId = id)
            if (result.what.files.any { it.isReadOnly }) asked.withMessage(BrowserMessage.Kind.Unpacking) else asked
        }

        is ShareResult.Ended -> {
            if (state.sharing?.id != result.id) return state
            val what = state.sharing.what
            val done = state.copy(sharing = null).withoutUnpacking()
            if (result.problem == null) {
                done.withoutSelected(what.pane, what.files)
            } else {
                done.withMessage(BrowserMessage.Kind.NotShared(result.problem))
            }
        }
    }

/**
 * This state without files the user gave up on before the share sheet opened, by leaving their folder or clearing the
 * selection: on a slow card it must not open later.
 */
internal fun BrowserUiState.withoutStaleSharing(): BrowserUiState {
    val what = sharing?.what ?: return this
    val wanted = isIn(what.pane, what.folder) && (!what.selected || panes.getValue(what.pane).tab.selecting)
    return if (wanted) this else copy(sharing = null).withoutUnpacking()
}
