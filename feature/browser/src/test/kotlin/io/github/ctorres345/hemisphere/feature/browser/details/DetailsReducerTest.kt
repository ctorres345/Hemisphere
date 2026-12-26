package io.github.ctorres345.hemisphere.feature.browser.details

import io.github.ctorres345.hemisphere.core.domain.details.ItemsTotal
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.BrowserResult
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.reduce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetailsReducerTest {
    private val home = FsPath.root(VolumeId("v"))
    private val folder = Entry("ROMs", Entry.Kind.Folder)
    private val details = Details(PaneId.Left, home, listOf(LocatedEntry(home, folder)))
    private val closed = BrowserUiState(panes = PaneId.entries.associateWith { PaneState.on(home) })
    private val open = closed.after(DetailsResult.Opened(details))

    private fun BrowserUiState.after(result: DetailsResult) = reduce(this, BrowserResult.ShowDetails(result))

    @Test
    fun `the sheet opens, shows what is counted, and closes`() {
        val total = ItemsTotal(files = 2)

        assertEquals(details, open.details)
        assertEquals(total, open.after(DetailsResult.Counted(total)).details?.total)
        assertNull(open.after(DetailsResult.Closed).details)
    }

    @Test
    fun `what is counted after the sheet closed is dropped`() {
        assertEquals(closed, closed.after(DetailsResult.Counted(ItemsTotal())))
    }

    @Test
    fun `the sheet closes when its pane leaves the folder`() {
        val left = BrowserResult.Pane(PaneId.Left, PaneResult.Opened(home.child("ROMs"), leaving = null))

        assertNull(reduce(open, left).details)
    }
}
