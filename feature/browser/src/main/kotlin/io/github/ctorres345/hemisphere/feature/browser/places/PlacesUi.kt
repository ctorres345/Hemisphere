package io.github.ctorres345.hemisphere.feature.browser.places

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.feature.browser.BrowserExits
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.delete.DeleteIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneHandle
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/**
 * What Places keeps on the screen and not in the state: whether the drawer is open or a tap opened the rail,
 * focus for the button that opens it, and a handle on each pane, so a choice can move focus there.
 */
internal class PlacesUi(
    drawerOpen: MutableState<Boolean>,
) {
    var drawerOpen by drawerOpen
    var railTapped by mutableStateOf(false)
    val button = FocusRequester()
    val panes = PaneId.entries.associateWith { PaneHandle() }

    fun closeDrawer() {
        drawerOpen = false
        button.requestFocus()
    }
}

@Composable
internal fun rememberPlacesUi(dual: Boolean): PlacesUi {
    val drawerOpen = rememberSaveable { mutableStateOf(false) }
    val ui = remember { PlacesUi(drawerOpen) }
    LaunchedEffect(dual) { if (dual) ui.drawerOpen = false else ui.railTapped = false }
    return ui
}

/** The rows of Places, made again only when something they show changes. */
@Composable
internal fun rememberPlacesShown(state: BrowserUiState): PlacesShown {
    val (saved, common) = state.bookmarks
    val open = state.activePane?.tab?.folder
    return remember(state.places, state.placesSettled, state.volumes, saved, common, open) { state.placesShown() }
}

/**
 * Does what the user chose, for the active [pane]. Remembered, so Places does not redraw each time a
 * listing or the selection changes.
 */
@Composable
internal fun rememberOnChoice(
    ui: PlacesUi,
    pane: PaneId,
    onIntent: (BrowserIntent) -> Unit,
    exits: BrowserExits,
): (PlaceChoice) -> Unit {
    val focusManager = LocalFocusManager.current
    return remember(ui, pane, onIntent, exits, focusManager) {
        { choice ->
            if (choice.leavesPlaces) ui.drawerOpen = false
            when (choice) {
                is PlaceChoice.Open -> {
                    val opened = ui.panes.getValue(pane)
                    onIntent(BrowserIntent.OpenPlace(choice.folder, opened.position.read()))
                    focusManager.clearFocus()
                    opened.focusWhenListed = true
                }

                is PlaceChoice.Change -> {
                    onIntent(BrowserIntent.Bookmark(choice.intent))
                }

                is PlaceChoice.Grant -> {
                    if (choice.volume.kind == Volume.Kind.Internal) {
                        exits.onGrantStorage()
                    } else {
                        onIntent(BrowserIntent.RequestGrant(choice.volume))
                    }
                }

                PlaceChoice.Trash -> {
                    onIntent(BrowserIntent.Delete(DeleteIntent.OpenTrash))
                    exits.onOpenTrash()
                }

                PlaceChoice.SingleLayout -> {
                    onIntent(BrowserIntent.ToggleLayout)
                    ui.panes.getValue(pane).takeFocusFromRail()
                }

                PlaceChoice.Ftp -> {
                    exits.onOpenFtp()
                }

                PlaceChoice.Settings -> {
                    exits.onOpenSettings()
                }
            }
        }
    }
}

/**
 * On a gamepad or keyboard, moves focus to the first row of a place opened from Places, once it is
 * listed, or to [ifNoRows] when there is none (design-system §14). A search goes to its first result; when it finds
 * nothing the focus stays in its field.
 */
@Composable
internal fun FocusWhenListed(
    tab: TabState,
    pane: PaneHandle,
    ifNoRows: FocusRequester?,
) {
    val showsFocus = LocalInputMode.current.showsFocus
    val listed = tab.isComplete || tab.rows.isNotEmpty()
    DisposableEffect(pane) { onDispose { pane.focusWhenListed = false } }
    LaunchedEffect(pane.focusWhenListed, listed) {
        if (!pane.focusWhenListed || !listed) return@LaunchedEffect
        awaitLayout()
        pane.focusWhenListed = false
        val foundNothing = tab.search != null && tab.rows.isEmpty()
        if (showsFocus && !foundNothing && !pane.focus.requestFocus()) ifNoRows?.requestFocus()
    }
}

private suspend fun awaitLayout() = withFrameNanos {}

/** What the rail asks for: a place chosen, each time it expands, and the focus put back in the pane. */
internal class RailActions(
    val onChoice: (PlaceChoice) -> Unit,
    val onExpanded: () -> Unit,
    val onLeave: () -> Unit,
)

private fun PaneHandle.takeFocusFromRail() {
    focusWhenListed = true
}
