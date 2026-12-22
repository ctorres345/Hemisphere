package io.github.ctorres345.hemisphere.feature.browser.places

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneHandle
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId

/**
 * What Places keeps on the screen and not in the state: whether the drawer is open, focus for the
 * button that opens it, and a handle on each pane, so a choice can move focus there.
 */
internal class PlacesUi(
    drawerOpen: MutableState<Boolean>,
) {
    var drawerOpen by drawerOpen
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
    // The layout can switch under an open drawer (rotation); it must not come back on the way back.
    LaunchedEffect(dual) { if (dual) drawerOpen.value = false }
    return remember { PlacesUi(drawerOpen) }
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
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
): (PlaceChoice) -> Unit {
    val focusManager = LocalFocusManager.current
    return remember(ui, pane, onIntent, onOpenTrash, onOpenSettings, focusManager) {
        { choice ->
            // Closed first, so focus can leave the drawer. It stays open behind the system's grant screen.
            if (choice !is PlaceChoice.Grant) ui.drawerOpen = false
            when (choice) {
                is PlaceChoice.Open -> {
                    val handle = ui.panes.getValue(pane)
                    onIntent(BrowserIntent.OpenPlace(choice.volume, leaving = handle.position?.invoke()))
                    // Out of Places and into the pane; a pane with nothing to focus just drops the focus.
                    if (!handle.focus.requestFocus()) focusManager.clearFocus()
                }

                is PlaceChoice.Grant -> {
                    onIntent(BrowserIntent.RequestGrant(choice.volume))
                }

                PlaceChoice.Trash -> {
                    onOpenTrash()
                }

                PlaceChoice.Settings -> {
                    onOpenSettings()
                }
            }
        }
    }
}
