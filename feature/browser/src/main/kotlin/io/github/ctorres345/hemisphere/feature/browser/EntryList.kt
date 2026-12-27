package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.input.LocalGamepadActions
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.feature.browser.archive.openedByTap
import io.github.ctorres345.hemisphere.feature.browser.archive.openedInside
import io.github.ctorres345.hemisphere.feature.browser.gamepad.FollowTarget
import io.github.ctorres345.hemisphere.feature.browser.gamepad.RowCursor
import io.github.ctorres345.hemisphere.feature.browser.gamepad.ShownRows
import io.github.ctorres345.hemisphere.feature.browser.grid.EntryGrid
import io.github.ctorres345.hemisphere.feature.browser.grid.KeepPlaceInNewView
import io.github.ctorres345.hemisphere.feature.browser.grid.shownAs
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.search.SearchIntent
import io.github.ctorres345.hemisphere.feature.browser.search.ShowFirstResults
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting
import io.github.ctorres345.hemisphere.feature.browser.sort.ScrollToTopOnNewSort
import io.github.ctorres345.hemisphere.feature.browser.tabs.TabFocus

/**
 * The open folder's rows or tiles, or what a search found, each then with where it is among [volumes]. Opening a
 * folder hands the pane the anchor of the folder being left; when the user comes back, the list scrolls to that anchor
 * once its row has loaded, and a gamepad or keyboard user gets focus back on the row they opened (architecture §7).
 */
@Composable
internal fun EntryList(
    tab: TabState,
    onIntent: (PaneIntent) -> Unit,
    modifier: Modifier = Modifier,
    position: ListPosition = remember { ListPosition() },
    volumes: List<Volume> = emptyList(),
) {
    val listState = rememberLazyGridState()
    val cursor = position.cursor
    DisposableEffect(cursor, listState, tab.id) {
        onDispose { cursor.hide(listState, tab.id) }
    }
    val rows = tab.rows
    val keys = remember(rows) { tab.rowKeys() }
    val focus = remember { FocusRequester() }
    // Read once: the place is where this list starts, and it moves on from there.
    val lostPlace = remember { cursor.lostPlace?.takeIf { it.isIn(tab) }?.anchor }
    val start = lostPlace ?: tab.anchor
    val restored =
        rememberRestored(tab, start, keys, listState) {
            // The pane may not be the one in use when its card comes back, and a tab chosen in their row keeps
            // the focus.
            val userIsElsewhere = lostPlace != null || position.tabs.isInRow
            if (cursor.contentFocused || !userIsElsewhere) focus.requestFocus()
        }
    KeepPlaceInNewView(tab.shownAs, listState, cursor)
    ScrollToTopOnNewSort(tab.listing.sort, listState)
    ShowFirstResults(tab.search, keys.firstOrNull(), cursor, listState)
    KeepPressedRowInView(tab, keys, listState)
    val revealedIndex =
        remember(tab.reveal, rows) {
            tab.reveal?.let { name -> rows.indexOfFirst { it.entry.name == name } } ?: -1
        }
    val revealed = keys.getOrNull(revealedIndex)
    val shown =
        remember(rows, keys, tab.errorRowCount, tab.isComplete) {
            ShownRows(tab.folder, rows, keys, tab.errorRowCount, tab.isComplete, found = tab.search != null)
        }
    val startRow = start?.run { focusedRow ?: firstVisibleRow }
    SideEffect {
        cursor.show(shown, listState, startRow, focusGoesElsewhere = revealed != null)
        cursor.restoring = !restored
    }
    val target = remember { FocusRequester() }
    FollowTarget(cursor, listState, target)
    if (tab.reveal != null && revealed != null) {
        RevealRow(revealed, revealedIndex + tab.errorRowCount, listState, focus) {
            onIntent(PaneIntent.Revealed(tab.reveal))
        }
    }
    if (tab.search == null) ReportFoldersShown(tab, listState, onIntent)
    val callbacks = rememberRowCallbacks(tab, keys, listState, cursor, onIntent)
    val shownRow = revealed ?: start?.focusedRow
    val shownFocus = remember(shownRow, focus) { RowFocus(focus) { it == shownRow } }
    val targetFocus = remember(cursor, target) { RowFocus(target) { it == cursor.target } }
    EntryGrid(tab.shownAs, listState, modifier.movesByLine(cursor)) { tileWidth ->
        entryRows(
            tab = tab,
            keys = keys,
            callbacks = callbacks,
            focusOn = listOf(shownFocus, targetFocus),
            shape = RowShape(volumes, tileWidth),
        )
    }
}

/** Up and Down keep the column in a grid, also past the lines on screen. */
private fun Modifier.movesByLine(cursor: RowCursor): Modifier =
    onKeyEvent { event ->
        val isPress = event.type == KeyEventType.KeyDown
        when (event.key) {
            Key.DirectionDown -> isPress && cursor.toHiddenLine(down = true)
            Key.DirectionUp -> isPress && cursor.toHiddenLine(down = false)
            else -> false
        }
    }

