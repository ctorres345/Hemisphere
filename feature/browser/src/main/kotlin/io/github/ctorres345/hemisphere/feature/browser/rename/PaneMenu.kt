package io.github.ctorres345.hemisphere.feature.browser.rename

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.ViewMode
import io.github.ctorres345.hemisphere.feature.browser.BrowserMenu
import io.github.ctorres345.hemisphere.feature.browser.CheckMenuItem
import io.github.ctorres345.hemisphere.feature.browser.MenuItem
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.rememberMenuOpen
import io.github.ctorres345.hemisphere.feature.browser.selection.isReadOnly
import io.github.ctorres345.hemisphere.feature.browser.tabs.TabIntent

/**
 * The button that opens [tab]'s More menu: in the app bar in Single, in each pane's header in Dual. Nothing
 * can be put in a folder Android keeps private, so it has no button; inside an archive it has less. It
 * steps down when its pane is not the [active] one. A [closable] tab can be closed from here. "Grid view" and
 * "Show hidden files" wait for what is saved, as the sort button does for its sort.
 */
@Composable
internal fun PaneMenuButton(
    tab: TabState,
    closable: Boolean,
    onIntent: (PaneIntent) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    if (tab.lock.locked) return
    val colors = HemisphereTheme.colors
    var open by rememberMenuOpen(tab.folder)
    Box {
        IconButton(onClick = { open = true }, modifier = modifier.focusRing()) {
            Icon(
                painter = painterResource(R.drawable.ic_more),
                contentDescription = stringResource(R.string.pane_menu),
                tint = if (active) colors.textSecondary else colors.textTertiary,
            )
        }
        BrowserMenu(expanded = open, onDismiss = { open = false }) {
            val choose: (PaneIntent) -> Unit = {
                open = false
                onIntent(it)
            }
            if (!tab.isReadOnly) NewEntryItems(tab.folder, choose)
            MenuItem(R.string.tab_new, R.drawable.ic_new_tab) { choose(PaneIntent.Tab(TabIntent.New)) }
            if (closable) {
                MenuItem(R.string.tab_close, R.drawable.ic_close) { choose(PaneIntent.Tab(TabIntent.Close(tab.id))) }
            }
            // The root of a volume is in Places already.
            if (tab.folder.name != null && !tab.isReadOnly) {
                MenuItem(R.string.bookmark_add, R.drawable.ic_bookmark) { choose(PaneIntent.AddBookmark(tab.folder)) }
            }
            // What a search found has no other view.
            if (tab.search == null) {
                val isGrid = tab.listing.view?.let { it == ViewMode.Grid }
                CheckMenuItem(
                    label = R.string.pane_grid,
                    checked = isGrid,
                    icon = R.drawable.ic_grid,
                    modifier = Modifier.semantics { toggleableState = ToggleableState(isGrid == true) },
                ) {
                    choose(PaneIntent.View(if (isGrid == true) ViewMode.List else ViewMode.Grid, from = tab.folder))
                }
            }
            val showsHidden = tab.listing.showsHidden
            CheckMenuItem(
                label = R.string.pane_show_hidden,
                checked = showsHidden,
                icon = R.drawable.ic_hidden,
                modifier = Modifier.semantics { toggleableState = ToggleableState(showsHidden == true) },
            ) {
                choose(PaneIntent.ShowHidden(showsHidden != true))
            }
        }
    }
}

@Composable
private fun NewEntryItems(
    folder: FsPath,
    choose: (PaneIntent) -> Unit,
) {
    val newFolder = stringResource(R.string.new_folder)
    MenuItem(R.string.new_folder, R.drawable.ic_new_folder) {
        choose(PaneIntent.NewEntry(Entry.Kind.Folder, from = folder, suggestion = newFolder))
    }
    val newFile = stringResource(R.string.new_file_name)
    MenuItem(R.string.new_file, R.drawable.ic_new_file) {
        choose(PaneIntent.NewEntry(Entry.Kind.File, from = folder, suggestion = newFile))
    }
}
