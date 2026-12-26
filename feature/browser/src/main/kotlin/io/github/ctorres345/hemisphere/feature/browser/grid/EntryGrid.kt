package io.github.ctorres345.hemisphere.feature.browser.grid

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.model.ViewMode
import io.github.ctorres345.hemisphere.feature.browser.awaitRowsLaidOut
import io.github.ctorres345.hemisphere.feature.browser.gamepad.RowCursor
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.scrollIntoView

/** How the rows of this tab show. What a search found is always a list, as each row says where it is. */
internal val TabState.shownAs: ViewMode
    get() = listing.view.takeIf { search == null } ?: ViewMode.List

/**
 * A pane's rows, as a [view]: a list is a grid of one column, so the place, the focus and the scrolling are the same
 * code for both. [content] gets the width of a tile in pixels, null for a list.
 */
@Composable
internal fun EntryGrid(
    view: ViewMode,
    state: LazyGridState,
    modifier: Modifier = Modifier,
    content: LazyGridScope.(tileWidth: Int?) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val isGrid = view == ViewMode.Grid
        val columns = if (isGrid) columnsFor(maxWidth) else 1
        val tileWidth = if (isGrid) constraints.maxWidth / columns else null
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = state,
            modifier = Modifier.fillMaxSize(),
            // The prototype's .list ends with an s2 gap below the last row.
            contentPadding = PaddingValues(bottom = HemisphereSpacing.s),
        ) { content(tileWidth) }
    }
}

/** How many tiles go side by side in [width]. */
internal fun columnsFor(width: Dp): Int = (width / HemisphereSizes.gridTile).toInt().coerceIn(MIN_COLUMNS, MAX_COLUMNS)

/**
 * Starts at the same entry when the [view] changes, and keeps the row that had the focus in view. The part of the first
 * entry that was scrolled away does not stay, as a tile is as high as several rows.
 */
@Composable
internal fun KeepPlaceInNewView(
    view: ViewMode,
    listState: LazyGridState,
    cursor: RowCursor,
) {
    var shown by remember { mutableStateOf(view) }
    var kept by remember { mutableStateOf<String?>(null) }
    SideEffect {
        if (view != shown) {
            kept = cursor.lastInView()
            listState.requestScrollToItem(listState.firstVisibleItemIndex)
        }
        shown = view
    }
    LaunchedEffect(kept) {
        val key = kept ?: return@LaunchedEffect
        awaitRowsLaidOut()
        cursor.rows?.run { indexOf(key)?.plus(rowsAbove) }?.let { listState.scrollIntoView(key, it) }
        kept = null
    }
}

private const val MIN_COLUMNS = 2
private const val MAX_COLUMNS = 6
