package io.github.ctorres345.hemisphere.feature.browser.pane

import io.github.ctorres345.hemisphere.core.domain.files.ObserveFolderCountsUseCase
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.selection.isLocked
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/** Counts the items of the folders among each pane's visible rows. */
internal class PaneCounts(
    private val observeFolderCounts: ObserveFolderCountsUseCase,
    private val state: () -> BrowserUiState,
    private val emit: (PaneId, PaneResult) -> Unit,
) : FolderFollower {
    private val shown = PaneId.entries.associateWith { MutableStateFlow(Shown()) }

    /** The folder rows on screen in [pane] changed. One Android keeps private is not counted. */
    fun onFoldersShown(
        pane: PaneId,
        intent: PaneIntent.FoldersShown,
    ) {
        val tab = state().panes[pane]?.tab ?: return
        val folders =
            intent.folders
                .filterNot(tab::isLocked)
                .map { intent.from.child(it.name, it.ref) }
        shown.getValue(pane).value = Shown(intent.from, folders)
    }

    /** Counts what [pane] shows of [folder], and again as it changes or on [resumed]. */
    override suspend fun follow(
        pane: PaneId,
        folder: FsPath,
        resumed: Flow<Unit>,
    ) {
        observeFolderCounts(shown.getValue(pane).filter { it.from == folder }.map { it.folders }, resumed)
            .collect { emit(pane, PaneResult.Counted(folder, it.folder.key, it.items)) }
    }

    private data class Shown(
        val from: FsPath? = null,
        val folders: List<FsPath> = emptyList(),
    )
}
