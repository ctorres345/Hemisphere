package io.github.ctorres345.hemisphere.feature.browser.tabs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.archive
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.actionTarget

/** The most tabs a pane holds (design-system §9). */
const val MAX_TABS = 8

/** What the user can do with a pane's tabs. Wrapped in `PaneIntent.Tab`. */
sealed interface TabIntent {
    /** Open one more tab, at the root of the storage that is open. */
    data object New : TabIntent

    /** Show the tab [id]. */
    data class Show(
        val id: Int,
    ) : TabIntent

    /** Show the next tab, or with [forward] false the one before; after the last comes the first. */
    data class Step(
        val forward: Boolean,
    ) : TabIntent

    /** Close the tab [id]. The last one stays. */
    data class Close(
        val id: Int,
    ) : TabIntent
}

/** What can change a pane's tabs. Wrapped in `PaneResult.Tab`. */
sealed interface TabResult {
    /** One more tab opened on [folder] and shows. Dropped when the pane has [MAX_TABS]. */
    data class Opened(
        val folder: FsPath,
        val leaving: ScrollAnchor?,
    ) : TabResult

    /** The tab [id] shows. */
    data class Shown(
        val id: Int,
        val leaving: ScrollAnchor?,
    ) : TabResult

    /** The tab [id] closed. If it showed, the one after it shows, or the one before the last. */
    data class Closed(
        val id: Int,
    ) : TabResult
}

/** The change [intent] makes to this pane's tabs, or null when it makes none. */
internal fun PaneState.tabResultFor(intent: PaneIntent): TabResult? =
    when (intent) {
        is PaneIntent.Tab -> resultFor(intent.intent, intent.leaving)
        is PaneIntent.Act -> openedBy(intent)
        else -> null
    }

private fun PaneState.resultFor(
    intent: TabIntent,
    leaving: ScrollAnchor?,
): TabResult? =
    when (intent) {
        TabIntent.New -> {
            TabResult.Opened(
                (tab.folder.archive ?: tab.folder).run { FsPath.root(volume, caseInsensitive, idAddressed) },
                leaving,
            )
        }

        is TabIntent.Show -> {
            TabResult.Shown(intent.id, leaving).takeIf { intent.id != tab.id && holds(intent.id) }
        }

        is TabIntent.Step -> {
            val next = (activeTab + if (intent.forward) 1 else -1).mod(tabs.size)
            TabResult.Shown(tabs[next].id, leaving).takeIf { next != activeTab }
        }

        is TabIntent.Close -> {
            TabResult.Closed(intent.id).takeIf { hasTabRow && holds(intent.id) }
        }
    }

private fun PaneState.openedBy(intent: PaneIntent.Act): TabResult? {
    if (intent.action != SelectionAction.OpenInNewTab) return null
    val folder = tab.actionTarget(intent)?.items?.singleOrNull()
    return folder?.let { TabResult.Opened(it.path, intent.leaving) }
}

private fun PaneState.holds(id: Int): Boolean = tabs.any { it.id == id }
