package io.github.ctorres345.hemisphere.feature.browser.layout

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.SteppedDownText
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.TabContent
import io.github.ctorres345.hemisphere.feature.browser.TabLook
import io.github.ctorres345.hemisphere.feature.browser.breadcrumbs.Breadcrumbs
import io.github.ctorres345.hemisphere.feature.browser.breadcrumbs.FolderHeader
import io.github.ctorres345.hemisphere.feature.browser.breadcrumbs.HeaderFocus
import io.github.ctorres345.hemisphere.feature.browser.breadcrumbs.HeaderInfo
import io.github.ctorres345.hemisphere.feature.browser.breadcrumbs.crumbBarHeight
import io.github.ctorres345.hemisphere.feature.browser.breadcrumbs.crumbsOf
import io.github.ctorres345.hemisphere.feature.browser.nameOf
import io.github.ctorres345.hemisphere.feature.browser.of
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneHandle
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.pane.holdFocusWithoutRows
import io.github.ctorres345.hemisphere.feature.browser.rename.PaneMenuButton
import io.github.ctorres345.hemisphere.feature.browser.search.PaneSearchBar
import io.github.ctorres345.hemisphere.feature.browser.search.SearchButton
import io.github.ctorres345.hemisphere.feature.browser.search.SearchFieldState
import io.github.ctorres345.hemisphere.feature.browser.search.SearchState
import io.github.ctorres345.hemisphere.feature.browser.search.SearchStatus
import io.github.ctorres345.hemisphere.feature.browser.selection.PaneSelectionHeader
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting
import io.github.ctorres345.hemisphere.feature.browser.selection.selectionSummary
import io.github.ctorres345.hemisphere.feature.browser.sort.SortButton
import io.github.ctorres345.hemisphere.feature.browser.tabs.TabRow
import io.github.ctorres345.hemisphere.feature.browser.tabs.rememberOnPaneIntent

/**
 * The panes on screen: in Single the active pane alone, in Dual both side by side, the left one first
 * (mirrored in RTL), with a border between them. Both layouts go through this one keyed loop, so a pane
 * keeps its list state, scroll position included, when the layout switches.
 */
@Composable
internal fun Panes(
    state: BrowserUiState,
    onIntent: (BrowserIntent) -> Unit,
    handles: Map<PaneId, PaneHandle>,
    modifier: Modifier = Modifier,
) {
    val dual = state.shell.layout == PaneLayout.Dual
    // The active pane's selection row; the other pane keeps the row's height, so the lists line up.
    val selectionRow = dual && state.panes[state.shell.activePane]?.tab?.selecting == true
    Row(modifier.fillMaxSize()) {
        state.shownPanes.forEachIndexed { index, id ->
            if (index >
                0
            ) {
                VerticalDivider(thickness = HemisphereSizes.border, color = HemisphereTheme.colors.borderDefault)
            }
            key(id) {
                val active = id == state.shell.activePane
                val pane = state.panes.getValue(id)
                val tab = pane.tab
                val saved = state.bookmarks.saved
                val bookmarked = remember(saved, tab.folder) { state.bookmarks.of(tab.folder) != null }
                Pane(
                    id,
                    pane,
                    PaneLook(
                        dual,
                        active,
                        selectionRow,
                        TabLook(
                            state.volumes,
                            bookmarked,
                            closable = pane.hasTabRow,
                        ),
                    ),
                    onIntent,
                    handles.getValue(id),
                )
            }
        }
    }
}

/**
 * How a pane is drawn: with a header in Dual, and stepped down when it is not the active one. While the
 * active pane is selecting, its header holds a [selectionRow] (prototype `.psel`). The volumes of [tab]
 * name the first breadcrumb, which has no name when its volume is not mounted, or not known yet.
 */
private data class PaneLook(
    val dual: Boolean,
    val active: Boolean,
    val selectionRow: Boolean,
    val tab: TabLook,
)

/** One pane: in Dual its header, then its folder. In Dual a touch or focus in it makes it active. */
@Composable
private fun RowScope.Pane(
    id: PaneId,
    pane: PaneState,
    look: PaneLook,
    onIntent: (BrowserIntent) -> Unit,
    handle: PaneHandle,
) {
    val tab = pane.tab
    val onPaneIntent = rememberOnPaneIntent(id, pane, handle, onIntent)
    val activate by rememberUpdatedState { if (!look.active) onIntent(BrowserIntent.Activate(id)) }
    SideEffect {
        val cursor = handle.position.cursor
        if (!look.active || tab.isDoneWithoutRows) cursor.opening = null
        // Opening that folder again starts anew, and closing a search goes by the place saved as it opened.
        if (cursor.lostPlace?.isIn(tab) != true) cursor.lostPlace = null
    }
    // Named by the side it is drawn on: RTL mirrors the row, so the left pane shows on the right.
    val onLeft = (id == PaneId.Left) == (LocalLayoutDirection.current == LayoutDirection.Ltr)
    val name = stringResource(if (onLeft) R.string.browser_pane_left else R.string.browser_pane_right)
    val label = if (look.active) stringResource(R.string.browser_pane_active, name) else name
    Column(
        modifier =
            Modifier
                .weight(1f)
                .fillMaxHeight()
                // The Initial pass sees the touch before the row does, and leaves it to the row: a tap on a
                // row of the inactive pane makes the pane active and opens the row.
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        activate()
                    }
                }.onFocusChanged { if (it.hasFocus) activate() }
                .focusGroup()
                .semantics {
                    if (look.dual) {
                        isTraversalGroup = true
                        paneTitle = label
                    }
                },
    ) {
        PaneTop(pane, look, handle, onPathCopied = { onIntent(BrowserIntent.PathCopied) }, onIntent = onPaneIntent)
        SteppedDownText(enabled = !look.active) {
            Box(Modifier.weight(1f).holdsFocus(handle, tab, look)) {
                TabContent(tab, onPaneIntent, Modifier.fillMaxSize(), handle.position, look.tab)
            }
        }
    }
}

