package io.github.ctorres345.hemisphere.feature.browser.gamepad

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.feature.browser.anchor
import io.github.ctorres345.hemisphere.feature.browser.awaitRowsLaidOut
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.showRow
import io.github.ctorres345.hemisphere.feature.browser.showsWhole

/**
 * The rows a pane's list shows while [folder] is open, the results of a search there when they are [found], and the
 * list key of each, below [rowsAbove] other rows. More may come, anywhere among them, until they are [complete].
 */
internal class ShownRows(
    val folder: FsPath,
    val rows: List<LocatedEntry>,
    val keys: List<String>,
    val rowsAbove: Int,
    val complete: Boolean,
    val found: Boolean = false,
) {
    private val indexes by lazy { keys.withIndex().associate { (index, key) -> key to index } }

    /** Which of the [rows] has [key], or null when none has. */
    fun indexOf(key: String?): Int? = indexes[key]

    /** The row to start on: [key] if it is still here, else the first. */
    fun startingAt(key: String?): String? = key?.takeIf { it in indexes } ?: keys.firstOrNull()

    /** The row to go to from [gone], which was among [before]: the next one still here, else the one before it. */
    fun nextTo(
        gone: String,
        before: ShownRows,
    ): String? {
        val index = before.indexOf(gone) ?: 0
        val after = before.keys.drop(index).firstOrNull { it in indexes }
        return after ?: before.keys.take(index).lastOrNull { it in indexes } ?: keys.firstOrNull()
    }
}

/**
 * Which row of one pane's list has the focus, and the ways a gamepad moves it other than with the D-pad.
 * UI-only, so it is not in the state. The list reports to it; [target] is the row the list must focus next.
 */
internal class RowCursor {
    private class Target(
        val key: String,
        val unlessUserLeft: Boolean = false,
    )

    private class Focused(
        val key: String,
        val openMenu: () -> Unit,
    )

    var rows: ShownRows? = null
        private set

    /** The list on screen; null while none is (loading, empty, locked). */
    var list: LazyListState? = null
        private set
    private var focused: Focused? = null
    private var last: String? = null
    private val wholeRows: List<Int> get() = rows?.let { shown -> list?.layoutInfo?.wholeRows(shown) }.orEmpty()

    private var pending by mutableStateOf<Target?>(null)

    /** The key of the row the list must focus next. */
    val target: String? get() = pending?.key

    /** Whether the pane's content has the focus: a row, or the content itself while it has none. */
    var contentFocused = false

    /** False when [target] came too late: the user has gone to Places, the path or the other pane meanwhile. */
    val targetStillWanted: Boolean get() = pending?.unlessUserLeft != true || contentFocused

    /** Whether the held Ⓨ started its range in this list, so that a move of the focus extends it. */
    var ranging = false

    /**
     * The folder being opened from this list: the pane holds the focus until its first row can take it. Without
     * this a folder that is read at once loses the focus to Places, as Android looks for a new place for it before
     * the new rows are laid out.
     */
    var opening by mutableStateOf<FsPath?>(null)

    /** The first row of the folder just opened, while a row that is read later can still come above it. */
    private var firstSoFar: String? = null

    /** The focused row, or null when the focus is not on a row of this list. */
    val row: LocatedEntry?
        get() {
            val shown = rows ?: return null
            return shown.indexOf(focused?.key)?.let(shown.rows::get)
        }

    /** Opens the focused row's menu; null when the focus is not on a row. */
    val openMenu: (() -> Unit)? get() = focused?.openMenu

    /**
     * The list now shows [shown]. When the focused row is not among them any more (it was deleted or moved, say),
     * the row that took its place gets the focus, unless [focusGoesElsewhere]. In a folder just opened the focus
     * stays on the first row while the rest is read, until the user moves it. Where the user was there before, at the
     * row [start], the focus goes back to that.
     */
    fun show(
        shown: ShownRows,
        state: LazyListState,
        start: String? = null,
        focusGoesElsewhere: Boolean,
    ) {
        val before = rows
        list = state
        rows = shown
        val current = target ?: focused?.key
        val opened = before == null && shown.folder == opening
        val toFirst = opened || (current != null && current == firstSoFar)
        val first = if (toFirst) shown.startingAt(start) else null
        firstSoFar = first.takeUnless { shown.complete }
        when {
            toFirst -> if (first != null && first != current) returnTo(first)
            before == null -> opening = null
            current == null || focusGoesElsewhere || shown.indexOf(current) != null -> Unit
            else -> focusOn(shown.nextTo(current, before))
        }
    }

