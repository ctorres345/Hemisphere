package io.github.ctorres345.hemisphere.feature.browser

import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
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
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereRowHeight
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalSteppedDown
import io.github.ctorres345.hemisphere.core.designsystem.SelectionCheck
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.fileType
import io.github.ctorres345.hemisphere.feature.browser.breadcrumbs.crumbsOf
import io.github.ctorres345.hemisphere.feature.browser.grid.EntryTile
import io.github.ctorres345.hemisphere.feature.browser.of
import io.github.ctorres345.hemisphere.feature.browser.open.OpenAsMenu
import io.github.ctorres345.hemisphere.feature.browser.open.OpenAsType
import io.github.ctorres345.hemisphere.feature.browser.preview.rememberPreview
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionMenu
import io.github.ctorres345.hemisphere.feature.browser.selection.opensMenu
import io.github.ctorres345.hemisphere.feature.browser.selection.rowActions
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting

/**
 * How one row is drawn. While [selecting], every row shows its check; a [selected] row is tinted. [items] is how many a
 * folder holds, null while that is not known. [place] is where a search result is, null for a row of the open folder.
 * A row that is [readOnly] is in an archive.
 * [tileWidth] is how wide its tile is in a grid, in pixels, null for a row.
 */
internal data class RowLook(
    val locked: Boolean,
    val selecting: Boolean,
    val selected: Boolean,
    val items: Int?,
    val place: String?,
    val readOnly: Boolean = false,
    val tileWidth: Int? = null,
)

/** One row's callbacks, bound to its index. */
internal class RowHandlers(
    val onClick: () -> Unit,
    val onLongClick: () -> Unit,
    val onAction: (SelectionAction) -> Unit,
    val onOpenAs: (OpenAsType) -> Unit,
    val onFocusChanged: (hasFocus: Boolean, openMenu: () -> Unit) -> Unit,
)

/**
 * One file or folder row, or tile of a grid ([EntryTile]): its type's icon or its preview, its name, then its size or
 * how many items it holds. A search result has its folder below the name. A folder Android keeps private shows a lock.
 * Rows take focus, with the shared ring, for D-pad users.
 * A long-press selects; a secondary click (mouse), the Menu key or a gamepad's Ⓧ opens the row's menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntryRow(
    row: LocatedEntry,
    look: RowLook,
    handlers: RowHandlers,
    modifier: Modifier = Modifier,
) {
    val entry = row.entry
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
            val pressable = Modifier.pressable(look, handlers, onMenu)
            if (look.tileWidth == null) {
                EntryRowContent(row, look, pressable)
            } else {
                EntryTile(row, look, look.tileWidth, pressable)
            }
            SelectionMenu(
                expanded = menu,
                onDismiss = { menu = false },
                actions =
                    remember(entry, look.place, look.readOnly) {
                        entry.rowActions(found = look.place != null, look.readOnly)
                    },
                onAction = { if (it == SelectionAction.OpenAs) openAsMenu = true else handlers.onAction(it) },
            )
            OpenAsMenu(expanded = openAsMenu, onDismiss = { openAsMenu = false }, onChoice = handlers.onOpenAs)
        }
    }
}

/** What a row and a tile have in common: the focus ring, the selected tint, and what a press does. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.pressable(
    look: RowLook,
    handlers: RowHandlers,
    onMenu: () -> Unit,
): Modifier =
    fillMaxWidth()
        .focusRing(fill = true)
        // After the ring, so the press highlight is rounded as the prototype's .row:active.
        .clip(HemisphereShapes.row)
        .then(if (look.selected) Modifier.background(HemisphereTheme.colors.accent.tint) else Modifier)
        .opensMenu(onMenu)
        .combinedClickable(
            onClick = handlers.onClick,
            onLongClick = handlers.onLongClick,
            // A locked folder is never selected; a long-press only says why.
            onLongClickLabel = if (look.locked) null else stringResource(R.string.selection_select),
        )
        // One screen-reader stop per row (name, then size or item count), as the prototype's aria-label.
        .semantics(mergeDescendants = true) { if (look.selecting) selected = look.selected }

@Composable
private fun EntryRowContent(
    row: LocatedEntry,
    look: RowLook,
    modifier: Modifier = Modifier,
) {
    val entry = row.entry
    val minHeight = if (look.place == null) LocalInputMode.current.rowHeight else HemisphereRowHeight.comfortable
    Row(
        modifier =
            modifier
                .heightIn(min = minHeight)
                .padding(horizontal = HemisphereSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        if (look.selecting) SelectionCheck(look.selected)
        // The touch size for a gamepad too: a change of input keeps the pictures.
        EntryIcon(entry.fileType, preview = rememberPreview(row, HemisphereSizes.fileTile))
        RowName(entry.name, look, Modifier.weight(1f))
        RowMeta(entry, look)
    }
}

@Composable
private fun RowName(
    name: String,
    look: RowLook,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            text = name,
            style = HemisphereTheme.typography.body,
            color = HemisphereTheme.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
        )
        if (look.place != null) {
            Text(
                text = look.place,
                style = HemisphereTheme.typography.meta,
                color = look.metaColor(),
                maxLines = 1,
                // The folder itself says more than the storage it is on.
                overflow = TextOverflow.StartEllipsis,
            )
        }
    }
}

/** Stepped down, primary is the base secondary: a selected row keeps that on the tint. */
@Composable
private fun RowLook.metaColor() =
    HemisphereTheme.colors.run { if (selected && LocalSteppedDown.current) textPrimary else textSecondary }

/** "SD card › ROMs › GBA", as the breadcrumbs of this folder. */
@Composable
internal fun FsPath.placeText(volumes: List<Volume>): String {
    val unnamed = stringResource(R.string.breadcrumb_volume)
    val separator = stringResource(R.string.search_path_separator)
    return remember(this, volumes, unnamed, separator) {
        crumbsOf(this, volumes.of(this)).joinToString(separator) { it.label ?: unnamed }
    }
}

/** A file's size, or how many items a folder holds: nothing until that is known. A lock for a private folder. */
@Composable
internal fun RowMeta(
    entry: Entry,
    look: RowLook,
) {
    if (look.locked) {
        Icon(
            painter = painterResource(R.drawable.ic_lock_row),
            contentDescription = stringResource(R.string.browser_locked_row),
            tint = HemisphereTheme.colors.textSecondary,
            modifier = Modifier.size(HemisphereSizes.lockIcon),
        )
    } else {
        SizeOrCount(entry, look)
    }
}

@Composable
private fun SizeOrCount(
    entry: Entry,
    look: RowLook,
) {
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
        color = look.metaColor(),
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
