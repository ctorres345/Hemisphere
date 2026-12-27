package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesUi
import io.github.ctorres345.hemisphere.feature.browser.rename.PaneMenuButton
import io.github.ctorres345.hemisphere.feature.browser.search.SearchButton
import io.github.ctorres345.hemisphere.feature.browser.search.SearchFieldState
import io.github.ctorres345.hemisphere.feature.browser.search.SearchTopBar
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionSummary
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionTopBar
import io.github.ctorres345.hemisphere.feature.browser.sort.SortButton

/**
 * The bar on top in Single: the selection, else the search, else the folder's name, with the button for the Places
 * drawer. Dual has none: there each pane's header names its folder, and the rail has the layout switch.
 */
@Composable
internal fun ScreenTopBar(
    state: BrowserUiState,
    placesUi: PlacesUi,
    singleSelection: SelectionSummary?,
    onPaneIntent: (PaneIntent) -> Unit,
    onIntent: (BrowserIntent) -> Unit,
) {
    if (state.shell.layout == PaneLayout.Dual) return
    val pane = state.panes[state.shell.activePane]
    val tab = pane?.tab
    val name = tab?.folder?.let(state::nameOf)
    if (singleSelection != null) {
        val everywhere = tab?.search?.everywhere == true
        SelectionTopBar(
            summary = singleSelection,
            folderName = if (everywhere) stringResource(R.string.search_all_storage) else name,
            onIntent = onPaneIntent,
        )
    } else if (tab?.search != null) {
        SearchTopBar(SearchFieldState(tab, name, placesUi.panes.getValue(state.shell.activePane)), onPaneIntent)
    } else {
        val onOpenPlaces = {
            placesUi.drawerOpen = true
            onIntent(BrowserIntent.PlacesShown)
        }
        SingleFolderTopBar(
            name = name,
            places = { OpenPlacesButton(onOpenPlaces, Modifier.focusRequester(placesUi.button)) },
            actions = {
                if (tab != null) {
                    SearchButton(tab, onPaneIntent)
                    SortButton(tab, onPaneIntent)
                }
                SwitchToDualButton(onClick = { onIntent(BrowserIntent.ToggleLayout) })
                if (tab != null) PaneMenuButton(tab, closable = pane.hasTabRow, onPaneIntent)
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SingleFolderTopBar(
    name: String?,
    places: @Composable () -> Unit,
    actions: @Composable () -> Unit,
) {
    TopAppBar(
        title = {
            Text(
                text = name ?: stringResource(R.string.browser_home),
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                modifier = Modifier.semantics { heading() },
            )
        },
        navigationIcon = places,
        actions = { actions() },
        expandedHeight = HemisphereSizes.appBar,
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
    )
}

@Composable
internal fun OpenPlacesButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(onClick = onClick, modifier = modifier.focusRing()) {
        Icon(
            painter = painterResource(R.drawable.ic_menu),
            contentDescription = stringResource(R.string.places_title),
            tint = HemisphereTheme.colors.textSecondary,
        )
    }
}

@Composable
private fun SwitchToDualButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.focusRing()) {
        Icon(
            painter = painterResource(R.drawable.ic_layout_dual),
            contentDescription = stringResource(R.string.browser_switch_to_dual),
            tint = HemisphereTheme.colors.textSecondary,
        )
    }
}
