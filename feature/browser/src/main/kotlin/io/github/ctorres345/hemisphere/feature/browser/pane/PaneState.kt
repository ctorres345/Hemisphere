package io.github.ctorres345.hemisphere.feature.browser.pane

import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing

/** The two panes. Single shows [Left] only; Dual (HEM-54) shows both. */
enum class PaneId { Left, Right }

/** One pane: its tabs and which one is shown. The MVP has one tab per pane (architecture §6.1). */
data class PaneState(
    val tabs: List<TabState>,
    val activeTab: Int = 0,
) {
    val tab: TabState get() = tabs[activeTab]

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
 * [reveal] is the name of a row the user just made or renamed: the list goes to it once it is listed.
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
) {
    init {
        require(backStack.isNotEmpty()) { "a tab always has a folder open" }
    }

    /** The open folder. */
    val folder: FsPath get() = backStack.last()

    /** Where to put the list back when the open folder shows again, or null to start at the top. */
    val anchor: ScrollAnchor? get() = anchors[folder.key]

    /** The open folder is read and lists nothing: it is empty, or Android keeps it private. */
    val hasNoRows: Boolean get() = isDoneWithoutRows && listing.error == null

    /** As [hasNoRows], or reading it failed before the first row. */
    val isDoneWithoutRows: Boolean get() = listing.complete && listing.entries.isEmpty()

    /** The open folder has nothing to show yet. */
    val isLoading: Boolean get() = !listing.complete && listing.entries.isEmpty() && !lock.locked

    /** How many items the open folder holds; null while that is not known, as with a private or half-read one. */
    val itemCount: Int? get() =
        listing.entries.size.takeIf {
            listing.complete && listing.error == null && !lock.locked
        }

    val canGoBack: Boolean get() = backStack.size > 1

    companion object {
        /** A folder being read for the first time: no rows yet. */
        val LOADING = Listing(entries = emptyList(), complete = false)
    }
}
