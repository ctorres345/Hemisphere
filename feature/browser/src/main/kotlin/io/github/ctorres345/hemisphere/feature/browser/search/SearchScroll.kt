package io.github.ctorres345.hemisphere.feature.browser.search

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.ctorres345.hemisphere.feature.browser.gamepad.RowCursor

/**
 * Keeps the first results in view: at the top when the user asks for something else, and as results come in above
 * [firstRow]. Without this the list follows its first visible row, and better matches would be hidden above it. A user
 * who scrolled, or has the [cursor] on a result, stays there.
 */
@Composable
internal fun ShowFirstResults(
    search: SearchState?,
    firstRow: String?,
    cursor: RowCursor,
    listState: LazyGridState,
) {
    if (search == null) return
    var shown by remember { mutableStateOf(search) }
    var shownFirst by remember { mutableStateOf(firstRow) }
    SideEffect {
        val isAtTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        val hasNewFirst = firstRow != shownFirst && isAtTop && !cursor.contentFocused
        if (hasNewFirst || !search.asksAs(shown)) listState.requestScrollToItem(0)
        shown = search
        shownFirst = firstRow
    }
}
