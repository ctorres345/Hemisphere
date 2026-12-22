package io.github.ctorres345.hemisphere.feature.browser.breadcrumbs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserResult
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.pane.reducePane
import io.github.ctorres345.hemisphere.feature.browser.reduce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The crumbs of a path, and what a tap on one does to its pane. */
class BreadcrumbReducerTest {
    private val volume = Volume(VolumeId("v"), "Internal storage", Volume.Kind.Internal)
    private val root = FsPath.root(volume.id)
    private val download = root.child("Download")
    private val roms = download.child("ROMs")
    private val atRoms = TabState(backStack = listOf(root, roms))

    @Test
    fun `the crumbs are the volume's label, then each folder down to the open one`() {
        val crumbs = crumbsOf(roms, volume)

        assertEquals(listOf("Internal storage", "Download", "ROMs"), crumbs.map { it.label })
        assertEquals(listOf(root, download, roms), crumbs.map { it.folder })
        assertTrue(crumbs.all { it.enabled })
    }

    @Test
    fun `a volume root has one crumb, its label`() {
        assertEquals(listOf(Crumb(root, "Internal storage", enabled = true)), crumbsOf(root, volume))
    }

    @Test
    fun `crumbs keep the volume's case rule, so they equal the folders on the history`() {
        val folded = FsPath.root(volume.id, caseInsensitive = true).child("DCIM").child("Camera")

        assertTrue(crumbsOf(folded, volume).all { it.folder.caseInsensitive })
    }

    @Test
    fun `a volume that is not known has no label, and its crumbs stay enabled`() {
        val crumbs = crumbsOf(download, volume = null)

        assertEquals(listOf(null, "Download"), crumbs.map { it.label })
        assertTrue(crumbs.all { it.enabled })
    }

    @Test
    fun `folders the app has no grant for are listed but disabled`() {
        val crumbs = crumbsOf(roms, volume.copy(access = Volume.Access.NeedsGrant))

        assertEquals(listOf("Internal storage", "Download", "ROMs"), crumbs.map { it.label })
        assertTrue(crumbs.none { it.enabled })
    }

    @Test
    fun `internal storage without the permission is not listed, and its refusal disables the crumbs`() {
        assertTrue(crumbsOf(roms, volume = null, accessDenied = true).none { it.enabled })
    }

    @Test
    fun `one refused folder on a volume the app can read leaves the way up open`() {
        assertTrue(crumbsOf(roms, volume, accessDenied = true).all { it.enabled })
    }

    @Test
    fun `a volume that can only be read keeps its crumbs enabled`() {
        assertTrue(crumbsOf(roms, volume.copy(access = Volume.Access.ReadOnly)).all { it.enabled })
    }

    @Test
    fun `tapping a crumb opens its folder on top of the history, and keeps where the user was`() {
        val leaving = ScrollAnchor(focusedRow = null, firstVisibleRow = "GBA", firstVisibleOffset = 12)
        val crumb = crumbsOf(roms, volume)[1]

        val opened = atRoms.openedByCrumb(PaneIntent.OpenCrumb(crumb.folder, from = roms, leaving = leaving))
        val tab = reducePane(PaneState(listOf(atRoms)), opened!!).tab

        assertEquals(listOf(root, roms, download), tab.backStack)
        assertEquals(leaving, tab.anchors[roms.key])
    }

    @Test
    fun `the open folder's own crumb does nothing`() {
        assertNull(atRoms.openedByCrumb(PaneIntent.OpenCrumb(roms, from = roms, leaving = null)))
    }

    @Test
    fun `a tap from a folder already left does nothing`() {
        assertNull(atRoms.openedByCrumb(PaneIntent.OpenCrumb(root, from = download, leaving = null)))
    }

    @Test
    fun `a change of volumes replaces the list`() {
        val state = BrowserUiState(panes = mapOf(PaneId.Left to PaneState.on(root)))

        assertEquals(listOf(volume), reduce(state, BrowserResult.VolumesChanged(listOf(volume))).volumes)
    }

    @Test
    fun `copying the path twice shows the message again`() {
        val first = reduce(BrowserUiState(), BrowserResult.PathCopied)
        val second = reduce(first, BrowserResult.PathCopied)

        assertEquals(BrowserMessage.Kind.PathCopied, first.message?.kind)
        assertFalse(first.message?.id == second.message?.id)
    }
}
