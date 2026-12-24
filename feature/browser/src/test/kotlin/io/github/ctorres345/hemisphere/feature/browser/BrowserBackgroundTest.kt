package io.github.ctorres345.hemisphere.feature.browser

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Browser watches its folders only while its screen shows. One row per batch, so a listing that is
 * not whole yet would show.
 */
@OptIn(ExperimentalCoroutinesApi::class) // advanceTimeBy, advanceUntilIdle, runCurrent
class BrowserBackgroundTest : BrowserViewModelFixture(InMemoryProvider(batchSize = 1)) {
    @Test
    fun `the folder is watched until 5 s after the screen stops, and again once it starts`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a"))
            val viewModel = opened()
            assertEquals(1, provider.openWatchers)

            viewModel.onIntent(BrowserIntent.Stopped)
            advanceTimeBy(GRACE_MS)
            assertEquals(1, provider.openWatchers)
            runCurrent()
            assertEquals(0, provider.openWatchers)

            viewModel.onIntent(BrowserIntent.Started)
            runCurrent()
            assertEquals(1, provider.openWatchers)
        }

    @Test
    fun `a stop shorter than 5 s reads nothing and keeps the watch`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a"))
            val viewModel = opened()
            val calls = provider.listCalls

            repeat(2) {
                viewModel.onIntent(BrowserIntent.Stopped)
                advanceTimeBy(GRACE_MS - 1)
                viewModel.show()
            }
            advanceUntilIdle()

            assertEquals(calls, provider.listCalls)
            assertEquals(1, provider.openWatchers)
        }

    @Test
    fun `a change made in the background shows on return, in one whole listing`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, folder("Music"))
            provider.addFolder(music, file("a"), file("b"), file("c"))
            val viewModel = opened()
            val anchor = ScrollAnchor(focusedRow = "Music", firstVisibleRow = "Music")
            viewModel.send(PaneIntent.OpenEntry(folder("Music"), from = home, leaving = anchor))
            viewModel.send(PaneIntent.LongPress(file("b"), from = music))
            advanceUntilIdle()
            val before = viewModel.tab
            assertEquals(1, before.selection.size)

            inBackground(viewModel) { provider.putFile(music.child("d"), byteArrayOf()) }
            assertEquals(before, viewModel.tab)
            val calls = provider.listCalls
            val seen = statesDuring(viewModel) { viewModel.show() }

            assertEquals(calls + 1, provider.listCalls)
            assertEquals(listOf("a", "b", "c", "d"), viewModel.tab.names())
            assertTrue(
                seen.all {
                    it.activePane!!
                        .tab.listing.complete
                },
            )
            assertEquals(before.copy(listing = viewModel.tab.listing), viewModel.tab)
        }

    @Test
    fun `a folder half read when the screen left keeps its rows until it is read whole`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a"), file("b"))
            val viewModel = opened()
            viewModel.onIntent(BrowserIntent.Stopped)
            val slowRead = provider.stallNext(FsCall.List)
            viewModel.send(PaneIntent.Retry)
            assertFalse(viewModel.tab.listing.complete)
            advanceTimeBy(GRACE_MS + 1)
            slowRead.release()

            val seen = statesDuring(viewModel) { viewModel.show() }

            assertTrue(seen.all { it.activePane!!.tab.names() == listOf("a", "b") })
            assertTrue(viewModel.tab.listing.complete)
        }

    @Test
    fun `without watch, coming back reads the folder once, and a later resume reads it again`() =
        runTest(main.dispatcher) {
            provider.capabilities = provider.capabilities.copy(watch = false)
            provider.addFolder(home, file("a"))
            val viewModel = opened()
            inBackground(viewModel) {}
            val calls = provider.listCalls

            viewModel.show()
            advanceUntilIdle()
            assertEquals(calls + 1, provider.listCalls)

            viewModel.onIntent(BrowserIntent.Resumed)
            advanceUntilIdle()
            assertEquals(calls + 2, provider.listCalls)
        }

    @Test
    fun `a layout change in the background watches nothing, and the new pane is listed on return`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a"))
            val viewModel = opened()
            inBackground(viewModel) {
                val calls = provider.listCalls
                viewModel.onIntent(BrowserIntent.WindowChanged(handheld))
                advanceUntilIdle()
                assertEquals(listOf(PaneId.Left, PaneId.Right), viewModel.state.value.shownPanes)
                assertEquals(0, provider.openWatchers)
                assertEquals(calls, provider.listCalls)
            }

            viewModel.onIntent(BrowserIntent.Started)
            advanceUntilIdle()

            assertEquals(2, provider.openWatchers)
            val right =
                viewModel.state.value.panes
                    .getValue(PaneId.Right)
                    .tab
            assertEquals(listOf("a"), right.names())
            assertTrue(right.listing.complete)
        }

    @Test
    fun `coming back reads the free space again`() =
        runTest(main.dispatcher) {
            provider.setCapacity(FakeVolumeRepository.TEST_VOLUME, 100)
            val viewModel = opened()
            inBackground(viewModel) { provider.setCapacity(FakeVolumeRepository.TEST_VOLUME, 60) }

            viewModel.show()
            advanceUntilIdle()

            assertEquals(
                60L,
                viewModel.state.value.places
                    .first()
                    .freeBytes,
            )
        }

    private fun TestScope.opened(): BrowserViewModel =
        viewModel().also {
            it.show()
            advanceUntilIdle()
        }

    private fun BrowserViewModel.show() {
        onIntent(BrowserIntent.Started)
        onIntent(BrowserIntent.Resumed)
    }

    private fun TestScope.statesDuring(
        viewModel: BrowserViewModel,
        action: () -> Unit,
    ): List<BrowserUiState> {
        val seen = mutableListOf<BrowserUiState>()
        val collector = launch { viewModel.state.toList(seen) }
        action()
        advanceUntilIdle()
        collector.cancel()
        return seen
    }

    private fun TestScope.inBackground(
        viewModel: BrowserViewModel,
        change: () -> Unit,
    ) {
        viewModel.onIntent(BrowserIntent.Stopped)
        advanceTimeBy(GRACE_MS + 1)
        assertEquals(0, provider.openWatchers)
        change()
        advanceUntilIdle()
    }

    private fun TabState.names() = listing.entries.map { it.name }

    private companion object {
        const val GRACE_MS = 5_000L
    }
}
