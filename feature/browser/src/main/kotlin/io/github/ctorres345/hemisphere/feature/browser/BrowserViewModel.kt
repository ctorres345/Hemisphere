package io.github.ctorres345.hemisphere.feature.browser

import android.database.SQLException
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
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
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.isSamePlaceAs
import io.github.ctorres345.hemisphere.core.model.layoutFor
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.core.mvi.MviViewModel
import io.github.ctorres345.hemisphere.feature.browser.archive.openedByTap
import io.github.ctorres345.hemisphere.feature.browser.archive.openedInside
import io.github.ctorres345.hemisphere.feature.browser.archive.orArchiveGone
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.BookmarkActions
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.BookmarkResult
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.bookmarkedBy
import io.github.ctorres345.hemisphere.feature.browser.breadcrumbs.openedByCrumb
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardActions
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardSender
import io.github.ctorres345.hemisphere.feature.browser.clipboard.clipboardFor
import io.github.ctorres345.hemisphere.feature.browser.delete.DeleteActions
import io.github.ctorres345.hemisphere.feature.browser.delete.deleteRequestFor
import io.github.ctorres345.hemisphere.feature.browser.details.DetailsActions
import io.github.ctorres345.hemisphere.feature.browser.details.detailsFor
import io.github.ctorres345.hemisphere.feature.browser.extract.ExtractActions
import io.github.ctorres345.hemisphere.feature.browser.extract.extractionFor
import io.github.ctorres345.hemisphere.feature.browser.layout.BrowserWindow
import io.github.ctorres345.hemisphere.feature.browser.layout.SavedShell
import io.github.ctorres345.hemisphere.feature.browser.open.OpenFileResult
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneCounts
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneListings
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.SavedPanes
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.password.PasswordActions
import io.github.ctorres345.hemisphere.feature.browser.password.passwordPromptIn
import io.github.ctorres345.hemisphere.feature.browser.password.shownPanesInside
import io.github.ctorres345.hemisphere.feature.browser.places.cardOut
import io.github.ctorres345.hemisphere.feature.browser.places.placeToOpen
import io.github.ctorres345.hemisphere.feature.browser.receive.ReceiveActions
import io.github.ctorres345.hemisphere.feature.browser.rename.NameDialogs
import io.github.ctorres345.hemisphere.feature.browser.rename.NameJobs
import io.github.ctorres345.hemisphere.feature.browser.rename.nameDialogFor
import io.github.ctorres345.hemisphere.feature.browser.search.PaneSearches
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.actionTarget
import io.github.ctorres345.hemisphere.feature.browser.selection.rowOf
import io.github.ctorres345.hemisphere.feature.browser.selection.selectionResultFor
import io.github.ctorres345.hemisphere.feature.browser.share.ShareResult
import io.github.ctorres345.hemisphere.feature.browser.tabs.tabResultFor
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

/**
 * The Browser screen. It only routes: intents become use-case calls and their output becomes
 * [BrowserResult]s; the pane logic is in `pane/`. Back stacks, scroll anchors, the active pane and the
 * layout are saved in [SavedStateHandle] when Android asks, so they survive process death.
 *
 * The layout follows the user's pin for the window's orientation, or the window width under Auto
 * (design-system §2). Only the shown panes are listed: a pane Single hides keeps its history but reads
 * nothing until it shows again. With the screen in the background nothing is listed ([PaneListings]).
 *
 * A pane whose volume is removed goes to the home folder (`reduce`), and is listed again there.
 */
