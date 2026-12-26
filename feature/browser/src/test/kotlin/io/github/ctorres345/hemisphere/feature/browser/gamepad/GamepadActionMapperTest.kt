package io.github.ctorres345.hemisphere.feature.browser.gamepad

import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.input.GamepadAction
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.places.PlacesSamples
import io.github.ctorres345.hemisphere.feature.browser.tabs.TabIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What each gamepad button does in the Browser (design-system §3). */
class GamepadActionMapperTest {
    private val dual = PlacesSamples.state(PaneLayout.Dual)
    private val single = PlacesSamples.state(PaneLayout.Single)
    private val home = PlacesSamples.home
    private val folder = Entry("Albums", Entry.Kind.Folder)
    private val row = LocatedEntry(home, folder)

    private fun sentBy(
        action: GamepadAction,
        ltr: Boolean = true,
    ) = (dual.commandFor(action, row, ltr) as? GamepadCommand.Send)?.intent

    private fun onRow(intent: PaneIntent) = BrowserIntent.Pane(PaneId.Left, intent)

    @Test
    fun `every action does its own thing in Dual`() {
        val expected =
            mapOf(
                GamepadAction.Menu to GamepadCommand.OpenRowMenu,
                GamepadAction.Mark to GamepadCommand.Send(onRow(PaneIntent.Mark(folder, home))),
                GamepadAction.MarkRange to GamepadCommand.Send(onRow(PaneIntent.LongPress(folder, home))),
                GamepadAction.PrevPane to GamepadCommand.Send(BrowserIntent.Activate(PaneId.Left)),
                GamepadAction.NextPane to GamepadCommand.Send(BrowserIntent.Activate(PaneId.Right)),
                GamepadAction.PageUp to GamepadCommand.Page(down = false),
                GamepadAction.PageDown to GamepadCommand.Page(down = true),
                GamepadAction.Select to GamepadCommand.Send(BrowserIntent.ToggleLayout),
                GamepadAction.Confirm to null,
                GamepadAction.Back to null,
                GamepadAction.Up to null,
                GamepadAction.Down to null,
                GamepadAction.Left to null,
                GamepadAction.Right to null,
                GamepadAction.Start to null,
                GamepadAction.PrevTab to null,
                GamepadAction.NextTab to null,
            )

        assertEquals(expected, GamepadAction.entries.associateWith { dual.commandFor(it, row, ltr = true) })
    }

    @Test
    fun `L1 and R1 are the physical sides, so they swap panes right to left`() {
        assertEquals(BrowserIntent.Activate(PaneId.Right), sentBy(GamepadAction.PrevPane, ltr = false))
        assertEquals(BrowserIntent.Activate(PaneId.Left), sentBy(GamepadAction.NextPane, ltr = false))
    }

    @Test
    fun `Single has no other pane to switch to`() {
        assertNull(single.commandFor(GamepadAction.PrevPane, row, ltr = true))
        assertNull(single.commandFor(GamepadAction.NextPane, row, ltr = true))
    }

    @Test
    fun `L2 and R2 switch the tabs of the active pane when it has more than one`() {
        val right = dual.panes.getValue(PaneId.Right)
        val tabs = right.copy(tabs = listOf(right.tab, right.tab.copy(id = 1)))
        val state =
            dual.copy(shell = dual.shell.copy(activePane = PaneId.Right), panes = dual.panes + (PaneId.Right to tabs))

        assertEquals(
            listOf(false, true).map {
                GamepadCommand.Send(BrowserIntent.Pane(PaneId.Right, PaneIntent.Tab(TabIntent.Step(forward = it))))
            },
            listOf(GamepadAction.PrevTab, GamepadAction.NextTab).map { state.commandFor(it, row = null, ltr = false) },
        )
    }

    @Test
    fun `with the focus off the rows there is nothing to mark or open a menu on`() {
        listOf(GamepadAction.Menu, GamepadAction.Mark, GamepadAction.MarkRange).forEach {
            assertNull(dual.commandFor(it, row = null, ltr = true))
        }
    }

    @Test
    fun `a row's button goes to the active pane and its folder`() {
        val right = dual.copy(shell = dual.shell.copy(activePane = PaneId.Right))
        val open =
            right.panes
                .getValue(PaneId.Right)
                .tab.folder

        assertEquals(
            GamepadCommand.Send(BrowserIntent.Pane(PaneId.Right, PaneIntent.Mark(folder, open))),
            right.commandFor(GamepadAction.Mark, row.copy(folder = open), ltr = true),
        )
    }

    @Test
    fun `a folder Android keeps private has no menu, only the reason`() {
        val pane = dual.panes.getValue(PaneId.Left)
        val locked = pane.withTab(pane.tab.copy(lock = FolderLock(lockedChildren = setOf(folder.name.lowercase()))))
        val state = dual.copy(panes = dual.panes + (PaneId.Left to locked))

        assertEquals(
            GamepadCommand.Send(onRow(PaneIntent.Mark(folder, home))),
            state.commandFor(GamepadAction.Menu, row, ltr = true),
        )
    }
}
