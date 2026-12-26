package io.github.ctorres345.hemisphere.feature.browser

import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.FocusFillRipple
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalSteppedDown
import io.github.ctorres345.hemisphere.core.designsystem.SelectionCheck
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.input.LocalGamepadActions
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.fileType
import io.github.ctorres345.hemisphere.feature.browser.gamepad.FollowTarget
import io.github.ctorres345.hemisphere.feature.browser.gamepad.RowCursor
import io.github.ctorres345.hemisphere.feature.browser.gamepad.ShownRows
import io.github.ctorres345.hemisphere.feature.browser.open.OpenAsMenu
import io.github.ctorres345.hemisphere.feature.browser.open.OpenAsType
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionMenu
import io.github.ctorres345.hemisphere.feature.browser.selection.isLocked
import io.github.ctorres345.hemisphere.feature.browser.selection.keyOf
import io.github.ctorres345.hemisphere.feature.browser.selection.rowActions
import io.github.ctorres345.hemisphere.feature.browser.selection.secondaryClick
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting
import io.github.ctorres345.hemisphere.feature.browser.sort.ScrollToTopOnNewSort

/**
 * The open folder's rows. Opening a folder hands the pane the anchor of the folder being left; when the
 * user comes back, the list scrolls to that anchor once its row has loaded, and a gamepad or keyboard
 * user gets focus back on the row they opened (architecture §7).
 */
@Composable
internal fun EntryList(
    tab: TabState,
    onIntent: (PaneIntent) -> Unit,
    modifier: Modifier = Modifier,
    position: ListPosition = remember { ListPosition() },
) {
    val listState = rememberLazyListState()
    val cursor = position.cursor
    DisposableEffect(cursor, listState) {
        onDispose { cursor.hide(listState) }
    }
    val keys = remember(tab.listing.entries) { rowKeys(tab.listing.entries) }
    val focus = remember { FocusRequester() }
    // Read once: the place is where this list starts, and it moves on from there.
    val lostPlace = remember { cursor.lostPlace?.takeIf { it.folder == tab.folder }?.anchor }
    val start = lostPlace ?: tab.anchor
    RestoreAnchor(tab, start, keys, listState) {
        // The pane may not be the one in use when its card comes back.
        if (lostPlace == null || cursor.contentFocused) focus.requestFocus()
    }
    ScrollToTopOnNewSort(tab.listing.sort, listState)
    KeepPressedRowInView(tab, keys, listState)
    val revealedIndex =
        remember(tab.reveal, tab.listing.entries) {
            tab.reveal?.let { name -> tab.listing.entries.indexOfFirst { it.name == name } } ?: -1
        }
    val revealed = keys.getOrNull(revealedIndex)
    val shown =
        remember(tab.folder, tab.listing, keys) {
            ShownRows(tab.folder, tab.listing.entries, keys, tab.listing.errorRowCount, tab.listing.complete)
        }
    SideEffect { cursor.show(shown, listState, focusGoesElsewhere = revealed != null) }
    val target = remember { FocusRequester() }
    FollowTarget(cursor, listState, target)
    if (tab.reveal != null && revealed != null) {
        RevealRow(revealed, revealedIndex + tab.listing.errorRowCount, listState, focus) {
            onIntent(PaneIntent.Revealed(tab.reveal))
        }
    }
    ReportFoldersShown(tab, listState, onIntent)
    val callbacks = rememberRowCallbacks(tab, keys, listState, cursor, onIntent)
    val shownRow = revealed ?: start?.focusedRow
    val shownFocus = remember(shownRow, focus) { RowFocus(focus) { it == shownRow } }
    val targetFocus = remember(cursor, target) { RowFocus(target) { it == cursor.target } }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        // The prototype's .list ends with an s2 gap below the last row.
        contentPadding = PaddingValues(bottom = HemisphereSpacing.s),
    ) {
        entryRows(
            tab = tab,
            keys = keys,
            onRetry = { onIntent(PaneIntent.Retry) },
            callbacks = callbacks,
            focusOn = listOf(shownFocus, targetFocus),
        )
    }
}

