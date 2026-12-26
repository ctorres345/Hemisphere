package io.github.ctorres345.hemisphere.feature.browser.compress

import io.github.ctorres345.hemisphere.core.domain.files.CompressEntriesResult
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.KeepBothNames
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.stemLength
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.rename.NameDialog
import io.github.ctorres345.hemisphere.feature.browser.rename.NameProblem
import io.github.ctorres345.hemisphere.feature.browser.rename.NameResult
import io.github.ctorres345.hemisphere.feature.browser.rename.asNameProblem
import io.github.ctorres345.hemisphere.feature.browser.rename.limitsAt
import io.github.ctorres345.hemisphere.feature.browser.rename.nameKey
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.actionTarget

/** The end of a zip's name. */
private const val ZIP = ".zip"

/** The name of the zip of several items at the top of a volume, where no folder gives it one. */
private const val AT_THE_TOP = "Archive"

/** The dialog that names the zip [intent] asks for, which goes into the open folder; null when it asks for none. */
internal fun BrowserUiState.zipDialogFor(
    pane: PaneId,
    intent: PaneIntent,
): NameDialog? {
    if (intent !is PaneIntent.Act || intent.action != SelectionAction.Compress) return null
    val tab = panes[pane]?.tab
    val items = tab?.actionTarget(intent)?.items ?: return null
    return NameDialog(pane, tab.folder, entry = null, name = tab.zipNameFor(items, limitsAt(tab.folder)), creates = Entry.Kind.File, packs = items)
}

/**
 * A free name: that of the one item, or of the open folder for several. Without the dots in front that would hide it.
 */
private fun TabState.zipNameFor(
    items: List<LocatedEntry>,
    limits: VolumeLimits,
): String {
    val one = items.singleOrNull()?.entry
    val stem = one?.run { name.take(stemLength(name, kind)) } ?: folder.name.orEmpty()
    val name = KeepBothNames.shortened(stem.trimStart('.').ifBlank { AT_THE_TOP }, ZIP, limits) ?: (AT_THE_TOP + ZIP)
    val taken = listing.entries.mapTo(HashSet()) { folder.nameKey(it.name) }
    val isTaken = { wanted: String -> folder.nameKey(wanted) in taken }
    return if (isTaken(name)) KeepBothNames.next(name, Entry.Kind.File, limits, isTaken) ?: name else name
}

/** What the zip is called when the user types [typed]: the end is added when it is missing. Blank stays as it is. */
internal fun zipNameOf(typed: String): String {
    val hasEnd = typed.endsWith(ZIP, ignoreCase = true)
    val stem = if (hasEnd) typed.dropLast(ZIP.length) else typed
    return when {
        stem.isBlank() -> ""
        hasEnd -> typed
        else -> typed + ZIP
    }
}

internal fun CompressEntriesResult.toNameResult(name: String): NameResult =
    when (this) {
        is CompressEntriesResult.Queued -> NameResult.Queued(name)
        CompressEntriesResult.InUse -> NameResult.Refused(NameProblem.InUse)
        is CompressEntriesResult.Failed -> NameResult.Refused(error.asNameProblem())
    }
