package io.github.ctorres345.hemisphere.feature.browser

import android.database.SQLException
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ctorres345.hemisphere.core.domain.files.CopyEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.CreateEntryUseCase
import io.github.ctorres345.hemisphere.core.domain.files.DeleteEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ExtractArchiveUseCase
import io.github.ctorres345.hemisphere.core.domain.files.GetFolderLockUseCase
import io.github.ctorres345.hemisphere.core.domain.files.GetHomeFolderUseCase
import io.github.ctorres345.hemisphere.core.domain.files.MoveEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveFolderCountsUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveFolderUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObservePlacesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveVolumesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.RenameEntryUseCase
import io.github.ctorres345.hemisphere.core.domain.files.RequestVolumeGrantUseCase
import io.github.ctorres345.hemisphere.core.domain.files.SetFolderSortUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.HasActiveJobsUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.UndoLastUseCase
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.domain.settings.SetLayoutPinUseCase
import io.github.ctorres345.hemisphere.core.domain.settings.SetShowHiddenFilesUseCase
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.layoutFor
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.core.mvi.MviViewModel
import io.github.ctorres345.hemisphere.feature.browser.breadcrumbs.openedByCrumb
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardActions
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardSender
import io.github.ctorres345.hemisphere.feature.browser.clipboard.clipboardFor
import io.github.ctorres345.hemisphere.feature.browser.delete.DeleteActions
import io.github.ctorres345.hemisphere.feature.browser.delete.deleteRequestFor
import io.github.ctorres345.hemisphere.feature.browser.extract.ExtractActions
import io.github.ctorres345.hemisphere.feature.browser.extract.extractionFor
import io.github.ctorres345.hemisphere.feature.browser.layout.BrowserWindow
import io.github.ctorres345.hemisphere.feature.browser.layout.SavedShell
import io.github.ctorres345.hemisphere.feature.browser.open.OpenFileResult
import io.github.ctorres345.hemisphere.feature.browser.open.fileToOpen
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneCounts
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneListings
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.SavedPanes
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.rename.NameDialogs
import io.github.ctorres345.hemisphere.feature.browser.rename.nameDialogFor
import io.github.ctorres345.hemisphere.feature.browser.selection.selectionResultFor
import io.github.ctorres345.hemisphere.feature.browser.share.ShareResult
import io.github.ctorres345.hemisphere.feature.browser.share.filesToShare
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.launchIn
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
        getHomeFolder: GetHomeFolderUseCase,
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
        observeFolder: ObserveFolderUseCase,
        observeFolderCounts: ObserveFolderCountsUseCase,
        getFolderLock: GetFolderLockUseCase,
        private val setLayoutPin: SetLayoutPinUseCase,
        private val requestVolumeGrant: RequestVolumeGrantUseCase,
        private val setFolderSort: SetFolderSortUseCase,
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
        private val listings =
            PaneListings(
                scope = viewModelScope,
                observeFolder = observeFolder,
                counts = counts,
                getFolderLock = getFolderLock,
                state = { state.value },
                emit = { pane, result -> emit(BrowserResult.Pane(pane, result)) },
            )
        private var window: BrowserWindow? = null
        private var settings: Settings? = null

        private val nameDialogs =
            NameDialogs(
                scope = viewModelScope,
                renameEntry = renameEntry,
                createEntry = createEntry,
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

        private val freeSpaceRefreshes =
            MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

        init {
            savedState.setSavedStateProvider(SavedPanes.KEY) { SavedPanes.save(state.value.panes) }
            savedState.setSavedStateProvider(SavedShell.KEY) { SavedShell.save(state.value.shell) }
            state.value.shownPanes.forEach(listings::list)
            observePlaces(freeSpaceRefreshes)
                .onEach { applyPlaces(BrowserResult.PlacesChanged(it.places, getHomeFolder(), it.settled)) }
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

        @Suppress("CyclomaticComplexMethod") // One branch per intent, each a single call.
        override fun onIntent(intent: BrowserIntent) {
            when (intent) {
                is BrowserIntent.Pane -> {
                    when (val inPane = intent.intent) {
                        is PaneIntent.FoldersShown -> counts.onFoldersShown(intent.pane, inPane)
                        else -> onPaneIntent(intent.pane, inPane)
                    }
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
                    freeSpaceRefreshes.tryEmit(Unit)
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

                is BrowserIntent.FileOpened -> {
                    emit(BrowserResult.OpenFile(OpenFileResult.Ended(intent.id, intent.problem)))
                }

                is BrowserIntent.FilesShared -> {
                    emit(BrowserResult.Share(ShareResult.Ended(intent.id, intent.problem)))
                }

                BrowserIntent.PathCopied -> {
                    emit(BrowserResult.PathCopied)
                }

                is BrowserIntent.MessageShown -> {
                    emit(BrowserResult.MessageCleared(intent.id))
                }

                BrowserIntent.Started -> {
                    if (listings.onStarted()) freeSpaceRefreshes.tryEmit(Unit)
                }

                BrowserIntent.Stopped -> {
                    listings.onStopped()
                }

                BrowserIntent.Resumed -> {
                    if (listings.onResumed()) freeSpaceRefreshes.tryEmit(Unit)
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

        /** Opens a place's root in the active pane. Does nothing for a volume removed since, or already open there. */
        private fun openPlace(intent: BrowserIntent.OpenPlace) {
            val current = state.value
            val place = current.places.firstOrNull { it.volume.id == intent.volume }
            if (place == null || !place.volume.access.browsable) return
            val root = place.volume.root()
            val pane = current.shell.activePane
            if (current.panes[pane]?.tab?.folder == root) return
            emit(BrowserResult.Pane(pane, PaneResult.Opened(root, intent.leaving)))
            listings.list(pane)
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
            val tab = state.value.panes[pane]?.tab ?: return
            val selection = tab.selectionResultFor(intent)
            val moved = if (selection == null) tab.movedBy(intent) else null
            val naming = tab.nameDialogFor(pane, intent)
            val file = tab.fileToOpen(pane, intent)
            val shared = tab.filesToShare(pane, intent)
            val choice = tab.choiceFor(intent)
            when {
                selection != null -> {
                    emit(BrowserResult.Pane(pane, PaneResult.Selection(selection)))
                }

                moved != null -> {
                    emit(BrowserResult.Pane(pane, moved))
                    listings.list(pane)
                }

                naming != null -> {
                    nameDialogs.open(naming)
                }

                startsJob(pane, tab, intent) -> {}

                file != null -> {
                    emit(BrowserResult.OpenFile(OpenFileResult.Asked(file, hasActiveJobs())))
                }

                shared != null -> {
                    emit(BrowserResult.Share(ShareResult.Asked(shared)))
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

        /** Starts the copy, move, delete or extraction [intent] asks for, and says whether it asked for one. */
        private fun startsJob(
            pane: PaneId,
            tab: TabState,
            intent: PaneIntent,
        ): Boolean {
            val chosen = tab.clipboardFor(intent)
            val delete = tab.deleteRequestFor(pane, intent)
            val extraction = tab.extractionFor(pane, intent)
            chosen?.let { clipboard.start(pane, it) }
            delete?.let(deletes::start)
            extraction?.let(extractions::start)
            return chosen != null || delete != null || extraction != null
        }

        /** What [intent] saves about how folders are shown; null when it saves nothing. The listings follow it. */
        private fun TabState.choiceFor(intent: PaneIntent): (suspend () -> Unit)? =
            when {
                intent is PaneIntent.Sort && intent.from == folder -> {
                    { setFolderSort(intent.from, intent.sort) }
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
            /** The change that opens another folder in this tab for [intent]; null when it opens none. */
            private fun TabState.movedBy(intent: PaneIntent): PaneResult? =
                when (intent) {
                    is PaneIntent.OpenEntry -> {
                        PaneResult
                            .Opened(folder.child(intent.entry.name, intent.entry.ref), intent.leaving)
                            .takeIf { opensFolder(intent) }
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

            /**
             * True for a folder row of the open folder's listing. A second tap that lands before the list recomposes
             * still holds the old folder's entry, and would open <new folder>/<old name>. Comparing the
             * folder, not the entry, also holds when a child has the same name and metadata (a/a).
             */
            private fun TabState.opensFolder(intent: PaneIntent.OpenEntry): Boolean =
                intent.entry.kind == Entry.Kind.Folder && intent.from == folder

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