    private fun focusOn(key: String?) {
        pending = key?.let(::Target)
    }

    /**
     * Where the user was in a list that left the screen while its folder stayed open, as when its card is pulled.
     */
    var lostPlace: LostPlace? = null

    /** Whether the list has yet to go back to where the user was: it is not where they are until then. */
    var restoring = false

    /** The list of [state] left the screen: the rows of the tab with the id [tab], 0 for the first. */
    fun hide(
        state: LazyListState,
        tab: Int = 0,
    ) {
        if (list !== state) return
        lostPlace = rows?.takeUnless { it.found }?.let { LostPlace(tab, it.folder, state.anchor(focusedRow = last)) }
        list = null
        rows = null
        restoring = false
        forget()
    }

    fun onFocusChanged(
        key: String,
        hasFocus: Boolean,
        openMenu: () -> Unit,
    ) {
        if (hasFocus) {
            focused = Focused(key, openMenu)
            last = key
        } else if (focused?.key == key) {
            focused = null
        }
    }

    /** Moves the focus on to the row [key] from where it is in the pane's content, unless it leaves that first. */
    fun returnTo(key: String) {
        pending = Target(key, unlessUserLeft = true)
    }

    /**
     * Puts the focus back on the row that had it last, or on the first one in view. False when there are no rows.
     */
    fun focusRows(): Boolean {
        val shown = rows
        val inView = wholeRows
        if (shown == null || inView.isEmpty()) return false
        if (focused == null) focusOn(lastInView() ?: shown.keys[inView.first()])
        return true
    }

    /** The row that had the focus last, unless it has been scrolled away. */
    fun lastInView(): String? = last?.takeIf { key -> wholeRows.any { rows?.keys?.get(it) == key } }

    /** Scrolls by what is in view less one row, which stays for orientation, and moves the focus as far. */
    fun page(down: Boolean) {
        val shown = rows ?: return
        val inView = wholeRows
        if (inView.isEmpty()) return
        val step = maxOf(1, inView.size - 1) * if (down) 1 else -1
        val from = shown.indexOf(target ?: focused?.key) ?: inView.first()
        val lastItem = shown.keys.lastIndex + shown.rowsAbove
        list?.run { requestScrollToItem((firstVisibleItemIndex + step).coerceIn(0, lastItem)) }
        focusOn(shown.keys[(from + step).coerceIn(shown.keys.indices)])
    }

    fun onTargetFocused(key: String) {
        if (target == key) pending = null
        opening = null
    }

    private fun forget() {
        focused = null
        last = null
        pending = null
        firstSoFar = null
        ranging = false
    }
}

/** The indices of the rows that are in view from top to bottom; of those cut off too when none is. */
private fun LazyListLayoutInfo.wholeRows(shown: ShownRows): List<Int> {
    val visible = visibleItemsInfo.filter { it.index - shown.rowsAbove in shown.keys.indices }
    val whole = visible.filter(::showsWhole)
    return whole.ifEmpty { visible }.map { it.index - shown.rowsAbove }
}

/** Brings the row that [cursor] is to focus on screen and gives it the focus through [requester], which is on it. */
@Composable
internal fun FollowTarget(
    cursor: RowCursor,
    listState: LazyListState,
    requester: FocusRequester,
) {
    val target = cursor.target
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        awaitRowsLaidOut()
        if (cursor.target != target) return@LaunchedEffect
        if (cursor.targetStillWanted) {
            cursor.rows?.run { indexOf(target)?.plus(rowsAbove) }?.let { index ->
                listState.showRow(target, index)
                requester.requestFocus()
            }
        }
        cursor.onTargetFocused(target)
    }
}

/** Where the user was in the list of [folder] in the tab [tab]. */
internal class LostPlace(
    private val tab: Int,
    private val folder: FsPath,
    val anchor: ScrollAnchor,
) {
    /** Whether [shown] still shows that folder's own rows. */
    fun isIn(shown: TabState): Boolean = shown.id == tab && shown.folder == folder && shown.search == null
}
