package io.github.ctorres345.hemisphere.feature.browser.pane

import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.feature.browser.search.SearchState
import io.github.ctorres345.hemisphere.feature.browser.tabs.MAX_TABS

/** The two panes. Single shows [Left] only; Dual shows both. */
enum class PaneId { Left, Right }

/** One pane: its tabs, never none, and which one is shown (architecture §6.1). Changed in `tabs/TabReducer.kt`. */
data class PaneState(
    val tabs: List<TabState>,
    val activeTab: Int = 0,
) {
    val tab: TabState get() = tabs[activeTab]

    /** Whether the tabs are shown in a row: one alone is not, and stays open. */
    val hasTabRow: Boolean get() = tabs.size > 1

    /** Whether it can open no more tabs. */
    val isFull: Boolean get() = tabs.size >= MAX_TABS

    /** This pane with [tab] in place of the one shown. */
    fun withTab(tab: TabState): PaneState = copy(tabs = tabs.mapIndexed { i, old -> if (i == activeTab) tab else old })

    companion object {
        /** A pane with one tab on [folder]. */
        fun on(folder: FsPath): PaneState = PaneState(tabs = listOf(TabState(backStack = listOf(folder))))
    }
}

/**
 * One tab: its history, where the user was in each folder on it, the open folder's listing and the
 * selection. [backStack] is never empty; its last folder is the open one. [lock] says whether Android
 * keeps the open folder, or some of its children, private.
 *
 * [selection] holds keys of the open folder's rows; [selectionAnchor] is the row a long-press on a
 * second row selects the range from (`selection/SelectionReducer.kt`). Opening a folder starts with none.
 *
 * [counts] holds how many items the folders among the rows hold, for those counted so far.
 *
 * [reveal] is the name of a row the user just made or renamed, or asked to see in its folder: the list goes to it
 * once it is listed.
 *
 * [searches] holds the search the user made in a folder of [backStack], by its place there: one that opened a result
 * is still there when the user comes back. The open folder's own is [search], and [rows] are then its results.
 *
 * [id] tells the tab from the others of its pane for as long as it is open.
 */
data class TabState(
    val backStack: List<FsPath>,
    val anchors: Map<EntryKey, ScrollAnchor> = emptyMap(),
    val listing: Listing = LOADING,
    val selection: Set<EntryKey> = emptySet(),
    val selectionAnchor: EntryKey? = null,
    val lock: FolderLock = FolderLock.NONE,
    val reveal: String? = null,
    val counts: Map<EntryKey, Int> = emptyMap(),
    val searches: Map<Int, SearchState> = emptyMap(),
    val id: Int = 0,
) {
    init {
        require(backStack.isNotEmpty()) { "a tab always has a folder open" }
    }

    val folder: FsPath get() = backStack.last()

    /** The search in the open folder, whose results show in place of the folder's rows; null when there is none. */
    val search: SearchState? get() = searches[backStack.lastIndex]

    /** The rows shown: what the open folder holds, or what the search found. */
    val rows: List<LocatedEntry> get() = search?.results ?: FolderRows(folder, listing.entries)

    /** Whether no more rows come: the folder is read, or the search ended. */
    val isComplete: Boolean get() = search?.running?.not() ?: listing.complete

    /** Why the folder shown could not be read to its end. A search skips what it cannot read. */
    val error: FsError? get() = if (search == null) listing.error else null

    /** Where to put the list back when these rows show again, or null to start at the top. */
    val anchor: ScrollAnchor? get() = search.let { if (it == null) anchors[folder.key] else it.anchor }

    /** There is nothing to show: the folder is empty or private, or nothing was found or asked for. */
    val hasNoRows: Boolean get() = isDoneWithoutRows && error == null

    /** As [hasNoRows], or reading the folder failed before the first row. */
    val isDoneWithoutRows: Boolean get() = isComplete && rows.isEmpty()

    /** There is nothing to show yet. */
    val isLoading: Boolean get() = !isComplete && rows.isEmpty() && !lock.locked

    /** How many items the open folder holds; null while that is not known, as with a private or half-read one. */
    val itemCount: Int? get() =
        listing.entries.size.takeIf {
            listing.complete && listing.error == null && !lock.locked
        }

    /** Whether Back stays in this tab: it closes the search, else goes to the folder before. */
    val canGoBack: Boolean get() = search != null || backStack.size > 1

    /** This tab with [search] in its open folder, or without one. */
    fun withSearch(search: SearchState?): TabState =
        copy(
            searches =
                if (search == null) {
                    searches - backStack.lastIndex
                } else {
                    searches + (backStack.lastIndex to search)
                },
        )

    companion object {
        /** A folder being read for the first time: no rows yet. */
        val LOADING = Listing(entries = emptyList(), complete = false)
    }
}

/** The [entries] of [folder] as rows. Each is made when asked for: a folder can hold ten thousands of them. */
private class FolderRows(
    private val folder: FsPath,
    private val entries: List<Entry>,
) : AbstractList<LocatedEntry>() {
    override val size: Int get() = entries.size

    override fun get(index: Int) = LocatedEntry(folder, entries[index])

    override fun equals(other: Any?): Boolean =
        if (other is FolderRows) folder == other.folder && entries == other.entries else super.equals(other)

    override fun hashCode(): Int = super.hashCode()
}
