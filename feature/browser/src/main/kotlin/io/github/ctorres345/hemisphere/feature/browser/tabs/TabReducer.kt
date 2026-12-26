package io.github.ctorres345.hemisphere.feature.browser.tabs

import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.pane.leftAt

/** The pane after [result]. A tab that is left keeps all it has, and its place, for when it shows again. */
internal fun reduceTabs(
    pane: PaneState,
    result: TabResult,
): PaneState =
    when (result) {
        is TabResult.Opened -> {
            if (pane.isFull) {
                pane
            } else {
                val opened = TabState(backStack = listOf(result.folder), id = pane.tabs.maxOf { it.id } + 1)
                PaneState(pane.leaving(result.leaving).tabs + opened, activeTab = pane.tabs.size)
            }
        }

        is TabResult.Shown -> {
            val index = pane.tabs.indexOfFirst { it.id == result.id }
            if (index < 0) pane else pane.leaving(result.leaving).copy(activeTab = index)
        }

        is TabResult.Closed -> {
            pane.without(result.id)
        }
    }

/**
 * This pane with [place] saved in the tab shown. Without one, as while its folder is read, the place it had stays. The
 * row it was to go to makes way for that.
 */
private fun PaneState.leaving(place: ScrollAnchor?): PaneState =
    withTab((if (place == null) tab else tab.leftAt(place)).copy(reveal = null))

/** This pane without its tab [id], unless that is the only one. */
internal fun PaneState.without(id: Int): PaneState {
    val index = tabs.indexOfFirst { it.id == id }
    if (index < 0 || !hasTabRow) return this
    val left = tabs.filterIndexed { i, _ -> i != index }
    val shows = if (index < activeTab) activeTab - 1 else activeTab
    return PaneState(left, shows.coerceAtMost(left.lastIndex))
}
