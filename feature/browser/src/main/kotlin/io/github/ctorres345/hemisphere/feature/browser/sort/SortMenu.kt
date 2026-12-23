package io.github.ctorres345.hemisphere.feature.browser.sort

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.feature.browser.BrowserMenu
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/**
 * The button that opens [tab]'s sort menu: in the app bar in Single, in each pane's header in Dual. A
 * folder Android keeps private has no rows to sort, so it has no button. The button waits for the saved
 * sort: a choice keeps the other half of it, so it cannot be made without knowing it. It steps down when
 * its pane is not the [active] one.
 */
@Composable
internal fun SortButton(
    tab: TabState,
    onIntent: (PaneIntent) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    if (tab.lock.locked) return
    val colors = HemisphereTheme.colors
    val sort = tab.listing.sort
    // Keyed by folder: a pulled card moves the pane home, where its open menu must not come back.
    var open by remember(tab.folder) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = sort != null, modifier = modifier.focusRing()) {
            Icon(
                painter = painterResource(R.drawable.ic_sort),
                contentDescription = stringResource(R.string.sort_open),
                tint = if (active && sort != null) colors.textSecondary else colors.textTertiary,
            )
        }
        if (sort != null) {
            SortMenu(
                expanded = open,
                sort = sort,
                onDismiss = { open = false },
                onChoose = { onIntent(PaneIntent.Sort(it, from = tab.folder)) },
            )
        }
    }
}

@Composable
private fun SortMenu(
    expanded: Boolean,
    sort: FolderSort,
    onDismiss: () -> Unit,
    onChoose: (FolderSort) -> Unit,
) {
    val choose: (FolderSort) -> Unit = {
        onDismiss()
        onChoose(it)
    }
    BrowserMenu(expanded = expanded, onDismiss = onDismiss) {
        FolderSort.Field.entries.forEach { field ->
            SortChoice(field.label(), chosen = sort.field == field) { choose(sort.copy(field = field)) }
        }
        HorizontalDivider(thickness = HemisphereSizes.border, color = HemisphereTheme.colors.borderDefault)
        SortChoice(R.string.sort_ascending, chosen = !sort.descending) {
            choose(sort.copy(descending = false))
        }
        SortChoice(R.string.sort_descending, chosen = sort.descending) {
            choose(sort.copy(descending = true))
        }
    }
}

@Composable
private fun SortChoice(
    @StringRes label: Int,
    chosen: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(label), style = HemisphereTheme.typography.body) },
        trailingIcon = {
            if (chosen) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(HemisphereSizes.buttonIcon),
                )
            }
        },
        onClick = onClick,
        colors =
            MenuDefaults.itemColors(
                textColor = HemisphereTheme.colors.textPrimary,
                trailingIconColor = HemisphereTheme.colors.accent.text,
            ),
        modifier = Modifier.focusRing(fill = true).semantics { selected = chosen },
    )
}

@StringRes
private fun FolderSort.Field.label(): Int =
    when (this) {
        FolderSort.Field.Name -> R.string.sort_name
        FolderSort.Field.Size -> R.string.sort_size
        FolderSort.Field.Date -> R.string.sort_date
    }
