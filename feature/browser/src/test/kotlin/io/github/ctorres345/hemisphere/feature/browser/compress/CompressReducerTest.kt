package io.github.ctorres345.hemisphere.feature.browser.compress

import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserResult
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.reduce
import io.github.ctorres345.hemisphere.feature.browser.rename.NameProblem
import io.github.ctorres345.hemisphere.feature.browser.rename.NameResult
import io.github.ctorres345.hemisphere.feature.browser.rename.nameProblem
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.keyOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The name a new zip gets: what is suggested, what is typed, and what is wrong with it. */
class CompressReducerTest {
    private val card = Volume(VolumeId("sd"), "SD card", Volume.Kind.SdCard, limits = VolumeLimits.FAT32)
    private val roms = card.root().child("ROMs")

    private fun stateOf(
        folder: FsPath,
        vararg listed: Entry,
        lock: FolderLock = FolderLock(),
    ): BrowserUiState {
        val tab = TabState(listOf(folder), listing = Listing(listed.toList(), complete = true), lock = lock)
        val selected = tab.copy(selection = listed.mapTo(HashSet()) { tab.keyOf(it) })
        return BrowserUiState(
            panes = mapOf(PaneId.Left to PaneState(listOf(selected))),
            volumes = listOf(card),
        )
    }

    private fun BrowserUiState.dialog(entry: Entry? = null) =
        zipDialogFor(
            PaneId.Left,
            PaneIntent.Act(
                SelectionAction.Compress,
                panes
                    .getValue(PaneId.Left)
                    .tab.folder,
                entry,
            ),
        )

    private fun BrowserUiState.open(entry: Entry? = null) =
        reduce(this, BrowserResult.Naming(NameResult.Opened(checkNotNull(dialog(entry)))))

    private fun BrowserUiState.typed(name: String) = reduce(this, BrowserResult.Naming(NameResult.Edited(name)))

    @Test
    fun `one item gives the zip its name, several the name of their folder`() {
        val listed = arrayOf(folder("v1.2 saves"), file("notes.txt"), file(".config"))
        val state = stateOf(roms, *listed)

        assertEquals("v1.2 saves.zip", state.dialog(listed[0])?.name)
        assertEquals("notes.zip", state.dialog(listed[1])?.name)
        assertEquals("a name with a dot in front would hide the zip", "config.zip", state.dialog(listed[2])?.name)
        assertEquals("ROMs.zip", state.dialog()?.name)
        assertEquals(listed.map { LocatedEntry(roms, it) }, state.dialog()?.packs)
        assertEquals("Archive.zip", stateOf(card.root(), *listed).dialog()?.name)
    }

    @Test
    fun `the suggested name is free and fits the storage`() {
        val taken = stateOf(roms, file("notes.txt"), file("NOTES.zip"), file("notes (2).zip"))
        assertEquals("notes (3).zip", taken.dialog(file("notes.txt"))?.name)

        val long = folder("x".repeat(255))
        assertEquals("x".repeat(251) + ".zip", stateOf(roms, long).dialog(long)?.name)
    }

    @Test
    fun `the end of a zip is added when it is missing`() {
        assertEquals("saves.zip", zipNameOf("saves"))
        assertEquals("saves.ZIP", zipNameOf("saves.ZIP"))
        assertEquals("saves.tar.zip", zipNameOf("saves.tar"))
        assertEquals("", zipNameOf(".Zip"))
        assertEquals("", zipNameOf(" "))
    }

    @Test
    fun `the name is checked with its end`() {
        val state = stateOf(roms, file("notes.txt"), file("old.zip")).open(file("notes.txt"))

        assertNull(state.nameProblem())
        assertEquals(NameProblem.Taken, state.typed("OLD").nameProblem())
        assertEquals(NameProblem.Empty, state.typed(".zip").nameProblem())
        assertEquals(NameProblem.TooLong, state.typed("x".repeat(252)).nameProblem())
        assertNull(state.typed("ends with a dot.").nameProblem())
    }

    @Test
    fun `nothing goes into a zip from or in a folder Android keeps private`() {
        val data = folder("data")

        for (lock in listOf(FolderLock(lockedChildren = setOf("data")), FolderLock(locked = true))) {
            val state = stateOf(roms, data, lock = lock).open(data)

            assertNull(state.naming)
            assertEquals(BrowserMessage.Kind.FolderIsPrivate, state.message?.kind)
        }
    }
}
