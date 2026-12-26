package io.github.ctorres345.hemisphere.feature.browser.places

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.domain.files.CommonFolder
import io.github.ctorres345.hemisphere.core.input.GamepadAction
import io.github.ctorres345.hemisphere.core.input.OnGamepadAction
import io.github.ctorres345.hemisphere.core.model.Bookmark
import io.github.ctorres345.hemisphere.feature.browser.BrowserMenu
import io.github.ctorres345.hemisphere.feature.browser.MenuItem
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.BookmarkIntent

/** The rows of the bookmarks. One whose card is out is dimmed and says so; choosing it says it again, in full. */
@Composable
internal fun BookmarkRows(
    shown: PlacesShown,
    style: PlaceRowStyle,
    onChoice: (PlaceChoice) -> Unit,
) {
    shown.bookmarks.forEach { place ->
        key(place.bookmark.id) {
            BookmarkRow(place, place.bookmark.folder == shown.openFolder, style, onChoice)
        }
    }
}

/** The rows of the common folders. */
@Composable
internal fun CommonFolderRows(
    shown: PlacesShown,
    style: PlaceRowStyle,
    onChoice: (PlaceChoice) -> Unit,
) {
    shown.common.forEach { (common, folder) ->
        key(common) {
            PlaceRow(
                PlaceItem(common.icon(), folder.name.orEmpty(), shownInActivePane = folder == shown.openFolder),
                style,
                onClick = { onChoice(PlaceChoice.Open(folder)) },
            )
        }
    }
}

/** While the names show, the row ends in the button for its menu, which a long-press and a gamepad's Ⓧ open too. */
@Composable
private fun BookmarkRow(
    place: BookmarkPlace,
    open: Boolean,
    style: PlaceRowStyle,
    onChoice: (PlaceChoice) -> Unit,
) {
    val bookmark = place.bookmark
    val status = place.status
    var menu by remember(style.expanded) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    if (focused && style.expanded) {
        OnGamepadAction { action -> (action == GamepadAction.Menu).also { if (it) menu = true } }
    }
    Row(
        modifier = Modifier.onFocusChanged { focused = it.hasFocus },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            PlaceRow(
                PlaceItem(
                    icon = R.drawable.ic_bookmark,
                    label = bookmark.name,
                    meta =
                        when (status) {
                            BookmarkPlace.Status.Ready -> null
                            BookmarkPlace.Status.CardOut -> stringResource(R.string.bookmark_card_out)
                            is BookmarkPlace.Status.NeedsGrant -> stringResource(R.string.bookmark_no_access)
                        },
                    shownInActivePane = open,
                    dimmed = status != BookmarkPlace.Status.Ready,
                ),
                style,
                onMenu = { menu = true },
                onClick = {
                    onChoice(
                        if (status is BookmarkPlace.Status.NeedsGrant) {
                            PlaceChoice.Grant(status.volume)
                        } else {
                            PlaceChoice.Open(bookmark.folder)
                        },
                    )
                },
            )
        }
        if (style.expanded) {
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(style.height).focusRing()) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more),
                        contentDescription = stringResource(R.string.bookmark_menu, bookmark.name),
                        tint = HemisphereTheme.colors.textSecondary,
                    )
                }
                BookmarkMenu(menu, bookmark, onDismiss = { menu = false }) { onChoice(PlaceChoice.Change(it)) }
            }
        }
    }
}

@Composable
private fun BookmarkMenu(
    expanded: Boolean,
    bookmark: Bookmark,
    onDismiss: () -> Unit,
    onChoice: (BookmarkIntent) -> Unit,
) {
    BrowserMenu(expanded = expanded, onDismiss = onDismiss) {
        MenuItem(R.string.action_rename, R.drawable.ic_rename) {
            onDismiss()
            onChoice(BookmarkIntent.AskName(bookmark))
        }
        MenuItem(R.string.bookmark_remove, R.drawable.ic_close) {
            onDismiss()
            onChoice(BookmarkIntent.Remove(bookmark))
        }
    }
}

@DrawableRes
private fun CommonFolder.icon(): Int =
    when (this) {
        CommonFolder.Downloads -> R.drawable.ic_place_downloads
        CommonFolder.Documents -> R.drawable.ic_type_document
        CommonFolder.Pictures -> R.drawable.ic_type_image
        CommonFolder.Camera -> R.drawable.ic_place_camera
        CommonFolder.Videos -> R.drawable.ic_type_video
        CommonFolder.Music -> R.drawable.ic_type_audio
    }
