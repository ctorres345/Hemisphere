package io.github.ctorres345.hemisphere.feature.trash

import io.github.ctorres345.hemisphere.core.model.TrashItem
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.folder
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.internal
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.iso
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.items
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.lost
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.notes
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.sdCard
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.volumes
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.zip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrashReducerTest {
    private val listed = TrashSamples.state()

    private fun TrashUiState.after(vararg results: TrashResult) = results.fold(this, ::reduce)

    private fun selected(vararg items: TrashItem) = items.mapTo(HashSet()) { it.key }

    @Test
    fun `items are grouped by volume, in the volumes' order, each group as listed`() {
        assertNull(TrashUiState().groups)
        assertEquals(
            listOf(
                TrashGroup("Internal storage", listOf(zip, notes, folder)),
                TrashGroup("SD card", listOf(iso, lost)),
            ),
            listed.groups,
        )
        assertEquals(emptyList<TrashGroup>(), TrashUiState().after(TrashResult.Listed(emptyList(), volumes)).groups)
    }

    @Test
    fun `a removed card's items are hidden and unselected until it comes back`() {
        val removed = TrashSamples.state(iso, zip).after(TrashResult.Listed(items, listOf(internal)))

        assertEquals(listOf(zip, notes, folder), removed.items)
        assertEquals(selected(zip), removed.selection)
        assertEquals(listed.groups, removed.after(TrashSamples.listed).groups)
    }

    @Test
    fun `a press adds an item and a second press takes it out`() {
        val both = TrashSamples.state(zip, iso)
        assertEquals(selected(zip, iso), both.selection)
        assertEquals(listOf(zip, iso), both.selectedItems)

        val one = both.after(TrashResult.Toggled(iso.key))
        assertEquals(selected(zip), one.selection)
        assertNull(one.selectionAnchor)
        assertFalse(one.after(TrashResult.Toggled(zip.key)).selecting)
    }

    @Test
    fun `a long-press selects the range from the last item, across volumes and both ways`() {
        val first = listed.after(TrashResult.LongPressed(notes.key))
        assertEquals(selected(notes), first.selection)
        assertEquals(selected(notes, folder, iso), first.after(TrashResult.LongPressed(iso.key)).selection)
        assertEquals(selected(zip, notes), first.after(TrashResult.LongPressed(zip.key)).selection)
    }

    @Test
    fun `select all takes every item and clearing leaves none`() {
        val all = listed.after(TrashResult.SelectedAll)
        assertEquals(items.toSet(), all.selectedItems.toSet())
        assertEquals(listed, all.after(TrashResult.SelectionCleared))
    }

    @Test
    fun `an item that is no longer in Trash cannot be selected and leaves the selection`() {
        val gone = TrashSamples.state(zip, notes).after(TrashResult.Listed(items - notes, volumes))
        assertEquals(selected(zip), gone.selection)
        assertNull(gone.selectionAnchor)
        assertEquals(gone, gone.after(TrashResult.Toggled(notes.key), TrashResult.LongPressed(notes.key)))
    }

    @Test
    fun `an item of unknown origin holds back Restore but not Delete forever`() {
        assertFalse(listed.canRestore)
        assertTrue(TrashSamples.state(zip, iso).canRestore)

        val withLost = TrashSamples.state(zip, lost)
        assertFalse(withLost.canRestore)
        val asked = withLost.after(TrashResult.DeleteAsked)
        assertEquals(TrashConfirm.DeleteSelected, asked.confirm)
        assertTrue(asked.after(TrashResult.Toggled(lost.key)).canRestore)
    }

    @Test
    fun `deleting and emptying ask first, only when there is something to delete`() {
        val askDelete = TrashResult.DeleteAsked
        val askEmpty = TrashResult.EmptyAsked

        assertNull(listed.after(askDelete).confirm)
        assertNull(TrashUiState().after(askEmpty).confirm)
        val emptying = listed.after(askEmpty)
        assertEquals(items.toSet(), emptying.confirmItems.toSet())
        assertNull(emptying.after(TrashResult.ConfirmClosed).confirm)
    }

    @Test
    fun `a dialog closes when what it asks about leaves Trash`() {
        val deleting = TrashSamples.state(iso).after(TrashResult.DeleteAsked)
        assertNull(deleting.after(TrashResult.Listed(items, listOf(internal))).confirm)

        val emptying = listed.after(TrashResult.EmptyAsked)
        assertEquals(listOf(iso, lost), emptying.after(TrashResult.Listed(items, listOf(sdCard))).confirmItems)
        assertNull(emptying.after(TrashResult.Listed(emptyList(), volumes)).confirm)
    }

    @Test
    fun `an item trashed while the Empty Trash dialog is open is not in it`() {
        val asked = listed.after(TrashResult.Listed(items - zip, volumes), TrashResult.EmptyAsked)
        val later = asked.after(TrashResult.Listed(items, volumes))
        assertEquals(listed.items, later.items)
        assertEquals(listed.items - zip, later.confirmItems)
    }

    @Test
    fun `a queued job takes only its own items out of the selection`() {
        val queued = TrashSamples.state(zip, iso).after(TrashResult.SelectionQueued(selected(zip)))
        assertEquals(selected(iso), queued.selection)
        assertFalse(queued.after(TrashResult.SelectionQueued(selected(iso))).selecting)
    }

    @Test
    fun `the summary sums the known sizes and says when one is missing`() {
        assertEquals(TrashSummary(2, 734_005_248, complete = true), listOf(zip, notes).summary())
        assertEquals(TrashSummary(2, 2_048, complete = false), listOf(notes, folder).summary())
    }

    @Test
    fun `a repeated message is a new one, and only its own end clears it`() {
        val raised = TrashResult.MessageRaised(TrashMessage.Kind.InUse)
        val twice = listed.after(raised, raised)
        assertEquals(TrashMessage(2, TrashMessage.Kind.InUse), twice.message)
        assertEquals(twice, twice.after(TrashResult.MessageCleared(1)))
        assertNull(twice.after(TrashResult.MessageCleared(2)).message)
    }
}
