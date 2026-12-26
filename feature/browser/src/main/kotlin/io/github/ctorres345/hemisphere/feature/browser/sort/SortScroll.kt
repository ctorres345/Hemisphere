package io.github.ctorres345.hemisphere.feature.browser.sort

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.ctorres345.hemisphere.core.model.FolderSort

/**
 * Shows the top of the list when the user changes the [sort]. Without this the list follows its first
 * visible row to that row's new place, which can be anywhere.
 */
@Composable
internal fun ScrollToTopOnNewSort(
    sort: FolderSort?,
    listState: LazyGridState,
) {
    var shown by remember { mutableStateOf(sort) }
    LaunchedEffect(sort) {
        if (shown != null && sort != shown) listState.requestScrollToItem(0)
        shown = sort
    }
}