@HiltViewModel
class BrowserViewModel
    @Inject
    @Suppress("LongParameterList") // One use case per action (architecture §6.2), and Hilt fills them in.
    constructor(
        savedState: SavedStateHandle,
        private val getHomeFolder: GetHomeFolderUseCase,
        observePlaces: ObservePlacesUseCase,
        observeSettings: ObserveSettingsUseCase,
        observeVolumes: ObserveVolumesUseCase,
        renameEntry: RenameEntryUseCase,
        createEntry: CreateEntryUseCase,
        copyEntries: CopyEntriesUseCase,
        moveEntries: MoveEntriesUseCase,
        deleteEntries: DeleteEntriesUseCase,
        undoLast: UndoLastUseCase,
        extractArchive: ExtractArchiveUseCase,
        unlockArchive: UnlockArchiveUseCase,
        compressEntries: CompressEntriesUseCase,
        describeReceivedFiles: DescribeReceivedFilesUseCase,
        saveReceivedFiles: SaveReceivedFilesUseCase,
        observeFolder: ObserveFolderUseCase,
        observeFolderCounts: ObserveFolderCountsUseCase,
        getFolderLock: GetFolderLockUseCase,
        searchFiles: SearchFilesUseCase,
        observeBookmarks: ObserveBookmarksUseCase,
        observeCommonFolders: ObserveCommonFoldersUseCase,
        addBookmark: AddBookmarkUseCase,
        renameBookmark: RenameBookmarkUseCase,
        removeBookmark: RemoveBookmarkUseCase,
        measureItems: MeasureItemsUseCase,
        getFileFacts: GetFileFactsUseCase,
        readChecksums: ReadChecksumsUseCase,
        private val setLayoutPin: SetLayoutPinUseCase,
        private val requestVolumeGrant: RequestVolumeGrantUseCase,
        private val setFolderSort: SetFolderSortUseCase,
        private val setFolderView: SetFolderViewUseCase,
        private val setShowHiddenFiles: SetShowHiddenFilesUseCase,
        private val hasActiveJobs: HasActiveJobsUseCase,
    ) : MviViewModel<BrowserUiState, BrowserIntent, BrowserResult>(
            initialState(savedState, getHomeFolder),
            ::reduce,
        ) {
        // Declared above init: Kotlin runs them in order.
        private val counts =
            PaneCounts(observeFolderCounts, state = { state.value }) { pane, result ->
                emit(BrowserResult.Pane(pane, result))
            }
        private val searches =
            PaneSearches(searchFiles, tab = { state.value.panes[it]?.tab }) { pane, result ->
                emit(BrowserResult.Pane(pane, PaneResult.Search(result)))
            }
        private val listings =
            PaneListings(
                scope = viewModelScope,
                observeFolder = observeFolder,
                followers = listOf(counts, searches),
                getFolderLock = getFolderLock,
                state = { state.value },
                emit = { pane, result -> emit(BrowserResult.Pane(pane, result.orArchiveGone(getHomeFolder::invoke))) },
            )
        private var window: BrowserWindow? = null
        private var settings: Settings? = null

        private val nameDialogs =
            NameDialogs(
                scope = viewModelScope,
                jobs = NameJobs(renameEntry, createEntry, compressEntries),
                state = { state.value },
                emit = { emit(BrowserResult.Naming(it)) },
                stopReveal = { pane, name -> emit(BrowserResult.Pane(pane, PaneResult.Revealed(name))) },
            )

        private val clipboard =
            ClipboardActions(
                scope = viewModelScope,
                sender = ClipboardSender(copyEntries, moveEntries, observeFolder, getFolderLock),
                state = { state.value },
                emit = { emit(BrowserResult.Clipboard(it)) },
            )

        private val deletes =
            DeleteActions(
                scope = viewModelScope,
                deleteEntries = deleteEntries,
                undoLast = undoLast,
                state = { state.value },
                emit = { emit(BrowserResult.Delete(it)) },
            )

        private val extractions =
            ExtractActions(viewModelScope, extractArchive) { emit(BrowserResult.Extract(it)) }

        private val passwords =
            PasswordActions(
                scope = viewModelScope,
                unlockArchive = unlockArchive,
                prompt = { state.value.passwords.prompt },
                emit = { emit(BrowserResult.Password(it)) },
                onUnlocked = { asked ->
                    asked.extraction?.let(extractions::start)
                    state.value.shownPanesInside(asked.archive).forEach(listings::list)
                },
            )

        private val details =
            DetailsActions(
                scope = viewModelScope,
                measureItems = measureItems,
                getFileFacts = getFileFacts,
                readChecksums = readChecksums,
                state = { state.value.details },
                emit = { emit(BrowserResult.ShowDetails(it)) },
            )

        private val receiving =
            ReceiveActions(
                scope = viewModelScope,
                describe = describeReceivedFiles,
                save = saveReceivedFiles,
                getFolderLock = getFolderLock,
                state = { state.value },
                emit = { emit(BrowserResult.Receive(it)) },
            )

        private val bookmarks =
            BookmarkActions(
                scope = viewModelScope,
                addBookmark = addBookmark,
                renameBookmark = renameBookmark,
                removeBookmark = removeBookmark,
                state = { state.value.bookmarks },
                emit = { emit(BrowserResult.Bookmark(it)) },
            )

        /** Places came into view: its free space and its common folders are read again. */
        private val placesRefreshes =
            MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

        init {
            savedState.setSavedStateProvider(SavedPanes.KEY) { SavedPanes.save(state.value.panes) }
            savedState.setSavedStateProvider(SavedShell.KEY) { SavedShell.save(state.value.shell) }
            state.value.shownPanes.forEach(listings::list)
            observePlaces(placesRefreshes)
                .onEach { applyPlaces(BrowserResult.PlacesChanged(it.places, getHomeFolder(), it.settled)) }
                .launchIn(viewModelScope)
            merge(
                observeBookmarks().map { BookmarkResult.Listed(it) },
                observeCommonFolders(placesRefreshes).map { BookmarkResult.CommonFound(it) },
            ).onEach { emit(BrowserResult.Bookmark(it)) }
                .launchIn(viewModelScope)
            observeSettings()
                .onEach {
                    settings = it
                    relayout()
                }.launchIn(viewModelScope)
            observeVolumes()
                .onEach { emit(BrowserResult.VolumesChanged(it)) }
                .launchIn(viewModelScope)
        }

        @Suppress("CyclomaticComplexMethod", "LongMethod") // One branch per intent, each a single call.
        override fun onIntent(intent: BrowserIntent) {
            when (intent) {
                is BrowserIntent.Pane -> {
                    onPaneIntent(intent.pane, intent.intent)
                }

                is BrowserIntent.WindowChanged -> {
                    window = intent.window
                    relayout()
                }

                is BrowserIntent.Activate -> {
                    emit(BrowserResult.Activated(intent.pane))
                }

                BrowserIntent.ToggleLayout -> {
                    toggleLayout()
                }

                is BrowserIntent.OpenPlace -> {
                    openPlace(intent)
                }

                is BrowserIntent.RequestGrant -> {
                    requestVolumeGrant(intent.volume)
                }

                BrowserIntent.PlacesShown -> {
                    placesRefreshes.tryEmit(Unit)
                }

                is BrowserIntent.Naming -> {
                    nameDialogs.onIntent(intent.intent)
                }

                is BrowserIntent.Clipboard -> {
                    clipboard.onIntent(intent.intent)
                }

                is BrowserIntent.Delete -> {
                    deletes.onIntent(intent.intent)
                }

                is BrowserIntent.Password -> {
                    passwords.onIntent(intent.intent)
                }

                is BrowserIntent.Bookmark -> {
                    bookmarks.onIntent(intent.intent)
                }

                is BrowserIntent.ShowDetails -> {
                    details.onIntent(intent.intent)
                }

                is BrowserIntent.FileOpened -> {
                    emit(BrowserResult.OpenFile(OpenFileResult.Ended(intent.id, intent.problem)))
                }

                is BrowserIntent.FilesShared -> {
                    emit(BrowserResult.Share(ShareResult.Ended(intent.id, intent.problem)))
                }

                BrowserIntent.EditorOpened -> {
                    emit(BrowserResult.EditText(file = null))
                }

                is BrowserIntent.Receive -> {
                    receiving.onIntent(intent.intent)
                }

                BrowserIntent.PathCopied -> {
                    emit(BrowserResult.PathCopied)
                }

                is BrowserIntent.MessageShown -> {
                    emit(BrowserResult.MessageCleared(intent.id))
                }

                BrowserIntent.Started -> {
                    if (listings.onStarted()) placesRefreshes.tryEmit(Unit)
                }

                BrowserIntent.Stopped -> {
                    listings.onStopped()
                }

                BrowserIntent.Resumed -> {
                    if (listings.onResumed()) placesRefreshes.tryEmit(Unit)
                }
            }
        }

        private fun applyPlaces(result: BrowserResult.PlacesChanged) {
            val before = state.value.panes
            emit(result)
            val after = state.value
            val sentHome = after.shownPanes.filter { after.panes[it]?.tab?.folder != before[it]?.tab?.folder }
            sentHome.forEach(listings::list)
        }

        /**
         * Opens a place's root, or a folder on it, in the active pane. One that is not there now does not open,
         * which the user is told for a folder. Where it is open already, a search there makes way for its rows.
         */
        private fun openPlace(intent: BrowserIntent.OpenPlace) {
            val current = state.value
            val target = current.placeToOpen(intent.folder)
            val pane = current.shell.activePane
            val tab = current.panes[pane]?.tab
            when {
                target == null -> {
                    current.cardOut(intent.folder)?.let { emit(BrowserResult.Bookmark(BookmarkResult.Told(it))) }
                }

                tab?.folder?.isSamePlaceAs(target) == true -> {
                    if (tab.search != null) searches.close(pane)
                }

                else -> {
                    emit(BrowserResult.Pane(pane, PaneResult.Opened(target, intent.leaving)))
                    listings.list(pane)
                }
            }
        }

        /** Shows the layout the pin and window call for; lists a pane that shows, stops one that hides. */
        private fun relayout() {
            val shown = window
            val pin = shown?.let { settings?.pinFor(it.orientation) } ?: return
            val next = layoutFor(pin, shown.wideEnough)
            if (next == state.value.shell.layout) return
            val before = state.value.shownPanes
            emit(BrowserResult.LayoutChanged(next))
            val after = state.value.shownPanes
            (before - after.toSet()).forEach(listings::cancel)
            (after - before.toSet()).forEach(listings::list)
        }

        /** Pins the layout not shown for this orientation; the settings flow then switches to it. */
        private fun toggleLayout() {
            val orientation = window?.orientation ?: return
            val pin = if (state.value.shell.layout == PaneLayout.Dual) LayoutPin.Single else LayoutPin.Dual
            save { setLayoutPin(orientation, pin) }
        }

        private fun onPaneIntent(
            pane: PaneId,
            intent: PaneIntent,
        ) {
            when (intent) {
                is PaneIntent.FoldersShown -> {
                    counts.onFoldersShown(pane, intent)
                }

                PaneIntent.RemoveBookmark -> {
                    state.value.panes[pane]?.let { bookmarks.removeOf(it.tab.folder) }
                }

                PaneIntent.EnterPassword -> {
                    passwords.ask(
                        state.value.panes[pane]
                            ?.tab
                            ?.passwordPromptIn(pane),
                    )
                }

                is PaneIntent.Search -> {
                    searches.onIntent(pane, intent.intent)
                }

                else -> {
                    state.value.panes[pane]?.let { shown ->
                        val tabs = shown.tabResultFor(intent)
                        if (tabs == null) onTabIntent(pane, shown.tab, intent) else listings.changeTabs(pane, tabs)
                    }
                }
            }
        }

        private fun onTabIntent(
            pane: PaneId,
            tab: TabState,
            intent: PaneIntent,
        ) {
            val selection = tab.selectionResultFor(intent)
            val moved = if (selection == null) tab.movedBy(intent) else null
            val naming = state.value.nameDialogFor(pane, intent)
            val handedOver = tab.handedOverBy(pane, intent, hasActiveJobs)
            val choice = tab.choiceFor(intent)
            val bookmarked = tab.bookmarkedBy(intent)
            when {
                selection != null -> {
                    emit(BrowserResult.Pane(pane, PaneResult.Selection(selection)))
                }

                moved == PaneResult.WentBack && tab.search != null -> {
                    searches.close(pane)
                }

                moved != null -> {
                    emit(BrowserResult.Pane(pane, moved))
                    listings.list(pane)
                }

                naming != null -> {
                    nameDialogs.open(naming)
                }

                actsOn(pane, tab, intent) -> {}

                handedOver != null -> {
                    emit(handedOver)
                }

                bookmarked != null -> {
                    bookmarks.add(bookmarked)
                }

                choice != null -> {
                    save(choice)
                }

                intent is PaneIntent.Retry -> {
                    listings.list(pane)
                }

                intent is PaneIntent.Revealed -> {
                    emit(BrowserResult.Pane(pane, PaneResult.Revealed(intent.name)))
                }

                // Back at the root is left to the system.
                else -> {}
            }
        }

        /** Starts the copy, move, delete or extraction [intent] asks for, or opens the details. False for none. */
        private fun actsOn(
            pane: PaneId,
            tab: TabState,
            intent: PaneIntent,
        ): Boolean {
            val chosen = tab.clipboardFor(intent)
            val delete = tab.deleteRequestFor(pane, intent)
            val extraction = tab.extractionFor(pane, intent)
            val asked = tab.detailsFor(pane, intent)
            chosen?.let { clipboard.start(pane, it) }
            delete?.let(deletes::start)
            extraction?.let(extractions::start)
            asked?.let(details::open)
            return listOf(chosen, delete, extraction, asked).any { it != null }
        }

        /**
         * What [intent] saves about how folders are shown; null when it saves nothing. The listings follow it.
         */
        private fun TabState.choiceFor(intent: PaneIntent): (suspend () -> Unit)? =
            when {
                intent is PaneIntent.Sort && intent.from == folder -> {
                    { setFolderSort(intent.from, intent.sort) }
                }

                intent is PaneIntent.View && intent.from == folder -> {
                    { setFolderView(intent.from, intent.view) }
                }

                intent is PaneIntent.ShowHidden -> {
                    { setShowHiddenFiles(intent.show) }
                }

                else -> {
                    null
                }
            }

        /** Runs [write], which saves a choice. A failed one keeps what is shown; the user can choose again. */
        private fun save(write: suspend () -> Unit) {
            viewModelScope.launch {
                try {
                    write()
                } catch (ignored: IOException) {
                } catch (ignored: SQLException) {
                }
            }
        }

        private companion object {
            /**
             * The change that shows other rows in this tab for [intent]; null when it shows none. A second tap that
             * lands before the list recomposes still holds a row of the old folder, which [rowOf] drops: else it would
             * open <new folder>/<old name>.
             */
            private fun TabState.movedBy(intent: PaneIntent): PaneResult? =
                when (intent) {
                    is PaneIntent.OpenEntry -> {
                        rowOf(intent.entry, intent.from)?.openedByTap(intent.leaving)
                    }

                    is PaneIntent.Act -> {
                        val row = actionTarget(intent)?.items?.singleOrNull()
                        when (intent.action) {
                            SelectionAction.ShowInFolder -> {
                                row?.let { PaneResult.Opened(it.folder, intent.leaving, reveal = it.entry.name) }
                            }

                            SelectionAction.LookInside -> {
                                row?.openedInside(intent.leaving)
                            }

                            else -> {
                                null
                            }
                        }
                    }

                    is PaneIntent.OpenCrumb -> {
                        openedByCrumb(intent)
                    }

                    PaneIntent.Back -> {
                        PaneResult.WentBack.takeIf { canGoBack }
                    }

                    else -> {
                        null
                    }
                }

            /** The saved shell and panes when Android restored them, else both panes on the home folder. */
            private fun initialState(
                savedState: SavedStateHandle,
                getHomeFolder: GetHomeFolderUseCase,
            ): BrowserUiState {
                val saved = SavedPanes.restore(savedState[SavedPanes.KEY])
                val home by lazy { getHomeFolder() }
                val panes = PaneId.entries.associateWith { saved[it] ?: PaneState.on(home) }
                return BrowserUiState(shell = SavedShell.restore(savedState[SavedShell.KEY]), panes = panes)
            }
        }
    }
