package io.github.ctorres345.hemisphere.feature.browser.pane

/** What saving takes, counted by [SizeCounter]. A tab that is still the same is not counted again. */
internal class PanesSize {
    private val counted = mutableMapOf<String, Pair<TabState, Int>>()

    fun of(panes: Map<PaneId, PaneState>): Int {
        var tabs = 0
        val rest = SizeCounter().apply { writePanes(panes) { prefix, tab -> tabs += of(prefix, tab) } }
        return rest.bytes + tabs
    }

    private fun of(
        prefix: String,
        tab: TabState,
    ): Int {
        counted[prefix]?.let { (before, size) -> if (before === tab) return size }
        return SizeCounter().apply { putTab(prefix, tab) }.bytes.also { counted[prefix] = tab to it }
    }
}
