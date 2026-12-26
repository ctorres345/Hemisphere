package io.github.ctorres345.hemisphere.feature.browser.places

import androidx.lifecycle.SavedStateHandle
import io.github.ctorres345.hemisphere.core.domain.files.Place
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserResult
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.SavedPanes
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.reduce
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A pane on a volume that is pulled out goes to the home folder and says so. */
@RunWith(RobolectricTestRunner::class) // Saved panes are a Bundle.
@Config(sdk = [34])
class RemovedVolumeFallbackTest : BrowserViewModelFixture() {
    private val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)
    private val roms = card.root().child("ROMs")
    private val cardProvider = InMemoryProvider().apply { addFolder(card.root(), folder("ROMs")) }

    private fun BrowserViewModel.pane(id: PaneId) = state.value.panes.getValue(id)

    private fun dualWithCardOnTheRight(): BrowserViewModel {
        provider.addFolder(home, folder("Music"))
        volumes.mount(card, cardProvider)
        return viewModel().apply {
            onIntent(BrowserIntent.WindowChanged(handheld))
            onIntent(BrowserIntent.Activate(PaneId.Right))
            onIntent(BrowserIntent.OpenPlace(card.root(), leaving = null))
        }
    }

    @Test
    fun `the pane opens home, listed, with the message`() =
        runTest(main.dispatcher) {
            val viewModel = dualWithCardOnTheRight()

            volumes.unmount(card.id)

            val tab = viewModel.pane(PaneId.Right).tab
            assertEquals(listOf(home), tab.backStack)
            assertEquals(listOf("Music"), tab.listing.entries.map { it.name })
            assertEquals(
                BrowserMessage.Kind.VolumeRemoved,
                viewModel.state.value.message
                    ?.kind,
            )
        }

    @Test
    fun `a folder granted by hand falls back when its card is pulled and it only asks for a grant`() =
        runTest(main.dispatcher) {
            val viewModel = dualWithCardOnTheRight()

            volumes.mount(card.copy(kind = Volume.Kind.GrantedFolder, access = Volume.Access.NeedsGrant), cardProvider)

            assertEquals(listOf(home), viewModel.pane(PaneId.Right).tab.backStack)
            assertEquals(
                BrowserMessage.Kind.VolumeRemoved,
                viewModel.state.value.message
                    ?.kind,
            )
        }

    @Test
    fun `the other pane is untouched`() =
        runTest(main.dispatcher) {
            val viewModel = dualWithCardOnTheRight()
            provider.addFolder(music, folder("Live"))
            viewModel.onIntent(BrowserIntent.Activate(PaneId.Left))
            viewModel.send(PaneIntent.OpenEntry(folder("Music"), from = home, leaving = null))
            viewModel.send(PaneIntent.LongPress(folder("Live"), from = music))
            val left = viewModel.pane(PaneId.Left)
            assertEquals(music to 1, left.tab.folder to left.tab.selection.size)

            volumes.unmount(card.id)

            assertEquals(left, viewModel.pane(PaneId.Left))
            assertEquals(home, viewModel.pane(PaneId.Right).tab.folder)
        }

    @Test
    fun `removing a card no pane shows says nothing`() =
        runTest(main.dispatcher) {
            volumes.mount(card, cardProvider)
            val viewModel = viewModel()
            val before = viewModel.state.value.panes

            volumes.unmount(card.id)

            assertEquals(before, viewModel.state.value.panes)
            assertNull(viewModel.state.value.message)
        }

    @Test
    fun `a pane restored on a card that is slow to answer waits for it, and goes home if the card is out`() =
        runTest(main.dispatcher) {
            val panes = mapOf(PaneId.Left to PaneState.on(home), PaneId.Right to PaneState.on(roms))

            fun restored() = viewModel(savedState = SavedStateHandle(mapOf(SavedPanes.KEY to SavedPanes.save(panes))))
            listOf(true, false).forEach { cardIsIn ->
                volumes.unmount(card.id)
                val cardsKnown = volumes.startWithoutCards()
                val viewModel = restored().apply { onIntent(BrowserIntent.WindowChanged(handheld)) }

                val placesAtStart =
                    viewModel.state.value.places
                        .map { it.volume.id }
                assertEquals(listOf(home.volume), placesAtStart)
                assertEquals(roms, viewModel.pane(PaneId.Right).tab.folder)
                assertNull(viewModel.state.value.message)

                if (cardIsIn) volumes.mount(card, cardProvider)
                cardsKnown.complete(Unit)

                assertEquals(if (cardIsIn) roms else home, viewModel.pane(PaneId.Right).tab.folder)
            }
        }

    private fun stateOn(vararg history: FsPath) =
        BrowserUiState(
            panes =
                mapOf(
                    PaneId.Left to PaneState.on(home),
                    PaneId.Right to PaneState(listOf(TabState(backStack = history.toList()))),
                ),
        )

    private fun removed(mounted: List<Volume>) = BrowserResult.PlacesChanged(mounted.map { Place(it) }, home)

    private val internal = Volume(home.volume, "Internal storage", Volume.Kind.Internal)

    @Test
    fun `the pane keeps its history on other volumes`() {
        val next = reduce(stateOn(home, music, card.root(), roms), removed(listOf(internal)))

        assertEquals(
            listOf(home, music, home),
            next.panes
                .getValue(PaneId.Right)
                .tab.backStack,
        )
    }

    @Test
    fun `a pane that left the card keeps its folder, and Back skips the card`() {
        val state = stateOn(home, card.root(), roms, music)

        val next = reduce(state, removed(listOf(internal)))

        val tab = next.panes.getValue(PaneId.Right).tab
        assertEquals(listOf(home, music), tab.backStack)
        assertNull(next.message)
    }

    @Test
    fun `the pane Single hides moves without a message`() {
        val next = reduce(stateOn(home, roms), removed(listOf(internal)))

        assertEquals(
            listOf(home),
            next.panes
                .getValue(PaneId.Right)
                .tab.backStack,
        )
        assertNull(next.message)
    }

    @Test
    fun `with the home volume gone too, the panes stay`() {
        val state = stateOn(home, roms)

        assertEquals(state.panes, reduce(state, removed(emptyList())).panes)
    }
}