@Composable
private fun rememberRowCallbacks(
    tab: TabState,
    keys: List<String>,
    listState: LazyListState,
    cursor: RowCursor,
    onIntent: (PaneIntent) -> Unit,
): RowCallbacks {
    val gamepad = LocalGamepadActions.current
    // TabContent already keys EntryList on the folder; tab.folder here keeps `from` right without that.
    return remember(tab.folder, tab.listing.entries, tab.selecting, keys, listState, cursor, onIntent, gamepad) {
        val folder = tab.folder
        val entries = tab.listing.entries
        val selecting = tab.selecting
        RowCallbacks(
            onOpen = { index ->
                val entry = entries[index]
                val opens = entry.kind == Entry.Kind.Folder && !selecting
                cursor.opening = if (opens) folder.child(entry.name, entry.ref) else null
                onIntent(PaneIntent.OpenEntry(entry, folder, leaving = listState.anchor(focusedRow = keys[index])))
            },
            onLongPress = { index -> onIntent(PaneIntent.LongPress(entries[index], from = folder)) },
            onAction = { index, action -> onIntent(PaneIntent.Act(action, from = folder, entry = entries[index])) },
            onOpenAs = { index, type -> onIntent(PaneIntent.OpenAs(entries[index], from = folder, type = type)) },
            onFocusChanged = { index, hasFocus, openMenu ->
                cursor.onFocusChanged(keys[index], hasFocus, openMenu)
                if (hasFocus && cursor.ranging && gamepad?.isRangeHeld == true) {
                    onIntent(PaneIntent.LongPress(entries[index], from = folder))
                }
            },
        )
    }
}

/**
 * Scrolls to [anchor] once its first visible row is listed; then, on a gamepad or a keyboard, focuses its row,
 * the one opened, through [focusRow].
 */
@Composable
private fun RestoreAnchor(
    tab: TabState,
    anchor: ScrollAnchor?,
    keys: List<String>,
    listState: LazyListState,
    focusRow: () -> Unit,
) {
    if (anchor == null) return
    val currentFocusRow by rememberUpdatedState(focusRow)
    val inputMode = LocalInputMode.current
    // Saveable, so a rotation or process death keeps where the user scrolled since, instead of jumping back.
    var restored by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(keys, tab.listing.complete) {
        if (restored) return@LaunchedEffect
        val offset = tab.listing.errorRowCount
        val first = keys.indexOf(anchor.firstVisibleRow)
        if (first < 0 && !tab.listing.complete) return@LaunchedEffect // not loaded yet
        restored = true
        if (first >= 0) listState.scrollToItem(first + offset, anchor.firstVisibleOffset)
        val focused = keys.indexOf(anchor.focusedRow) // -1 when the row left the listing: no row to focus
        val visible = listState.layoutInfo.visibleItemsInfo
        if (inputMode.showsFocus && focused >= 0 && visible.any { it.index == focused + offset }) {
            currentFocusRow()
        }
    }
}

internal val Listing.errorRowCount: Int get() = if (error != null) 1 else 0

/** Lets [requester] focus the row whose key [isOn]. A row reads that for itself, so a change redraws only it. */
internal class RowFocus(
    val requester: FocusRequester,
    val isOn: (key: String) -> Boolean,
)

/**
 * Where the user is in a pane's list, for the parts of the pane outside the list that open a folder: the
 * breadcrumbs. Null while no list shows (loading, empty, locked).
 */
internal class ListPosition {
    val cursor = RowCursor()

    fun read(): ScrollAnchor? = cursor.list?.anchor(focusedRow = null)
}

/** Where the list is now, with [focusedRow] as the row to focus on return, if any. */
internal fun LazyListState.anchor(focusedRow: String?): ScrollAnchor {
    // The first visible entry row; the error row above the entries is not one.
    val first = layoutInfo.visibleItemsInfo.firstOrNull { it.key != ERROR_ROW_KEY }
    return ScrollAnchor(
        focusedRow = focusedRow,
        firstVisibleRow = first?.key as? String,
        firstVisibleOffset = if (first?.index == firstVisibleItemIndex) firstVisibleItemScrollOffset else 0,
    )
}

