package io.github.ctorres345.hemisphere.feature.browser.delete

import io.github.ctorres345.hemisphere.core.domain.files.DeleteEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.UndoLastUseCase
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashSupport
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.locatedIn
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.coroutines.CoroutineContext

/** The order of the results, on a dispatcher that runs nested resumes at once, as `Dispatchers.Main.immediate` does. */
class DeleteOrderTest : BrowserViewModelFixture() {
    private class MainThread : CoroutineDispatcher() {
        private val waiting = ArrayDeque<Runnable>()
        private var running = false

        override fun isDispatchNeeded(context: CoroutineContext) = !running

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            waiting += block
        }

        fun post(block: () -> Unit) {
            waiting += Runnable(block)
            runAll()
        }

        fun runAll() {
            running = true
            while (waiting.isNotEmpty()) waiting.removeFirst().run()
            running = false
        }
    }

    @Test
    fun `Trash opened during a delete is told after the delete`() {
        val a = file("a.txt", size = 1)
        provider.addFolder(home, a)
        val mainThread = MainThread()
        val results = mutableListOf<DeleteResult>()
        val state = BrowserUiState(panes = mapOf(PaneId.Left to PaneState.on(home)))
        val actions =
            DeleteActions(
                scope = CoroutineScope(mainThread),
                deleteEntries = DeleteEntriesUseCase(jobs, volumes, TrashSupport(volumes)),
                undoLast = UndoLastUseCase(jobs),
                state = { state },
                emit = { results += it },
            )
        val what = Deletion(PaneId.Left, home, listOf(a).locatedIn(home))
        val lookup = provider.stallNext(FsCall.CreateDirectory)
        mainThread.post { actions.start(DeleteRequest(what, forever = false)) }
        mainThread.post { actions.onIntent(DeleteIntent.OpenTrash) }
        assertEquals(emptyList<DeleteResult>(), results)

        lookup.release()
        mainThread.runAll()

        assertEquals(listOf(DeleteResult.Trashed(what, JobId(1)), DeleteResult.TrashOpened), results)
    }
}
