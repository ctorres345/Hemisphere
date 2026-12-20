package io.github.ctorres345.hemisphere.feature.browser.selection

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserResult
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.reduce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A folder Android keeps private opens, but is never selected; trying to says why (design-system §13). */
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class SelectionLockedTest : BrowserViewModelFixture() {
    @get:Rule
    val compose = createComposeRule()

    private val android = home.child("Android")
    private val cache = folder("cache")
    private val data = folder("data")
    private val media = folder("media")
    private val obb = folder("obb")
    private val notes = file("notes.txt")
    private val lock = FolderLock(lockedChildren = setOf("data", "obb"))

    private fun state(
        entries: List<Entry> = listOf(cache, data, media, obb, notes),
        lock: FolderLock = this.lock,
    ): BrowserUiState {
        val tab =
            TabState(backStack = listOf(home, android), listing = Listing(entries, complete = true), lock = lock)
        return BrowserUiState(panes = mapOf(PaneId.Left to PaneState(listOf(tab))))
    }

    private val BrowserUiState.tab: TabState get() = panes.getValue(PaneId.Left).tab

    private val BrowserUiState.selected: Set<String>
        get() =
            tab.listing.entries
                .filter { tab.keyOf(it) in tab.selection }
                .map { it.name }
                .toSet()

    private fun BrowserUiState.send(result: PaneResult) = reduce(this, BrowserResult.Pane(PaneId.Left, result))

    private fun BrowserUiState.longPress(entry: Entry) =
        send(PaneResult.Selection(SelectionResult.LongPressed(tab.keyOf(entry))))

    private fun BrowserUiState.tap(entry: Entry) = send(PaneResult.Selection(SelectionResult.Toggled(tab.keyOf(entry))))

    private fun BrowserUiState.selectAll() = send(PaneResult.Selection(SelectionResult.SelectedAll))

    @Test
    fun `a long-press on a locked row selects nothing and says why`() {
        val next = state().longPress(data)

        assertEquals(emptySet<String>(), next.selected)
        assertNull(next.tab.selectionAnchor)
        assertEquals(BrowserMessage.Kind.FolderIsPrivate, next.message?.kind)
    }

    @Test
    fun `while selecting, a tap or a long-press on a locked row changes nothing and says why`() {
        val selecting = state().longPress(media)
        assertNull(selecting.message)

        listOf(selecting.tap(data), selecting.longPress(obb)).forEach { next ->
            assertEquals(selecting.tab, next.tab)
            assertEquals(BrowserMessage.Kind.FolderIsPrivate, next.message?.kind)
        }
    }

    @Test
    fun `a range leaves out the locked rows inside it and says why, either way`() {
        val down = state().longPress(cache).longPress(notes)
        val up = state().longPress(notes).longPress(cache)

        listOf(down, up).forEach { next ->
            assertEquals(setOf("cache", "media", "notes.txt"), next.selected)
            assertEquals(3, next.tab.selectionSummary().count)
            assertEquals(BrowserMessage.Kind.FolderIsPrivate, next.message?.kind)
        }
    }

    @Test
    fun `a range with no locked row in it has no message`() {
        val next = state(listOf(cache, media, data)).longPress(cache).longPress(media)

        assertEquals(setOf("cache", "media"), next.selected)
        assertNull(next.message)
    }

    @Test
    fun `select all leaves the locked rows out without a message`() {
        val some = state().selectAll()
        val none = state(listOf(data, obb)).selectAll()

        assertEquals(setOf("cache", "media", "notes.txt"), some.selected)
        assertEquals(emptySet<String>(), none.selected)
        assertNull(some.message)
        assertNull(none.message)
    }

    @Test
    fun `only a folder is locked, whatever the case of its name`() {
        val file = file("obb")
        val next = state(listOf(folder("DATA"), file)).longPress(file).tap(folder("DATA"))

        assertEquals(setOf("obb"), next.selected)
        assertEquals(BrowserMessage.Kind.FolderIsPrivate, next.message?.kind)
    }

    @Test
    fun `a selected row that a refresh finds locked leaves the selection`() {
        val selecting = state(lock = FolderLock.NONE).longPress(media).tap(data)
        assertEquals(setOf("data", "media"), selecting.selected)

        val next = selecting.send(PaneResult.ListingStarted(android, lock))

        assertEquals(setOf("media"), next.selected)
        assertNull(next.tab.selectionAnchor)
    }

    @Test
    fun `a selected file that a refresh finds replaced by a locked folder leaves the selection`() {
        val file = file("data")
        val selecting = state(listOf(file, media)).longPress(media).tap(file)
        assertEquals(setOf("data", "media"), selecting.selected)

        val refreshed = Listing(listOf(data, media), complete = true)
        val next = selecting.send(PaneResult.ListingChanged(android, refreshed))

        assertEquals(setOf("media"), next.selected)
    }

    @Test
    fun `a message does not show again after the user leaves the screen and comes back`() {
        var state by mutableStateOf(state().longPress(data))
        var onScreen by mutableStateOf(true)
        compose.setContent {
            HemisphereTheme {
                if (onScreen) {
                    BrowserScreen(
                        state = state,
                        onIntent = {
                            if (it is BrowserIntent.MessageShown) {
                                state =
                                    reduce(state, BrowserResult.MessageCleared(it.id))
                            }
                        },
                    )
                }
            }
        }
        compose.onNodeWithText("Android keeps this folder private").assertIsDisplayed()

        onScreen = false
        compose.waitForIdle()
        onScreen = true

        compose.onNodeWithText("Android keeps this folder private").assertDoesNotExist()
    }

    @Test
    fun `a repeated message gets a new id, and only the one shown is cleared`() {
        val first = state().longPress(data)
        val second = first.longPress(data)
        val shown = first.message!!.id

        assertTrue(second.message!!.id > shown)
        assertEquals(second.message, reduce(second, BrowserResult.MessageCleared(shown)).message)
        val cleared = reduce(second, BrowserResult.MessageCleared(second.message!!.id))
        assertNull(cleared.message)
        assertTrue(cleared.longPress(data).message!!.id > second.message!!.id)
    }

    @Test
    fun `on screen, a long-press shows the snackbar for its time and a tap still opens the folder`() {
        provider.addFolder(home, folder("Android"))
        provider.addFolder(android, data, media)
        val viewModel = viewModel()
        viewModel.open("Android")
        compose.setContent {
            HemisphereTheme {
                val state by viewModel.state.collectAsState()
                BrowserScreen(state = state, onIntent = viewModel::onIntent)
            }
        }

        compose.onNode(hasText("data") and hasClickAction()).performTouchInput { longClick() }

        compose.onNodeWithText("Android keeps this folder private").assertIsDisplayed()
        compose.runOnIdle { assertTrue(viewModel.tab.selection.isEmpty()) }

        compose.mainClock.advanceTimeBy(SNACKBAR_MILLIS)
        compose.onNodeWithText("Android keeps this folder private").assertDoesNotExist()
        compose.runOnIdle { assertNull(viewModel.state.value.message) }

        compose.onNode(hasText("data") and hasClickAction()).performClick()
        compose.onNodeWithText("Only the app that owns it can open it.").assertIsDisplayed()
    }

    private companion object {
        /** Longer than `SnackbarDuration.Short` (4 s) and its fade. */
        const val SNACKBAR_MILLIS = 6_000L
    }
}