/**
 * What a row does on a tap, a long-press and a choice in its menus, by its index in the listing. A row that gets
 * the focus also hands over how to open its menu.
 */
internal class RowCallbacks(
    val onOpen: (Int) -> Unit = {},
    val onLongPress: (Int) -> Unit = {},
    val onAction: (Int, SelectionAction) -> Unit = { _, _ -> },
    val onOpenAs: (Int, OpenAsType) -> Unit = { _, _ -> },
    val onFocusChanged: (index: Int, hasFocus: Boolean, openMenu: () -> Unit) -> Unit = { _, _, _ -> },
)

/** The list's rows: the error row when a listing failed part-way, then one row per entry. */
internal fun LazyListScope.entryRows(
    tab: TabState,
    keys: List<String> = rowKeys(tab.listing.entries),
    onRetry: () -> Unit = {},
    callbacks: RowCallbacks = RowCallbacks(),
    focusOn: List<RowFocus> = emptyList(),
) {
    val selecting = tab.selecting
    tab.listing.error?.let { error ->
        item(key = ERROR_ROW_KEY) {
            ErrorMessage(error, onRetry = onRetry, modifier = Modifier.fillMaxWidth())
        }
    }
    itemsIndexed(tab.listing.entries, key = { index, _ -> keys[index] }) { index, entry ->
        val focus =
            focusOn.fold<RowFocus, Modifier>(Modifier) { modifier, on ->
                val isOn by remember(on, keys[index]) { derivedStateOf { on.isOn(keys[index]) } }
                if (isOn) modifier.focusRequester(on.requester) else modifier
            }
        val look =
            RowLook(
                locked = tab.isLocked(entry),
                selecting = selecting,
                selected = selecting && tab.keyOf(entry) in tab.selection,
                items = if (entry.kind == Entry.Kind.Folder) tab.counts[tab.keyOf(entry)] else null,
            )
        EntryRow(entry, look, remember(callbacks, index) { callbacks.forRow(index) }, modifier = focus)
    }
}

/**
 * How one row is drawn. While [selecting], every row shows its check; a [selected] row is tinted. [items] is
 * how many a folder holds, null while that is not known.
 */
private data class RowLook(
    val locked: Boolean,
    val selecting: Boolean,
    val selected: Boolean,
    val items: Int?,
)

/** One row's callbacks, bound to its index. */
private class RowHandlers(
    val onClick: () -> Unit,
    val onLongClick: () -> Unit,
    val onAction: (SelectionAction) -> Unit,
    val onOpenAs: (OpenAsType) -> Unit,
    val onFocusChanged: (hasFocus: Boolean, openMenu: () -> Unit) -> Unit,
)

private fun RowCallbacks.forRow(index: Int) =
    RowHandlers(
        onClick = { onOpen(index) },
        onLongClick = { onLongPress(index) },
        onAction = { onAction(index, it) },
        onOpenAs = { onOpenAs(index, it) },
        onFocusChanged = { hasFocus, openMenu -> onFocusChanged(index, hasFocus, openMenu) },
    )

