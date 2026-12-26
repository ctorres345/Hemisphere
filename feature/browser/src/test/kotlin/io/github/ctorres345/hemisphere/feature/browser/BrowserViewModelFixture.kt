package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.ui.unit.Dp
import androidx.lifecycle.SavedStateHandle
import io.github.ctorres345.hemisphere.core.data.user.BookmarkRepository
import io.github.ctorres345.hemisphere.core.data.user.FolderViewRepository
import io.github.ctorres345.hemisphere.core.domain.bookmarks.AddBookmarkUseCase
import io.github.ctorres345.hemisphere.core.domain.bookmarks.ObserveBookmarksUseCase
import io.github.ctorres345.hemisphere.core.domain.bookmarks.RemoveBookmarkUseCase
import io.github.ctorres345.hemisphere.core.domain.bookmarks.RenameBookmarkUseCase
import io.github.ctorres345.hemisphere.core.domain.details.GetFileFactsUseCase
import io.github.ctorres345.hemisphere.core.domain.details.MeasureItemsUseCase
import io.github.ctorres345.hemisphere.core.domain.details.ReadChecksumsUseCase
import io.github.ctorres345.hemisphere.core.domain.files.CompressEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.CopyEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.CreateEntryUseCase
import io.github.ctorres345.hemisphere.core.domain.files.DeleteEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.DescribeReceivedFilesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ExtractArchiveUseCase
import io.github.ctorres345.hemisphere.core.domain.files.GetFolderLockUseCase
import io.github.ctorres345.hemisphere.core.domain.files.GetHomeFolderUseCase
import io.github.ctorres345.hemisphere.core.domain.files.MoveEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveCommonFoldersUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveFolderCountsUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveFolderUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObservePlacesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveVolumesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.RenameEntryUseCase
import io.github.ctorres345.hemisphere.core.domain.files.RequestVolumeGrantUseCase
import io.github.ctorres345.hemisphere.core.domain.files.SaveReceivedFilesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.SearchFilesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.SetFolderSortUseCase
import io.github.ctorres345.hemisphere.core.domain.files.SetFolderViewUseCase
import io.github.ctorres345.hemisphere.core.domain.files.UnlockArchiveUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.HasActiveJobsUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.UndoLastUseCase
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.domain.settings.SetLayoutPinUseCase
import io.github.ctorres345.hemisphere.core.domain.settings.SetShowHiddenFilesUseCase
import io.github.ctorres345.hemisphere.core.fs.LockedFolders
import io.github.ctorres345.hemisphere.core.fs.testing.FakeReceivedFiles
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashSupport
import io.github.ctorres345.hemisphere.core.model.FileFacts
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.testing.FakeBookmarkRepository
import io.github.ctorres345.hemisphere.core.testing.FakeFolderViewRepository
import io.github.ctorres345.hemisphere.core.testing.FakeGrantRequests
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import io.github.ctorres345.hemisphere.core.testing.MainDispatcherRule
import io.github.ctorres345.hemisphere.feature.browser.layout.BrowserWindow
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import org.junit.Rule

/** Real use cases over the in-memory provider, shared by the Browser ViewModel tests. No mocks. */
abstract class BrowserViewModelFixture(
    protected val provider: InMemoryProvider = InMemoryProvider(),
) {
    @get:Rule
    val main = MainDispatcherRule()

    protected val volumes = FakeVolumeRepository(provider)
    protected val home: FsPath = volumes.homeFolder()
    protected val music = home.child("Music")

    protected val settings = FakeSettingsRepository()
    protected val grants = FakeGrantRequests()
    protected val jobs = FakeJobQueue()
    protected val sent = FakeReceivedFiles()

    /** What files say about themselves, by name. */
    protected val facts = mutableMapOf<String, FileFacts>()
    protected open val folderViews: FolderViewRepository = FakeFolderViewRepository()

    protected open val bookmarks: BookmarkRepository = FakeBookmarkRepository()

    /** A 1080p handheld in landscape: Auto shows Dual. */
    protected val handheld = BrowserWindow(Dp(960f), Orientation.Landscape)

    protected fun viewModel(
        sdkInt: Int = LockedFolders.API_R,
        savedState: SavedStateHandle = SavedStateHandle(),
    ) = BrowserViewModel(
        savedState,
        GetHomeFolderUseCase(volumes),
        ObservePlacesUseCase(ObserveVolumesUseCase(volumes), volumes),
        ObserveSettingsUseCase(settings),
        ObserveVolumesUseCase(volumes),
        RenameEntryUseCase(jobs, volumes),
        CreateEntryUseCase(jobs, volumes),
        CopyEntriesUseCase(jobs),
        MoveEntriesUseCase(jobs),
        DeleteEntriesUseCase(jobs, volumes, TrashSupport(volumes)),
        UndoLastUseCase(jobs),
        ExtractArchiveUseCase(jobs, volumes),
        UnlockArchiveUseCase(volumes),
        CompressEntriesUseCase(jobs, volumes),
        DescribeReceivedFilesUseCase(sent),
        SaveReceivedFilesUseCase(jobs, volumes) {},
        ObserveFolderUseCase(volumes, folderViews, jobs, settings, main.dispatcher),
        ObserveFolderCountsUseCase(volumes, jobs, settings, main.dispatcher),
        GetFolderLockUseCase(LockedFolders(sdkInt), volumes),
        SearchFilesUseCase(
            volumes,
            GetFolderLockUseCase(LockedFolders(sdkInt), volumes),
            jobs,
            settings,
            main.dispatcher,
        ),
        ObserveBookmarksUseCase(bookmarks, volumes),
        ObserveCommonFoldersUseCase(ObserveVolumesUseCase(volumes), volumes),
        AddBookmarkUseCase(bookmarks, ObserveBookmarksUseCase(bookmarks, volumes)),
        RenameBookmarkUseCase(bookmarks),
        RemoveBookmarkUseCase(bookmarks),
        MeasureItemsUseCase(volumes, GetFolderLockUseCase(LockedFolders(sdkInt), volumes), main.dispatcher),
        GetFileFactsUseCase { file -> facts[file.entry.name] },
        ReadChecksumsUseCase(volumes, main.dispatcher),
        SetLayoutPinUseCase(settings),
        RequestVolumeGrantUseCase(grants),
        SetFolderSortUseCase(folderViews),
        SetFolderViewUseCase(folderViews),
        SetShowHiddenFilesUseCase(settings),
        HasActiveJobsUseCase(jobs),
    )

    protected val BrowserViewModel.tab: TabState get() = state.value.activePane!!.tab

    protected fun BrowserViewModel.send(intent: PaneIntent) = onIntent(BrowserIntent.Pane(PaneId.Left, intent))

    protected fun BrowserViewModel.open(name: String) =
        send(PaneIntent.OpenEntry(tab.listing.entries.first { it.name == name }, from = tab.folder, leaving = null))
}
