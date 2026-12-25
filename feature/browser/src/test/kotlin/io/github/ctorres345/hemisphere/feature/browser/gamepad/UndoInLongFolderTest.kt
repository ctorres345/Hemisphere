package io.github.ctorres345.hemisphere.feature.browser.gamepad

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** HEM-122: in a folder longer than the screen, the message covers no focused row and Undo is in reach. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class UndoInLongFolderTest : GamepadScreenFixture() {
    private val names = Array(60) { "f%02d.txt".format(it) }
    private val undo = hasText("Undo") and hasClickAction()

    @Test
    fun `in Dual, Down from the last row reaches Undo, and Up goes back to the list`() =
        PaneId.entries.forEach { reachesUndo(it) }

    @Test
    fun `in Single, Down from the last row reaches Undo, and Up goes back to the list`() {
        showLongFolder()
        press(KeyEvent.KEYCODE_BUTTON_SELECT)
        deleteLastRow(PaneId.Left)
        assertUndoInReach(PaneId.Left)
    }

    @Test
    fun `when the message goes while Undo has the focus, a row of the list takes it`() {
        showLongFolder()
        deleteLastRow(PaneId.Right)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(undo).assertIsFocused()

        compose.mainClock.advanceTimeBy(MESSAGE_GONE)
        settle()

        compose.onNode(undo).assertDoesNotExist()
        assertEquals(PaneId.Right, viewModel.state.value.shell.activePane)
        compose.onNode(isFocused() and hasClickAction() and isFile).assertExists()
    }

    private fun reachesUndo(pane: PaneId) {
        if (pane == PaneId.Left) showLongFolder()
        deleteLastRow(pane)
        assertUndoInReach(pane)
        compose.mainClock.advanceTimeBy(MESSAGE_GONE)
        settle()
    }

    private fun showLongFolder() {
        provider.addFolder(home, *files(*names))
        show()
    }

    /** Ⓧ, then Delete on the last row, which goes: the new last row has the focus. */
    private fun deleteLastRow(pane: PaneId) {
        val last =
            viewModel.state.value.panes
                .getValue(pane)
                .tab.listing.entries
                .last()
                .name
        val lists = compose.onAllNodes(hasScrollToIndexAction())
        lists[if (dual) pane.ordinal else 0].performScrollToIndex(last.drop(1).take(2).toInt())
        shownRow(last, pane).requestFocus()
        settle()
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Delete").requestFocus()
        pressInPopup(Key.ButtonA)
        compose.onNode(undo).assertExists()
        outsideTheApp { provider.delete(home.child(last)) }
    }

    private fun assertUndoInReach(pane: PaneId) {
        val row = compose.onNode(isFocused() and isFile)
        val rowEnd = row.getUnclippedBoundsInRoot().bottom
        val message = compose.onNodeWithText("1 item moved to Trash").getBoundsInRoot().top
        assertTrue("the focused row ends at $rowEnd, under the message at $message", rowEnd <= message)

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(undo).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNode(isFocused() and isFile).assertExists()
        assertEquals(pane, viewModel.state.value.shell.activePane)

        compose.onNode(undo).requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(JobKind.Undo, jobs.enqueued.last().kind)
    }

    /** The row called [name] in [pane]: the other list may not have it on screen. */
    private fun shownRow(
        name: String,
        pane: PaneId,
    ) = if (dual) {
        compose.onNode(hasText(name) and hasClickAction() and hasAnyAncestor(paneCalled(pane)))
    } else {
        compose.onNode(hasText(name) and hasClickAction())
    }

    private val isFile = hasText(".txt", substring = true)

    private companion object {
        const val MESSAGE_GONE = 12_000L
    }
}