/**
 * One file or folder row: its type's icon, its name, then its size or how many items it holds. A
 * folder Android keeps private shows a lock. Rows take focus, with the shared ring, for D-pad users.
 * A long-press selects; a secondary click (mouse), the Menu key or a gamepad's Ⓧ opens the row's menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntryRow(
    entry: Entry,
    look: RowLook,
    handlers: RowHandlers,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    var openAsMenu by remember { mutableStateOf(false) }
    val onMenu = remember { { menu = true } }
    CompositionLocalProvider(LocalRippleConfiguration provides FocusFillRipple) {
        Box(
            modifier =
                modifier
                    .fillMaxWidth()
                    .onFocusChanged { handlers.onFocusChanged(it.hasFocus, onMenu) }
                    .padding(horizontal = HemisphereSpacing.xs),
        ) {
            EntryRowContent(entry, look, handlers, onMenu)
            SelectionMenu(
                expanded = menu,
                onDismiss = { menu = false },
                actions = remember(entry) { entry.rowActions },
                onAction = { if (it == SelectionAction.OpenAs) openAsMenu = true else handlers.onAction(it) },
            )
            OpenAsMenu(expanded = openAsMenu, onDismiss = { openAsMenu = false }, onChoice = handlers.onOpenAs)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRowContent(
    entry: Entry,
    look: RowLook,
    handlers: RowHandlers,
    onMenu: () -> Unit,
) {
    val colors = HemisphereTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .focusRing(fill = true)
                // After the ring, so the press highlight is rounded as the prototype's .row:active.
                .clip(HemisphereShapes.row)
                .then(if (look.selected) Modifier.background(colors.accent.tint) else Modifier)
                .secondaryClick(onMenu)
                .onPreviewKeyEvent { event ->
                    val menuKey = event.key == Key.Menu && event.type == KeyEventType.KeyUp
                    if (menuKey) onMenu()
                    menuKey
                }.combinedClickable(
                    onClick = handlers.onClick,
                    onLongClick = handlers.onLongClick,
                    // A locked folder is never selected; a long-press only says why.
                    onLongClickLabel = if (look.locked) null else stringResource(R.string.selection_select),
                )
                // One screen-reader stop per row (name, then size or item count), as the prototype's aria-label.
                .semantics(mergeDescendants = true) { if (look.selecting) selected = look.selected }
                .heightIn(min = LocalInputMode.current.rowHeight)
                .padding(horizontal = HemisphereSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        if (look.selecting) SelectionCheck(look.selected)
        EntryIcon(entry.fileType)
        Text(
            text = entry.name,
            style = HemisphereTheme.typography.body,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
            modifier = Modifier.weight(1f),
        )
        if (look.locked) {
            Icon(
                painter = painterResource(R.drawable.ic_lock_row),
                contentDescription = stringResource(R.string.browser_locked_row),
                tint = colors.textSecondary,
                modifier = Modifier.size(HemisphereSizes.lockIcon),
            )
        } else {
            RowMeta(entry, look)
        }
    }
}

/** A file's size, or how many items a folder holds: nothing until that is known. */
@Composable
private fun RowMeta(
    entry: Entry,
    look: RowLook,
) {
    val colors = HemisphereTheme.colors
    val isFolder = entry.kind == Entry.Kind.Folder
    val items = look.items?.let { pluralStringResource(R.plurals.browser_items, it, it) }
    val size = entry.size?.let { Formatter.formatShortFileSize(LocalContext.current, it) }
    val folderLabel =
        if (items == null) {
            stringResource(R.string.browser_folder_row_uncounted)
        } else {
            stringResource(R.string.browser_folder_row, items)
        }
    Text(
        text = (if (isFolder) items else size).orEmpty(),
        style = HemisphereTheme.typography.meta,
        // Stepped down, primary is the base secondary: a selected row keeps that on the tint.
        color = if (look.selected && LocalSteppedDown.current) colors.textPrimary else colors.textSecondary,
        maxLines = 1,
        modifier =
            if (isFolder) {
                // Compose leaves a node with no width, such as an empty text, out of what TalkBack reads.
                Modifier.widthIn(min = HemisphereSpacing.xs).semantics { contentDescription = folderLabel }
            } else {
                Modifier
            },
    )
}

/**
 * One lazy-list key per entry, unique within the listing, as a String so it can be saved.
 *
 * An entry with a provider ref (a SAF document id) is keyed by it, so it keeps its key when later
 * batches land. Otherwise the key is the kind and name; an equal one gets a `#n` suffix in listing
 * order, because some providers return two entries with the same name.
 */
internal fun rowKeys(entries: List<Entry>): List<String> {
    val used = HashSet<String>(entries.size * 2)
    return entries.map { entry ->
        val base = "entry:${entry.kind}:" + (entry.ref?.let { "ref:${it.value}" } ?: "name:${entry.name}")
        var key = base
        var n = 1
        while (!used.add(key)) key = "$base#${n++}"
        key
    }
}

/** Entry row keys start with `entry:`, so this key can never collide with one. */
private const val ERROR_ROW_KEY = "error-row"
