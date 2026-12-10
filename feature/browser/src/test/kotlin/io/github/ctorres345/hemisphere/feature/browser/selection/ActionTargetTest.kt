package io.github.ctorres345.hemisphere.feature.browser.selection

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActionTargetTest {
    private val home = FsPath.root(VolumeId("v"))
    private val music = home.child("Music")
    private val a = Entry("a.flac", Entry.Kind.File, size = 1_000)
    private val b = Entry("b.flac", Entry.Kind.File, size = 2_000)
    private val c = Entry("c.flac", Entry.Kind.File, size = 4_000)

    private fun tab(
        entries: List<Entry> = listOf(a, b, c),
        selected: List<Entry> = emptyList(),
    ): TabState {
        val open = TabState(backStack = listOf(home, music), listing = Listing(entries, complete = true))
        return open.copy(selection = selected.map { music.child(it.name).key }.toSet())
    }

    @Test
    fun `the action bar acts on the open folder's selection, in listing order`() {
        val target = tab(selected = listOf(c, a)).actionTarget(PaneIntent.Act(SelectionAction.Copy, from = music))

        assertEquals(ActionTarget(SelectionAction.Copy, music, listOf(a, c)), target)
    }

    @Test
    fun `a row menu acts on its row alone`() {
        val target =
            tab(selected = listOf(a)).actionTarget(PaneIntent.Act(SelectionAction.Rename, from = music, entry = b))

        assertEquals(ActionTarget(SelectionAction.Rename, music, listOf(b)), target)
    }

    @Test
    fun `a tap queued in Music that lands after Back to a home with same-named rows is dropped`() {
        val homeWithSameNames = TabState(backStack = listOf(home), listing = Listing(listOf(a, b), complete = true))
        val backAtHome = homeWithSameNames.copy(selection = setOf(home.child("a.flac").key))

        assertNull(backAtHome.actionTarget(PaneIntent.Act(SelectionAction.Delete, from = music)))
        assertNull(backAtHome.actionTarget(PaneIntent.Act(SelectionAction.Delete, from = music, entry = a)))
    }

    @Test
    fun `a row no longer listed is not acted on`() {
        val refreshed = tab(entries = listOf(a, c))

        assertNull(refreshed.actionTarget(PaneIntent.Act(SelectionAction.Delete, from = music, entry = b)))
    }

    @Test
    fun `nothing selected, or a selected row not listed yet, acts on nothing`() {
        val partial = tab(entries = listOf(a), selected = listOf(a, b))

        assertNull(tab().actionTarget(PaneIntent.Act(SelectionAction.Copy, from = music)))
        assertNull(partial.actionTarget(PaneIntent.Act(SelectionAction.Copy, from = music)))
    }
}
