package io.github.ctorres345.hemisphere.feature.browser.selection

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.feature.browser.BrowserMenu
import io.github.ctorres345.hemisphere.feature.browser.MenuItem
import io.github.ctorres345.hemisphere.feature.browser.R

@Suppress("CyclomaticComplexMethod") // One branch per action, each a single value.
@StringRes
internal fun SelectionAction.label(): Int =
    when (this) {
        SelectionAction.LookInside -> R.string.action_look_inside
        SelectionAction.OpenInNewTab -> R.string.action_open_new_tab
        SelectionAction.OpenWith -> R.string.action_open_with
        SelectionAction.OpenAs -> R.string.action_open_as
        SelectionAction.EditText -> R.string.action_edit_text
        SelectionAction.ShowInFolder -> R.string.action_show_in_folder
        SelectionAction.Copy -> R.string.action_copy
        SelectionAction.Move -> R.string.action_move
        SelectionAction.Delete -> R.string.action_delete
        SelectionAction.Rename -> R.string.action_rename
        SelectionAction.AddBookmark -> R.string.bookmark_add
        SelectionAction.Share -> R.string.action_share
        SelectionAction.Extract -> R.string.action_extract
        SelectionAction.Compress -> R.string.action_compress
        SelectionAction.Details -> R.string.action_details
        SelectionAction.DeleteForever -> R.string.action_delete_forever
    }

@Suppress("CyclomaticComplexMethod") // One branch per action, each a single value.
@DrawableRes
internal fun SelectionAction.icon(): Int =
    when (this) {
        SelectionAction.LookInside -> R.drawable.ic_type_archive
        SelectionAction.OpenInNewTab -> R.drawable.ic_new_tab
        SelectionAction.OpenWith -> R.drawable.ic_open_with
        SelectionAction.OpenAs -> R.drawable.ic_open_as
        SelectionAction.EditText -> R.drawable.ic_edit_text
        SelectionAction.ShowInFolder -> R.drawable.ic_show_in_folder
        SelectionAction.Copy -> R.drawable.ic_copy
        SelectionAction.Move -> R.drawable.ic_move
        SelectionAction.Delete, SelectionAction.DeleteForever -> R.drawable.ic_delete
        SelectionAction.Rename -> R.drawable.ic_rename
        SelectionAction.AddBookmark -> R.drawable.ic_bookmark
        SelectionAction.Share -> R.drawable.ic_share
        SelectionAction.Extract -> R.drawable.ic_extract
        SelectionAction.Compress -> R.drawable.ic_compress
        SelectionAction.Details -> R.drawable.ic_details
    }

/** A delete is drawn in `danger`, with its icon and label (design-system §10). A disabled action is tertiary. */
@Composable
internal fun SelectionAction.color(enabled: Boolean) =
    when {
        !enabled -> HemisphereTheme.colors.textTertiary
        deletes -> HemisphereTheme.colors.danger
        else -> HemisphereTheme.colors.textPrimary
    }

/**
 * A menu of selection actions: a row's context menu (its `rowActions`, for that row alone), or the Dual
 * header's overflow, which leads with Select all.
 */
@Composable
internal fun SelectionMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    actions: List<SelectionAction>,
    onAction: (SelectionAction) -> Unit,
    onSelectAll: (() -> Unit)? = null,
) {
    BrowserMenu(expanded = expanded, onDismiss = onDismiss) {
        onSelectAll?.let { selectAll ->
            MenuItem(R.string.selection_select_all, R.drawable.ic_select_all) {
                onDismiss()
                selectAll()
            }
        }
        actions.forEach { action ->
            val color = action.color(enabled = true)
            val colors = MenuDefaults.itemColors(textColor = color, leadingIconColor = action.menuIconColor())
            MenuItem(action.label(), action.icon(), colors) {
                onDismiss()
                onAction(action)
            }
        }
    }
}

@Composable
private fun SelectionAction.menuIconColor() =
    if (deletes) HemisphereTheme.colors.danger else HemisphereTheme.colors.textSecondary
