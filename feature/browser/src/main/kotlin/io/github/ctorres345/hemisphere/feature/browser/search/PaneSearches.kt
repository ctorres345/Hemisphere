package io.github.ctorres345.hemisphere.feature.browser.search

import io.github.ctorres345.hemisphere.core.domain.files.NameQuery
import io.github.ctorres345.hemisphere.core.domain.files.SearchFilesUseCase
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.feature.browser.pane.FolderFollower
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Runs the search of each pane. What a pane searches for is in its tab, so this only learns that it changed. */
internal class PaneSearches(
    private val searchFiles: SearchFilesUseCase,
    private val tab: (PaneId) -> TabState?,
    private val emit: (PaneId, SearchResult) -> Unit,
) : FolderFollower {
    private enum class Change { Returned, Asked, Typed }

    private val changes =
        PaneId.entries.associateWith {
            MutableSharedFlow<Change>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        }

    fun onIntent(
        pane: PaneId,
        intent: SearchIntent,
    ) {
        val tab = tab(pane) ?: return
        when (intent) {
            is SearchIntent.Open -> {
                if (intent.from == tab.folder && !tab.lock.locked) emit(pane, SearchResult.Opened(intent.leaving))
            }

            is SearchIntent.Type -> {
                emit(pane, SearchResult.Typed(intent.text))
                val searches = tab.search?.query?.findsAs(NameQuery(intent.text)) == true
                if (!searches) changes.getValue(pane).tryEmit(Change.Typed)
            }

            is SearchIntent.Widen -> {
                emit(pane, SearchResult.Widened(intent.everywhere))
                changes.getValue(pane).tryEmit(Change.Asked)
            }
        }
    }

    /** Stops the search of [pane] and shows its folder's own rows again, which was read all along. */
    fun close(pane: PaneId) {
        emit(pane, SearchResult.Closed)
        changes.getValue(pane).tryEmit(Change.Asked)
    }

    /**
     * Searches [folder], open in [pane], each time the user asks for something else. The search before stops at
     * once; the next one waits until the user has not typed for [TYPING_PAUSE]. It runs on while the screen shows, so
     * [resumed] needs no answer.
     */
    override suspend fun follow(
        pane: PaneId,
        folder: FsPath,
        resumed: Flow<Unit>,
    ) {
        changes.getValue(pane).onStart { emit(Change.Returned) }.collectLatest { change ->
            val search = tab(pane)?.search
            if (search == null || search.query.isBlank) return@collectLatest
            if (change == Change.Typed) delay(TYPING_PAUSE)
            if (change == Change.Returned) emit(pane, SearchResult.Started)
            searchFiles(search.query, within = folder.takeUnless { search.everywhere }).collect {
                emit(pane, SearchResult.Found(folder, search, it))
                delay(SHOW_EVERY)
            }
        }
    }

    companion object {
        /** How long the user must stop typing before a search starts, so that a quick word is one search. */
        val TYPING_PAUSE: Duration = 200.milliseconds

        /** The results on screen change at most this often. */
        val SHOW_EVERY: Duration = 100.milliseconds
    }
}
