package io.github.ctorres345.hemisphere.feature.browser.tabs

import android.annotation.SuppressLint
import androidx.lifecycle.SavedStateHandle
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.BACK_STACK_LIMIT
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.SavedPanes
import io.github.ctorres345.hemisphere.feature.browser.pane.deepStack
import io.github.ctorres345.hemisphere.feature.browser.pane.tabWithAnchors
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The tabs after Android closed the app in the background. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TabSavedStateTest : BrowserViewModelFixture() {
    @SuppressLint("RestrictedApi")
    private fun SavedStateHandle.afterProcessDeath(): SavedStateHandle =
        SavedStateHandle.createHandle(savedStateProvider().saveState(), null)

    @Test
    fun `the tabs come back, with the one that was shown`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, folder("Music"))
            provider.addFolder(music, file("song.mp3"))
            val handle = SavedStateHandle()
            val before = viewModel(savedState = handle)
            repeat(2) { before.send(PaneIntent.Tab(TabIntent.New)) }
            before.send(PaneIntent.Tab(TabIntent.Close(before.tab.id - 1)))
            before.open("Music")
            before.send(PaneIntent.Tab(TabIntent.New))
            before.send(PaneIntent.Tab(TabIntent.Step(forward = false)))
            val left =
                before.state.value.panes
                    .getValue(PaneId.Left)

            val after = viewModel(savedState = handle.afterProcessDeath())
            val restored =
                after.state.value.panes
                    .getValue(PaneId.Left)

            assertEquals(listOf(home, music, home), restored.tabs.map { it.folder })
            assertEquals(left.tabs.map { it.id to it.backStack }, restored.tabs.map { it.id to it.backStack })
            assertEquals(1, restored.activeTab)
            assertEquals(
                listOf("song.mp3"),
                after.tab.listing.entries
                    .map { it.name },
            )
        }

    /** [BACK_STACK_LIMIT] folders, each in the one before, on a path as long as Android allows. */
    private fun fullStack(start: Char): List<FsPath> =
        (1 until BACK_STACK_LIMIT).runningFold(home) { below, level -> below.child("$start$level-".padEnd(80, 'x')) }

    @Test
    fun `eight full tabs in each pane stay under the limit, and every tab keeps its folder`() {
        val panes =
            PaneId.entries.associateWith {
                val tabs =
                    List(MAX_TABS) { index -> tabWithAnchors(fullStack('a' + index)).copy(id = index) }
                PaneState(tabs, activeTab = MAX_TABS - 1)
            }
        assertTrue(SavedPanes.encodedSize(panes) > SavedPanes.BUDGET_BYTES)

        val saved = SavedPanes.save(panes)

        assertTrue(SavedPanes.encodedSize(SavedPanes.trimmed(panes)) <= SavedPanes.BUDGET_BYTES)
        val restored = SavedPanes.restore(saved)
        panes.forEach { (id, pane) ->
            assertEquals(pane.tabs.map { it.folder.key }, restored.getValue(id).tabs.map { it.folder.key })
            assertEquals(MAX_TABS - 1, restored.getValue(id).activeTab)
        }
    }

    @Test
    fun `when the open folders alone are too much, the tabs that show are kept`() {
        val panes =
            PaneId.entries.associateWith {
                PaneState(
                    List(MAX_TABS) { index -> tabWithAnchors(deepStack('a' + index)).copy(id = index) },
                    activeTab = 3,
                )
            }

        val restored = SavedPanes.restore(SavedPanes.save(panes))

        panes.forEach { (id, pane) ->
            assertEquals(
                pane.tab.folder.key,
                restored
                    .getValue(id)
                    .tab.folder.key,
            )
            assertTrue(restored.getValue(id).tabs.size in 2 until MAX_TABS)
        }
    }
}
