package io.github.ctorres345.hemisphere.feature.browser.selection

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/** What one [PaneIntent.Act] runs on: [action] on [items], in the order they are shown in [folder], the open one. */
data class ActionTarget(
    val action: SelectionAction,
    val folder: FsPath,
    val items: List<LocatedEntry>,
)

/**
 * The rows [intent] acts on, or null when it must be dropped: its action does not work inside an archive, it came
 * from a folder this tab has left (a tap queued before Back or a refresh), its row is no longer listed, or a selected
 * row is not listed yet. A row's menu acts on its [PaneIntent.Act.entry] alone; the action bar acts on the selection.
 *
 * A search can find a folder and something in it. With both selected only the folder is acted on, as what it holds
 * goes with it.
 */
fun TabState.actionTarget(intent: PaneIntent.Act): ActionTarget? {
    val wanted =
        when (val entry = intent.entry) {
            null -> selection.takeIf { intent.from == folder }.orEmpty()
            else -> setOfNotNull(rowOf(entry, intent.from)?.path?.key)
        }
    val items = rows.filter { it.path.key in wanted }
    val isListed = items.isNotEmpty() && items.size == wanted.size
    return if (isListed && items.all { intent.action.worksIn(it.isReadOnly) }) {
        ActionTarget(
            intent.action,
            folder,
            if (search ==
                null
            ) {
                items
            } else {
                items.withoutNested()
            },
        )
    } else {
        null
    }
}

private fun List<LocatedEntry>.withoutNested(): List<LocatedEntry> {
    val folders = FoldersAmong(this)
    return filterNot(folders::hold)
}

/** The folders among [items], ready to be asked what they [hold]: both can be a thousand results. */
internal class FoldersAmong(
    items: List<LocatedEntry>,
) {
    private val names =
        items.filter { it.entry.kind == Entry.Kind.Folder }.mapTo(HashSet()) { it.path.run { nameAt(segments.size) } }

    /** Whether [item] is in one of them, at any depth. */
    fun hold(item: LocatedEntry): Boolean =
        names.isNotEmpty() && item.folder.run { segments.size downTo 0 }.any { item.folder.nameAt(it) in names }

    // By name, as the path of a result does not know the provider ids of the folders above it.
    private fun FsPath.nameAt(depth: Int) = EntryKey.of(volume, segments.take(depth), caseInsensitive)
}
