package io.github.ctorres345.hemisphere.feature.browser.places

import io.github.ctorres345.hemisphere.core.fs.GrantRequest
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Places through the ViewModel and the reducer: what is listed, and what a choice does. */
class PlacesReducerTest : BrowserViewModelFixture() {
    private val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)
    private val cardProvider = InMemoryProvider().apply { addFolder(card.root(), folder("ROMs")) }

    private val BrowserViewModel.placeIds get() = state.value.places.map { it.volume.id }

    private fun BrowserViewModel.resumeOnOpening() = onIntent(BrowserIntent.Resumed)

    private fun BrowserViewModel.folderOf(pane: PaneId) =
        state.value.panes
            .getValue(pane)
            .tab.folder

    @Test
    fun `a place opens its root in the active pane and leaves the other alone`() =
        runTest(main.dispatcher) {
            volumes.mount(card, cardProvider)
            val viewModel = viewModel()
            viewModel.onIntent(BrowserIntent.WindowChanged(handheld))
            viewModel.onIntent(BrowserIntent.Activate(PaneId.Right))

            viewModel.onIntent(BrowserIntent.OpenPlace(card.root(), leaving = null))

            assertEquals(card.root(), viewModel.folderOf(PaneId.Right))
            assertEquals(home, viewModel.folderOf(PaneId.Left))
            assertEquals(
                listOf("ROMs"),
                viewModel.tab.listing.entries
                    .map { it.name },
            )
        }

    @Test
    fun `back after a place returns to the folder left, where the user was`() =
        runTest(main.dispatcher) {
            volumes.mount(card, cardProvider)
            val viewModel = viewModel()
            val leaving = ScrollAnchor(focusedRow = null, firstVisibleRow = "row", firstVisibleOffset = 7)

            viewModel.onIntent(BrowserIntent.OpenPlace(card.root(), leaving))
            viewModel.send(PaneIntent.Back)

            assertEquals(home, viewModel.tab.folder)
            assertEquals(leaving, viewModel.tab.anchor)
        }

    @Test
    fun `the place already open at its root adds no history`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()

            viewModel.onIntent(BrowserIntent.OpenPlace(home, leaving = null))

            assertEquals(listOf(home), viewModel.tab.backStack)
        }

    @Test
    fun `a mounted card appears and a removed one goes away`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            assertEquals(listOf(home.volume), viewModel.placeIds)

            volumes.mount(card, cardProvider)
            assertEquals(listOf(home.volume, card.id), viewModel.placeIds)

            volumes.unmount(card.id)
            assertEquals(listOf(home.volume), viewModel.placeIds)
        }

    @Test
    fun `a card without a grant asks for one and never opens`() =
        runTest(main.dispatcher) {
            val locked = card.copy(access = Volume.Access.NeedsGrant)
            volumes.mount(locked, cardProvider)
            val viewModel = viewModel()

            viewModel.onIntent(BrowserIntent.OpenPlace(card.root(), leaving = null))
            viewModel.onIntent(BrowserIntent.RequestGrant(locked))

            assertEquals(home, viewModel.tab.folder)
            assertEquals(listOf(GrantRequest.VolumeRoot(card.id)), grants.sent)
        }

    @Test
    fun `showing Places reads the free space again, and so does coming back to the app`() =
        runTest(main.dispatcher) {
            cardProvider.setCapacity(card.id, 100)
            volumes.mount(card, cardProvider)
            val viewModel = viewModel()
            viewModel.resumeOnOpening()

            fun free() =
                viewModel.state.value.places
                    .last()
                    .freeBytes
            assertEquals(100L, free())

            cardProvider.setCapacity(card.id, 60)
            viewModel.onIntent(BrowserIntent.PlacesShown)
            assertEquals(60L, free())

            cardProvider.setCapacity(card.id, 30)
            viewModel.onIntent(BrowserIntent.Resumed)
            assertEquals(30L, free())
        }
}
