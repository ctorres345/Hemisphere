package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalSteppedDown
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting

/**
 * Brings the row [key], at [index] in the list, on screen, and on a gamepad or a keyboard focuses it. In a
 * pane the user has left, it gets no focus: that would make the pane active again. Then [onShown], so it
 * happens once.
 */
@Composable
internal fun RevealRow(
    key: String,
    index: Int,
    listState: LazyGridState,
    focus: FocusRequester,
    onShown: () -> Unit,
) {
    val takesFocus = LocalInputMode.current.showsFocus && !LocalSteppedDown.current
    val currentOnShown by rememberUpdatedState(onShown)
    LaunchedEffect(key, index) {
        awaitRowsLaidOut()
        listState.showRow(key, index)
        if (takesFocus) focus.requestFocus()
        currentOnShown()
    }
}

/** Scrolls to the row [key], at [index] in the list, unless all of it is in view. */
internal suspend fun LazyGridState.showRow(
    key: String,
    index: Int,
) {
    if (!showsWhole(key)) scrollToItem(index)
}

/**
 * When a selection starts, its bar takes room from the list. If that hides the row that was pressed, the list
 * scrolls just enough to show it again. Not for a selection that was there before the list, as after a rotation.
 */
@Composable
internal fun KeepPressedRowInView(
    tab: TabState,
    keys: List<String>,
    listState: LazyGridState,
) {
    val selecting = tab.selecting
    var wasSelecting by remember { mutableStateOf(selecting) }
    LaunchedEffect(selecting) {
        val started = selecting && !wasSelecting
        wasSelecting = selecting
        val index = if (started) tab.rows.indexOfFirst { it.path.key == tab.selectionAnchor } else -1
        if (index >= 0) {
            awaitRowsLaidOut()
            listState.scrollIntoView(keys[index], index + tab.errorRowCount)
        }
    }
}

/** Scrolls just enough to have all of the row [key], at [index] in the list, in view. */
internal suspend fun LazyGridState.scrollIntoView(
    key: String,
    index: Int,
) {
    val row = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
    if (row == null) {
        if (index < firstVisibleItemIndex) return scrollToItem(index)
        // Below the last row in view, which is as high.
        val rowHeight =
            layoutInfo.visibleItemsInfo
                .lastOrNull()
                ?.size
                ?.height ?: 0
        scrollToItem(index, scrollOffset = rowHeight - layoutInfo.viewportEndOffset)
        return
    }
    val above = layoutInfo.viewportStartOffset - row.offset.y
    val below = row.offset.y + row.size.height - layoutInfo.viewportEndOffset
    if (above > 0) {
        scrollBy(-above.toFloat())
    } else if (below > 0) {
        scrollBy(below.toFloat())
    }
}

internal suspend fun awaitRowsLaidOut() = withFrameNanos {}

private fun LazyGridState.showsWhole(key: String): Boolean =
    layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.let(layoutInfo::showsWhole) == true

/** Whether all of [item] is in view. */
internal fun LazyGridLayoutInfo.showsWhole(item: LazyGridItemInfo): Boolean =
    item.offset.y >= viewportStartOffset && item.offset.y + item.size.height <= viewportEndOffset
