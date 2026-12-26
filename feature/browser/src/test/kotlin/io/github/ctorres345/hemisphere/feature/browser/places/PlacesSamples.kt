package io.github.ctorres345.hemisphere.feature.browser.places

import io.github.ctorres345.hemisphere.core.domain.files.CommonFolder
import io.github.ctorres345.hemisphere.core.domain.files.Place
import io.github.ctorres345.hemisphere.core.model.Bookmark
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.ShellState
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.BookmarksState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/** A Browser with internal storage (open in the active, left pane), an SD card and a USB drive. */
internal object PlacesSamples {
    private val INTERNAL = Volume(VolumeId("primary"), "Internal storage", Volume.Kind.Internal)
    private val SD = Volume(VolumeId("sd"), "SD card", Volume.Kind.SdCard)
    private val USB = Volume(VolumeId("usb"), "USB drive", Volume.Kind.Usb)

    val home = INTERNAL.root()

    fun state(
        layout: PaneLayout,
        sdAccess: Volume.Access = Volume.Access.Ready,
        internalAccess: Volume.Access = Volume.Access.Ready,
    ) = BrowserUiState(
        shell = ShellState(layout = layout),
        panes =
            mapOf(
                PaneId.Left to pane(if (internalAccess.browsable) home else SD.root(), "Albums", "Download"),
                PaneId.Right to pane(USB.root(), "ROMs", "Saves"),
            ),
        volumes = listOf(INTERNAL.copy(access = internalAccess), SD.copy(access = sdAccess), USB),
        places =
            listOf(
                Place(
                    INTERNAL.copy(access = internalAccess),
                    freeBytes = if (internalAccess.browsable) 41_000_000_000 else null,
                ),
                Place(
                    SD.copy(access = sdAccess),
                    freeBytes = if (sdAccess.browsable) 212_000_000_000 else null,
                ),
                Place(USB, freeBytes = 8_000_000_000),
            ),
    )

    /** Two bookmarks, the second on a card that is out, and the common folders of a new device. */
    fun withFolders(layout: PaneLayout): BrowserUiState {
        val taken = VolumeId("taken")
        val saved =
            listOf(
                Bookmark(1, SD.root().child("ROMs"), "ROMs"),
                Bookmark(2, FsPath.root(taken).child("Saves"), "Old saves"),
            )
        val common =
            listOf(CommonFolder.Downloads, CommonFolder.Pictures, CommonFolder.Camera).associateWith {
                home.child(it.folderName)
            }
        return state(layout).copy(placesSettled = true, bookmarks = BookmarksState(saved, common))
    }

    /** Three tabs in the left pane, the second shown, and two in the right one, the first shown. */
    fun withTabs(layout: PaneLayout): BrowserUiState {
        val state = nested(layout)
        val shown = state.panes.getValue(PaneId.Left).tab
        val card = TabState(backStack = listOf(SD.root()))
        val right = state.panes.getValue(PaneId.Right).tab
        val left = listOf(TabState(backStack = listOf(home)), shown.copy(id = 1), card.copy(id = 2))
        val panes =
            mapOf(
                PaneId.Left to PaneState(left, activeTab = 1),
                PaneId.Right to PaneState(listOf(right, card.copy(id = 1))),
            )
        return state.copy(panes = panes)
    }

    /** The first bookmark of [withFolders] open, with its folder deleted. */
    fun bookmarkGone(layout: PaneLayout): BrowserUiState {
        val state = withFolders(layout)
        val gone = Listing(emptyList(), complete = true, error = FsError.NotFound)
        val folder =
            state.bookmarks.saved
                .first()
                .folder
        val pane = PaneState(listOf(TabState(backStack = listOf(home, folder), listing = gone)))
        return state.copy(panes = state.panes + (PaneId.Left to pane))
    }

    /** The left pane two folders down, so its header has folders above the open one. */
    fun nested(layout: PaneLayout): BrowserUiState {
        val state = state(layout)
        return state.copy(
            panes =
                state.panes + (PaneId.Left to pane(home.child("Download").child("ROMs"), "GBA", "PS1")),
        )
    }

    private fun pane(
        folder: FsPath,
        vararg folders: String,
    ) = PaneState(
        listOf(
            TabState(
                backStack = listOf(folder),
                counts = folders.withIndex().associate { (index, name) -> folder.child(name).key to 1 + index * 23 },
                listing =
                    Listing(
                        folders.map { Entry(it, Entry.Kind.Folder) },
                        complete = true,
                        sort = FolderSort.DEFAULT,
                    ),
            ),
        ),
    )
}
