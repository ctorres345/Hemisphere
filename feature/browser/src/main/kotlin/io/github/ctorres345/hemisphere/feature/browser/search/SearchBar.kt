package io.github.ctorres345.hemisphere.feature.browser.search

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.breadcrumbs.crumbBarHeight
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/**
 * The button that opens a search in [tab]'s folder: in the app bar in Single, in each pane's header in Dual. A folder
 * Android keeps private cannot be searched, so it has none. It steps down when its pane is not the [active] one.
 */
@Composable
internal fun SearchButton(
    tab: TabState,
    onIntent: (PaneIntent) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    if (tab.lock.locked) return
    val colors = HemisphereTheme.colors
    IconButton(
        onClick = { onIntent(PaneIntent.Search(SearchIntent.Open(from = tab.folder))) },
        modifier = modifier.focusRing(),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_search),
            contentDescription = stringResource(R.string.search_open),
            tint = if (active) colors.textSecondary else colors.textTertiary,
        )
    }
}

/** Single's app bar during a search: close it, and the search field. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchTopBar(
    field: SearchFieldState,
    onIntent: (PaneIntent) -> Unit,
) {
    TopAppBar(
        title = { SearchField(field, onIntent, Modifier.padding(end = HemisphereSpacing.s)) },
        navigationIcon = { CloseSearch(onIntent) },
        expandedHeight = HemisphereSizes.appBar,
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
    )
}

/** The same in a Dual pane, in place of its folder's name. */
@Composable
internal fun PaneSearchBar(
    field: SearchFieldState,
    onIntent: (PaneIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val height = LocalInputMode.current.crumbBarHeight
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = HemisphereSpacing.xs, end = HemisphereSpacing.s, top = HemisphereSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CloseSearch(onIntent, Modifier.size(height))
        SearchField(field, onIntent, Modifier.weight(1f).height(height))
    }
}

@Composable
private fun CloseSearch(
    onIntent: (PaneIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(onClick = { onIntent(PaneIntent.Back) }, modifier = modifier.focusRing()) {
        Icon(
            painter = painterResource(R.drawable.ic_back),
            contentDescription = stringResource(R.string.search_close),
            tint = HemisphereTheme.colors.textSecondary,
        )
    }
}
