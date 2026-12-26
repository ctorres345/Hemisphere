package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.selected
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.feature.browser.open.OpenAsType
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.isLocked
import io.github.ctorres345.hemisphere.feature.browser.selection.isReadOnly
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting

/** Lets [requester] focus the row whose key [isOn]. A row reads that for itself, so a change redraws only it. */
internal class RowFocus(
    val requester: FocusRequester,
    val isOn: (key: String) -> Boolean,
)

/**
 * What a row does on a tap, a long-press and a choice in its menu, by its index in the listing. A row that gets
 * the focus also hands over how to open its menu.
 */
internal class RowCallbacks(
    val onOpen: (Int) -> Unit = {},
    val onLongPress: (Int) -> Unit = {},
    val onAction: (Int, SelectionAction) -> Unit = { _, _ -> },
    val onOpenAs: (Int, OpenAsType) -> Unit = { _, _ -> },
    val onRetry: () -> Unit = {},
    val onFocusChanged: (index: Int, hasFocus: Boolean, openMenu: () -> Unit) -> Unit = { _, _, _ -> },
)

/** How the rows are drawn: in a grid as tiles of [tileWidth] pixels. A search result says where in [volumes] it is. */
internal class RowShape(
    val volumes: List<Volume> = emptyList(),
    val tileWidth: Int? = null,
)

/** The list's rows: the error row when a listing failed part-way, then one row or tile per entry. */
internal fun LazyGridScope.entryRows(
    tab: TabState,
    keys: List<String> = tab.rowKeys(),
    callbacks: RowCallbacks = RowCallbacks(),
    focusOn: List<RowFocus> = emptyList(),
    shape: RowShape = RowShape(),
) {
    val selecting = tab.selecting
    tab.error?.let { error ->
        item(key = ERROR_ROW_KEY, span = { GridItemSpan(maxLineSpan) }) {
            ErrorMessage(error, onRetry = callbacks.onRetry, modifier = Modifier.fillMaxWidth())
        }
    }
    itemsIndexed(tab.rows, key = { index, _ -> keys[index] }) { index, row ->
        val entry = row.entry
        val focus =
            focusOn.fold<RowFocus, Modifier>(Modifier) { modifier, on ->
                val isOn by remember(on, keys[index]) { derivedStateOf { on.isOn(keys[index]) } }
                if (isOn) modifier.focusRequester(on.requester) else modifier
            }
        val look =
            RowLook(
                locked = tab.isLocked(entry),
                selecting = selecting,
                selected = selecting && row.path.key in tab.selection,
                items = if (entry.kind == Entry.Kind.Folder) tab.counts[row.path.key] else null,
                place = if (tab.search == null) null else row.folder.placeText(shape.volumes),
                readOnly = row.isReadOnly,
                tileWidth = shape.tileWidth,
            )
        EntryRow(row, look, remember(callbacks, index) { callbacks.forRow(index) }, modifier = focus)
    }
}

private fun RowCallbacks.forRow(index: Int) =
    RowHandlers(
        onClick = { onOpen(index) },
        onLongClick = { onLongPress(index) },
        onAction = { onAction(index, it) },
        onOpenAs = { onOpenAs(index, it) },
        onFocusChanged = { hasFocus, openMenu -> onFocusChanged(index, hasFocus, openMenu) },
    )