@Composable
private fun rememberRowCallbacks(
    tab: TabState,
    keys: List<String>,
    listState: LazyGridState,
    cursor: RowCursor,
    onIntent: (PaneIntent) -> Unit,
): RowCallbacks {
    val gamepad = LocalGamepadActions.current
    val rows = tab.rows
    return remember(rows, tab.selecting, keys, listState, cursor, onIntent, gamepad) {
        val selecting = tab.selecting
        RowCallbacks(
            onOpen = { index ->
                val row = rows[index]
                cursor.opening = if (selecting) null else row.openedByTap(leaving = null)?.folder
                onIntent(PaneIntent.OpenEntry(row.entry, row.folder, listState.anchor(focusedRow = keys[index])))
            },
            onLongPress = { index -> onIntent(rows[index].run { PaneIntent.LongPress(entry, from = folder) }) },
            onAction = { index, action ->
                val row = rows[index]
                if (action == SelectionAction.LookInside) cursor.opening = row.openedInside(leaving = null).folder
                onIntent(PaneIntent.Act(action, from = row.folder, row.entry))
            },
            onOpenAs = { index, type -> onIntent(rows[index].run { PaneIntent.OpenAs(entry, from = folder, type) }) },
            onRetry = { onIntent(PaneIntent.Retry) },
            onFocusChanged = { index, hasFocus, openMenu ->
                cursor.onFocusChanged(keys[index], hasFocus, openMenu)
                if (hasFocus && cursor.ranging && gamepad?.isRangeHeld == true) {
                    onIntent(rows[index].run { PaneIntent.LongPress(entry, from = folder) })
                }
            },
        )
    }
}

/**
 * Scrolls to [anchor] once its first visible row is listed; then, on a gamepad or a keyboard, focuses its row,
 * the one opened, through [focusRow]. Returns whether that is done.
 */
@Composable
private fun rememberRestored(
    tab: TabState,
    anchor: ScrollAnchor?,
    keys: List<String>,
    listState: LazyGridState,
    focusRow: () -> Unit,
): Boolean {
    if (anchor == null) return true
    val currentFocusRow by rememberUpdatedState(focusRow)
    val inputMode = LocalInputMode.current
    // Saveable, so a rotation or process death keeps where the user scrolled since, instead of jumping back.
    var restored by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(keys, tab.isComplete) {
        if (restored) return@LaunchedEffect
        val offset = tab.errorRowCount
        val first = keys.indexOf(anchor.firstVisibleRow)
        if (first < 0 && !tab.isComplete) return@LaunchedEffect // not loaded yet
        restored = true
        if (first >= 0) listState.scrollToItem(first + offset, anchor.firstVisibleOffset)
        val focused = keys.indexOf(anchor.focusedRow) // -1 when the row left the listing: no row to focus
        val visible = listState.layoutInfo.visibleItemsInfo
        if (inputMode.showsFocus && focused >= 0 && visible.any { it.index == focused + offset }) {
            currentFocusRow()
        }
    }
    return restored
}

internal val TabState.errorRowCount: Int get() = if (error != null) 1 else 0

/**
 * Where the user is in a pane's list, for the parts of the pane outside the list that open a folder: the
 * breadcrumbs. Null while no list shows (loading, empty, locked).
 */
internal class ListPosition {
    val cursor = RowCursor()

    /** The focus in the row of tabs above the list. */
    val tabs = TabFocus()

    /** The button of an empty folder, which shows in place of the list. */
    val newFolder = FocusRequester()

    fun read(): ScrollAnchor? = cursor.list?.anchor(focusedRow = null)

    /**
     * [intent] with where the user is, when it is one from a menu or a button that leaves these rows for others.
     */
    fun saveIn(intent: PaneIntent): PaneIntent {
        val place = cursor.list?.takeUnless { cursor.restoring }?.anchor(focusedRow = cursor.lastInView())
        val inner = (intent as? PaneIntent.Search)?.intent
        return when {
            inner is SearchIntent.Open -> PaneIntent.Search(inner.copy(leaving = place))
            intent is PaneIntent.Tab -> intent.copy(leaving = place)
            intent is PaneIntent.Act && intent.action in LEAVING_ACTIONS -> intent.copy(leaving = place)
            else -> intent
        }
    }
}

/** What a row's menu has that shows other rows. */
private val LEAVING_ACTIONS =
    setOf(SelectionAction.ShowInFolder, SelectionAction.OpenInNewTab, SelectionAction.LookInside)

/** Where the list is now, with [focusedRow] as the row to focus on return, if any. */
internal fun LazyGridState.anchor(focusedRow: String?): ScrollAnchor {
    // The first visible entry row; the error row above the entries is not one.
    val first = layoutInfo.visibleItemsInfo.firstOrNull { it.key != ERROR_ROW_KEY }
    return ScrollAnchor(
        focusedRow = focusedRow,
        firstVisibleRow = first?.key as? String,
        firstVisibleOffset = if (first?.index == firstVisibleItemIndex) firstVisibleItemScrollOffset else 0,
    )
}
