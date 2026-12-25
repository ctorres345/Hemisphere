package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Asks for the item counts of the folders on screen, once the list has stopped moving for a moment. */
@Composable
internal fun ReportFoldersShown(
    tab: TabState,
    listState: LazyListState,
    onIntent: (PaneIntent) -> Unit,
) {
    val currentOnIntent by rememberUpdatedState(onIntent)
    LaunchedEffect(tab.folder, tab.listing.entries, tab.listing.errorRowCount, listState) {
        val entries = tab.listing.entries
        val errorRows = tab.listing.errorRowCount
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.index - errorRows } }
            .distinctUntilChanged()
            .collectLatest { rows ->
                delay(SHOWN_SETTLES)
                val folders = rows.mapNotNull(entries::getOrNull).filter { it.kind == Entry.Kind.Folder }
                currentOnIntent(PaneIntent.FoldersShown(folders, from = tab.folder))
            }
    }
}

/** How long the rows on screen must stay the same before their folders are counted, so a fling counts none. */
private val SHOWN_SETTLES: Duration = 100.milliseconds
