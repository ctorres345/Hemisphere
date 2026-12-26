package io.github.ctorres345.hemisphere.feature.browser.pane

import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.domain.files.GetFolderLockUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveFolderUseCase
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.tabs.TabResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Does something for the open folder of a pane for as long as the pane shows it. */
internal fun interface FolderFollower {
    /** Follows [folder], open in [pane], until cancelled. [resumed] tells each time the screen shows again. */
    suspend fun follow(
        pane: PaneId,
        folder: FsPath,
        resumed: Flow<Unit>,
    )
}

/**
 * Reads the open folder of each pane on screen, has [followers] do their work for it, and keeps all of it up to date
 * while the screen shows.
 *
 * [STOP_GRACE] after the screen stops, every folder stops being watched, so a camera or a download that
 * writes into one costs no battery with nobody looking. The next start reads each shown folder once,
 * changed or not, as nothing could signal a change meanwhile. A rotation or a quick app switch is
 * shorter than that and reads nothing.
 *
 * A listing can send its pane to another folder, as when the archive it looks into is gone: that one is then read.
 */
internal class PaneListings(
    private val scope: CoroutineScope,
    private val observeFolder: ObserveFolderUseCase,
    private val followers: List<FolderFollower>,
    private val getFolderLock: GetFolderLockUseCase,
    private val state: () -> BrowserUiState,
    private val emit: (PaneId, PaneResult) -> Unit,
) {
    private val running = mutableMapOf<PaneId, Job>()

    /** False from [STOP_GRACE] after the screen stopped until it starts again. */
    private var collecting = true
    private var stopping: Job? = null

    private val resumes =
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var openingResumeSeen = false

    /**
     * Lists the pane's open folder. The old folder's collector is cancelled first, so it never wins. With
     * the screen in the background nothing is read: the next start lists the pane.
     */
    fun list(pane: PaneId) = list(pane, keepRows = false)

    /**
     * Opens, shows or closes a tab. Only the tab shown is read: the one before is no longer watched, and rows the
     * new one still has stay on screen until it is read again.
     */
    fun changeTabs(
        pane: PaneId,
        result: TabResult,
    ) {
        val shown = { state().panes[pane]?.run { tab.id } }
        val before = shown()
        emit(pane, PaneResult.Tab(result))
        if (shown() != before) list(pane, keepRows = true)
    }

    /** Stops listing a pane that hides. */
    fun cancel(pane: PaneId) {
        running.remove(pane)?.cancel()
    }

    /** The screen shows. Reads the shown folders again if they were no longer watched; true when it did. */
    fun onStarted(): Boolean {
        stopping?.cancel()
        if (collecting) return false
        collecting = true
        openingResumeSeen = false
        state().shownPanes.forEach { list(it, keepRows = true) }
        return true
    }

    /** The screen hides. */
    fun onStopped() {
        stopping?.cancel()
        stopping =
            scope.launch {
                delay(STOP_GRACE)
                collecting = false
                running.values.forEach { it.cancel() }
                running.clear()
            }
    }

    /**
     * The screen has the focus again. Folders that cannot be watched are read again, except on the resume
     * right after the opening or a start read them; false then.
     */
    fun onResumed(): Boolean {
        val cameBack = openingResumeSeen
        openingResumeSeen = true
        if (cameBack) resumes.tryEmit(Unit)
        return cameBack
    }

    private fun list(
        pane: PaneId,
        keepRows: Boolean,
    ) {
        cancel(pane)
        val tab = state().panes[pane]?.tab
        if (tab == null || !collecting) return
        running[pane] = scope.launch { listFolder(pane, tab.folder, keepRows) }
    }

    /**
     * Reads the folder's lock first; a locked folder is never listed. With [keepRows], rows already on
     * screen stay as they are until the whole folder is read, so a long list does not shrink and regrow.
     */
    private suspend fun listFolder(
        pane: PaneId,
        folder: FsPath,
        keepRows: Boolean,
    ) {
        val lock = getFolderLock(folder)
        val quiet = keepRows && state().panes[pane]?.tab?.showsRowsUnder(lock) == true
        if (!quiet) emit(pane, PaneResult.ListingStarted(folder, lock))
        if (lock.locked) return
        coroutineScope {
            followers.forEach { launch { it.follow(pane, folder, resumes) } }
            readFolder(pane, folder, quiet)
        }
    }

    private suspend fun readFolder(
        pane: PaneId,
        folder: FsPath,
        quiet: Boolean,
    ) {
        observeFolder(folder, resumes)
            .dropWhile { quiet && !it.complete }
            .collect {
                emit(pane, PaneResult.ListingChanged(folder, it))
                if (state().panes[pane]?.tab?.folder != folder) list(pane)
            }
    }

    /** The folder was listed, at least in part, and Android keeps the same part of it private. */
    private fun TabState.showsRowsUnder(lock: FolderLock): Boolean =
        this.lock == lock && (listing.complete || listing.entries.isNotEmpty())

    companion object {
        /** How long the folders stay watched after the screen stops. */
        val STOP_GRACE: Duration = 5.seconds
    }
}
