package io.github.ctorres345.hemisphere.feature.browser.places

import io.github.ctorres345.hemisphere.core.domain.files.CommonFolder
import io.github.ctorres345.hemisphere.core.domain.files.Place
import io.github.ctorres345.hemisphere.core.model.Bookmark
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.storage
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.BookmarkNotice

/**
 * The rows of Places, in both the drawer and the rail. A [common] folder with a bookmark shows as that alone.
 * [openVolume] and [openFolder] say which row is shown in the active pane, one at most.
 */
internal data class PlacesShown(
    val volumes: List<Place>,
    val bookmarks: List<BookmarkPlace>,
    val common: Map<CommonFolder, FsPath>,
    val openVolume: VolumeId?,
    val openFolder: FsPath?,
) {
    /** Changes when a row comes or goes, or when the access to a volume swaps its row for another. */
    val rowKeys: List<Any> = volumes.map { it.volume } + bookmarks.map { it.bookmark.id } + common.keys
}

/** One bookmark in Places. */
internal data class BookmarkPlace(
    val bookmark: Bookmark,
    val status: Status,
) {
    sealed interface Status {
        data object Ready : Status

        /** Its card or drive is not mounted. */
        data object CardOut : Status

        /** [volume] is there, but the app needs a grant to read it. */
        data class NeedsGrant(
            val volume: Volume,
        ) : Status
    }
}

internal fun BrowserUiState.placesShown(): PlacesShown {
    val open = activePane?.tab?.folder
    val unmarked = bookmarks.common.filterValues { bookmarks.of(it) == null }
    val openFolder =
        open?.withoutRef()?.takeIf { it in unmarked.values || bookmarks.of(it) != null }
    return PlacesShown(
        volumes = places,
        bookmarks = bookmarks.saved.map { BookmarkPlace(it, statusOf(it)) },
        common = unmarked,
        openVolume = open?.storage.takeIf { openFolder == null },
        openFolder = openFolder,
    )
}

private fun BrowserUiState.statusOf(bookmark: Bookmark): BookmarkPlace.Status {
    val volume = volumeOf(bookmark.folder.volume)
    return when {
        volume?.access?.browsable == false -> BookmarkPlace.Status.NeedsGrant(volume)
        volume == null && placesSettled -> BookmarkPlace.Status.CardOut
        else -> BookmarkPlace.Status.Ready
    }
}

/**
 * The app's own folder is among the volumes, not in Places. A folder granted by hand stays in both while its card is
 * out, to be granted again: it is not there either.
 */
private fun BrowserUiState.volumeOf(id: VolumeId): Volume? =
    (places.firstOrNull { it.volume.id == id }?.volume ?: volumes.firstOrNull { it.id == id })?.takeIf { !it.away }

/**
 * [folder], when it can be opened; null when its volume is not there or needs a grant. While a card may
 * only be slow to answer, a folder on it opens at once, and waits for it in the pane.
 */
internal fun BrowserUiState.placeToOpen(folder: FsPath): FsPath? {
    val volume = volumeOf(folder.volume) ?: return folder.takeIf { !placesSettled }
    return folder.takeIf { volume.access.browsable }
}

/** What to say when [folder] is on a card that is out. Nothing for the card itself: its row is about to go. */
internal fun BrowserUiState.cardOut(folder: FsPath): BookmarkNotice? {
    val name = bookmarks.of(folder)?.name ?: folder.name
    return name?.takeIf { volumeOf(folder.volume) == null }?.let { BookmarkNotice.CardOut(it) }
}