/**
 * What is above a pane's rows: in Dual its bar, then its tabs when it has more than one, and where it is or what it
 * searches. In Dual the selection takes the place of the tabs (prototype `.psel`).
 */
@Composable
private fun PaneTop(
    pane: PaneState,
    look: PaneLook,
    handle: PaneHandle,
    onPathCopied: () -> Unit,
    onIntent: (PaneIntent) -> Unit,
) {
    val tab = pane.tab
    // Composed in both layouts (empty in Single), so the content below keeps its place on a switch.
    if (look.dual) PaneAccentBar(look.active)
    when {
        look.selectionRow && look.active -> {
            val summary = remember(tab.listing, tab.search?.results, tab.selection) { tab.selectionSummary() }
            PaneSelectionHeader(summary, tab.folder, onIntent)
        }

        pane.hasTabRow -> {
            SteppedDownText(enabled = !look.active) {
                TabRow(pane, look.tab.volumes, look.active, handle, onIntent)
            }
        }

        look.selectionRow -> {
            Spacer(Modifier.height(HemisphereSizes.selectionBar))
        }
    }
    val search = tab.search
    if (search == null) {
        PathRow(
            tab = tab,
            look = look,
            handle = handle,
            onPathCopied = onPathCopied,
            onIntent = onIntent,
        )
    } else {
        SteppedDownText(enabled = !look.active) { SearchRows(tab, search, look, handle, onIntent) }
    }
}

@Composable
private fun Modifier.holdsFocus(
    handle: PaneHandle,
    tab: TabState,
    look: PaneLook,
): Modifier {
    val cursor = handle.position.cursor
    return onFocusChanged { cursor.contentFocused = it.hasFocus }
        .focusRequester(handle.focus)
        .holdFocusWithoutRows(tab, look.dual, handle.position.newFolder, opening = { cursor.opening != null })
}

/** In place of [PathRow] during a search. In Single the search field is in the app bar. */
@Composable
private fun SearchRows(
    tab: TabState,
    search: SearchState,
    look: PaneLook,
    handle: PaneHandle,
    onIntent: (PaneIntent) -> Unit,
) {
    if (look.dual) {
        val name = look.tab.volumes.nameOf(tab.folder)
        PaneSearchBar(SearchFieldState(tab, name, handle, look.active), onIntent)
    }
    // Single's app bar shows the selection in place of the field.
    val fieldShows = look.dual || !tab.selecting
    SearchStatus(search, handle.searchField.takeIf { fieldShows }, onIntent)
}

/**
 * Where the pane is: the folders above in Single, whose app bar has the name; in Dual the folder's header, with the
 * pane's buttons at its end.
 */
@Composable
private fun PathRow(
    tab: TabState,
    look: PaneLook,
    handle: PaneHandle,
    onPathCopied: () -> Unit,
    onIntent: (PaneIntent) -> Unit,
) {
    val folder = tab.folder
    val position = handle.position
    val accessDenied = tab.listing.error == FsError.AccessDenied
    val volume = look.tab.volumes.of(folder)
    val crumbs = remember(folder, volume, accessDenied) { crumbsOf(folder, volume, accessDenied) }
    val onOpenCrumb: (FsPath) -> Unit =
        remember(folder, position, onIntent) {
            { onIntent(PaneIntent.OpenCrumb(it, from = folder, leaving = position.read())) }
        }
    val focus = remember(handle) { HeaderFocus(rows = handle.focus) }
    val hasParent = crumbs.size > 1 && crumbs.last().enabled
    Row(
        // The buttons are inset more than the rows: at their edge they would take the D-pad's way to the other pane.
        modifier =
            if (look.dual) {
                Modifier.entersFromBelowAt(focus.parent.takeIf { hasParent }).padding(end = HemisphereSpacing.s)
            } else {
                Modifier
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SteppedDownText(enabled = !look.active) {
            val info = HeaderInfo(crumbs, volume?.kind, tab.itemCount)
            if (look.dual) {
                FolderHeader(
                    info,
                    onOpenCrumb,
                    onPathCopied,
                    focus,
                    Modifier.weight(1f),
                )
            } else {
                Breadcrumbs(info, onOpenCrumb, onPathCopied, Modifier.weight(1f))
            }
        }
        if (look.dual) {
            val size = Modifier.size(LocalInputMode.current.crumbBarHeight)
            SearchButton(tab, onIntent, size, look.active)
            SortButton(tab, onIntent, size, look.active)
            PaneMenuButton(tab, look.tab.closable, onIntent, size, look.active)
        }
    }
}

/** D-pad up from the rows goes to [target], the folder above, see [HeaderFocus]. */
private fun Modifier.entersFromBelowAt(target: FocusRequester?): Modifier =
    focusProperties {
        onEnter = { if (requestedFocusDirection == FocusDirection.Up) target?.requestFocus() }
    }.focusGroup()

/**
 * The bar on top of a Dual pane's header, filled in the active pane (prototype `.pane.active
 * .phead::before`). Its height is kept when inactive, so the headers line up and nothing shifts on a switch.
 */
@Composable
private fun PaneAccentBar(active: Boolean) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(HemisphereSizes.activePaneBar)
            .then(if (active) Modifier.background(HemisphereTheme.colors.accent.fill) else Modifier),
    )
}
