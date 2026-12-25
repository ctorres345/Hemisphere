package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesUi
import io.github.ctorres345.hemisphere.feature.browser.rename.PaneMenuButton
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionSummary
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionTopBar
import io.github.ctorres345.hemisphere.feature.browser.sort.SortButton

/** The selection in Single, else the folder's name, with the button for the Places drawer in Single. */
@Composable
internal fun ScreenTopBar(
    state: BrowserUiState,
    placesUi: PlacesUi,
    singleSelection: SelectionSummary?,
    onPaneIntent: (PaneIntent) -> Unit,
    onIntent: (BrowserIntent) -> Unit,
) {
    val tab = state.panes[state.shell.activePane]?.tab
    val dual = state.shell.layout == PaneLayout.Dual
    val name = tab?.folder?.let(state::nameOf)
    if (singleSelection != null) {
        SelectionTopBar(singleSelection, name, onPaneIntent)
    } else {
        val onOpenPlaces = {
            placesUi.drawerOpen = true
            onIntent(BrowserIntent.PlacesShown)
        }
        BrowserTopBar(
            name = name,
            dual = dual,
            places = { OpenPlacesButton(onOpenPlaces, Modifier.focusRequester(placesUi.button)) },
            actions = { TopBarActions(tab, dual, onPaneIntent) { onIntent(BrowserIntent.ToggleLayout) } },
        )
    }
}

/**
 * The top bar: in Single the [places] button and the open folder's [name]; in Dual the app's name over both
 * panes, as Places is the rail there. [actions] are the buttons at its end.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowserTopBar(
    name: String?,
    dual: Boolean,
    places: @Composable () -> Unit,
    actions: @Composable () -> Unit,
) {
    // Single: the folder's app bar (prototype `.appbar`). Dual: the lower top bar above both panes,
    // with a border under it (prototype `.topbar`).
    Column {
        TopAppBar(
            title = {
                Text(
                    text =
                        if (dual) {
                            stringResource(R.string.browser_title_dual)
                        } else {
                            name ?: stringResource(R.string.browser_home)
                        },
                    style = if (dual) HemisphereTheme.typography.heading else LocalTextStyle.current,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = { if (!dual) places() },
            actions = { actions() },
            expandedHeight = if (dual) HemisphereSizes.topBar else HemisphereSizes.appBar,
            windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        )
        if (dual) {
            HorizontalDivider(
                thickness = HemisphereSizes.border,
                color = HemisphereTheme.colors.borderDefault,
            )
        }
    }
}

/** The layout toggle; in Single between the sort and More buttons, which in Dual are in each pane's header. */
@Composable
internal fun TopBarActions(
    tab: TabState?,
    dual: Boolean,
    onIntent: (PaneIntent) -> Unit,
    onToggleLayout: () -> Unit,
) {
    if (!dual && tab != null) SortButton(tab, onIntent)
    LayoutToggle(dual, onClick = onToggleLayout)
    if (!dual && tab != null) PaneMenuButton(tab, onIntent)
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

/** The toolbar toggle: it names and shows the layout it switches to (prototype `.ib` with `data-act="layout"`). */
@Composable
private fun LayoutToggle(
    dual: Boolean,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.focusRing()) {
        Icon(
            painter = painterResource(if (dual) R.drawable.ic_layout_single else R.drawable.ic_layout_dual),
            contentDescription =
                stringResource(
                    if (dual) R.string.browser_switch_to_single else R.string.browser_switch_to_dual,
                ),
            tint = HemisphereTheme.colors.textSecondary,
        )
    }
}
