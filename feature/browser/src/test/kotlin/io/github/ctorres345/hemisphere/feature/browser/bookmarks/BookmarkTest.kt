package io.github.ctorres345.hemisphere.feature.browser.bookmarks

import android.database.sqlite.SQLiteFullException
import io.github.ctorres345.hemisphere.core.data.user.BookmarkRepository
import io.github.ctorres345.hemisphere.core.domain.files.CommonFolder
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.core.testing.FakeBookmarkRepository
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.places.BookmarkPlace
import io.github.ctorres345.hemisphere.feature.browser.places.placesShown
import io.github.ctorres345.hemisphere.feature.browser.rename.NameIntent
import io.github.ctorres345.hemisphere.feature.browser.rename.NameProblem
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Bookmarks through the ViewModel: adding, opening, naming and removing them, and folders that are gone. */
class BookmarkTest : BrowserViewModelFixture() {
    private var full = false

    override val bookmarks: BookmarkRepository =
        object : BookmarkRepository {
            private val saved = FakeBookmarkRepository()

            override fun observe() = saved.observe()

            override suspend fun add(
                folder: FsPath,
                name: String,
            ): Boolean = if (full) throw SQLiteFullException() else saved.add(folder, name)

            override suspend fun rename(
                id: Long,
                name: String,
            ) = if (full) throw SQLiteFullException() else saved.rename(id, name)

            override suspend fun remove(id: Long) = saved.remove(id)
        }

    private val card = Volume(VolumeId("card"), "SD card", Volume.Kind.SdCard)
    private val cardFiles = InMemoryProvider()
    private val roms = card.root().child("ROMs")

    init {
        provider.addFolder(home, folder("Music"))
        provider.addFolder(music, folder("Rock"))
        cardFiles.addFolder(card.root(), folder("ROMs"))
        cardFiles.addFolder(roms, folder("GBA"))
    }

    private val BrowserViewModel.saved get() = state.value.bookmarks.saved

    private val BrowserViewModel.notice
        get() = (state.value.message?.kind as? BrowserMessage.Kind.Bookmark)?.notice

    private val BrowserViewModel.rowNames
        get() = tab.listing.entries.map { it.name }

    private fun BrowserViewModel.addFromRow(name: String) {
        val entry = tab.listing.entries.first { it.name == name }
        send(PaneIntent.Act(SelectionAction.AddBookmark, from = tab.folder, entry))
    }

    private fun BrowserViewModel.choose(
        folder: FsPath,
        leaving: ScrollAnchor? = null,
    ) = onIntent(BrowserIntent.OpenPlace(folder, leaving))

    private fun BrowserViewModel.name(intent: NameIntent) =
        onIntent(BrowserIntent.Bookmark(BookmarkIntent.Naming(intent)))

    /** A ViewModel with ROMs on the card bookmarked, open on the home folder. */
    private suspend fun withRoms(): BrowserViewModel {
        volumes.mount(card, cardFiles)
        bookmarks.add(roms, "ROMs")
        return viewModel()
    }

    @Test
    fun `a folder's menu bookmarks it, once`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()

            viewModel.addFromRow("Music")
            assertEquals(listOf(music to "Music"), viewModel.saved.map { it.folder to it.name })
            assertEquals(BookmarkNotice.Added("Music"), viewModel.notice)

            viewModel.addFromRow("Music")
            assertEquals(1, viewModel.saved.size)
            assertEquals(BookmarkNotice.AddedBefore("Music"), viewModel.notice)
        }

    @Test
    fun `the More menu bookmarks the open folder, and not one left since`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.open("Music")

            viewModel.send(PaneIntent.AddBookmark(home.child("Other")))
            assertEquals(emptyList<FsPath>(), viewModel.saved.map { it.folder })

            viewModel.send(PaneIntent.AddBookmark(music))
            assertEquals(listOf(music), viewModel.saved.map { it.folder })
        }

    @Test
    fun `a bookmark opens in the active pane, and Back returns to where the user was`() =
        runTest(main.dispatcher) {
            val viewModel = withRoms()
            viewModel.onIntent(BrowserIntent.WindowChanged(handheld))
            viewModel.onIntent(BrowserIntent.Activate(PaneId.Right))
            val leaving = ScrollAnchor(focusedRow = null, firstVisibleRow = "row", firstVisibleOffset = 7)

            viewModel.choose(roms, leaving)

            assertEquals(roms, viewModel.tab.folder)
            assertEquals(listOf("GBA"), viewModel.rowNames)
            val left =
                viewModel.state.value.panes
                    .getValue(PaneId.Left)
            assertEquals(home, left.tab.folder)

            viewModel.onIntent(BrowserIntent.Pane(PaneId.Right, PaneIntent.Back))
            assertEquals(home, viewModel.tab.folder)
            assertEquals(leaving, viewModel.tab.anchor)
        }

    @Test
    fun `the bookmark of the open folder adds no history`() =
        runTest(main.dispatcher) {
            val viewModel = withRoms()
            viewModel.choose(roms)
            viewModel.choose(roms)

            assertEquals(listOf(home, roms), viewModel.tab.backStack)
        }

    @Test
    fun `a bookmark on a card that is out stays, says so, and opens once the card is back`() =
        runTest(main.dispatcher) {
            val viewModel = withRoms()

            fun status() =
                viewModel.state.value
                    .placesShown()
                    .bookmarks
                    .single()
                    .status
            assertEquals(BookmarkPlace.Status.Ready, status())

            volumes.unmount(card.id)
            assertEquals(BookmarkPlace.Status.CardOut, status())
            viewModel.choose(roms)
            assertEquals(home, viewModel.tab.folder)
            assertEquals(BookmarkNotice.CardOut("ROMs"), viewModel.notice)

            volumes.mount(card, cardFiles)
            assertEquals(BookmarkPlace.Status.Ready, status())
            viewModel.choose(roms)
            assertEquals(listOf("GBA"), viewModel.rowNames)
        }

    @Test
    fun `a card that needs a grant is not said to be out, and its bookmark does not open`() =
        runTest(main.dispatcher) {
            val locked = card.copy(access = Volume.Access.NeedsGrant)
            volumes.mount(locked, cardFiles)
            bookmarks.add(roms, "ROMs")
            val viewModel = viewModel()

            val status =
                viewModel.state.value
                    .placesShown()
                    .bookmarks
                    .single()
                    .status
            assertEquals(BookmarkPlace.Status.NeedsGrant(locked), status)
            viewModel.choose(roms)
            assertEquals(home, viewModel.tab.folder)
        }

    @Test
    fun `a folder granted by hand whose card is out is said to be out, not to need a grant`() =
        runTest(main.dispatcher) {
            val granted = card.copy(id = VolumeId(GRANTED), kind = Volume.Kind.GrantedFolder)
            volumes.mount(granted.copy(access = Volume.Access.NeedsGrant, away = true), cardFiles)
            bookmarks.add(granted.root().child("GBA"), "GBA")
            val viewModel = viewModel()

            val shown = viewModel.state.value.placesShown()
            assertEquals(BookmarkPlace.Status.CardOut, shown.bookmarks.single().status)
            viewModel.choose(granted.root().child("GBA"))
            assertEquals(home, viewModel.tab.folder)
            assertEquals(BookmarkNotice.CardOut("GBA"), viewModel.notice)
        }

    @Test
    fun `a bookmark in a folder granted by hand opens on its card once the app can read all of it`() =
        runTest(main.dispatcher) {
            bookmarks.add(FsPath.root(VolumeId(GRANTED)).child("GBA"), "GBA")
            val readable = card.copy(id = VolumeId("1234-ABCD"))
            val gba = readable.root().child("ROMs").child("GBA")
            volumes.mount(readable, cardFiles)
            val viewModel = viewModel()

            assertEquals(listOf(gba), viewModel.saved.map { it.folder })
            viewModel.choose(gba)
            viewModel.send(PaneIntent.AddBookmark(gba))
            assertEquals(BookmarkNotice.AddedBefore("GBA"), viewModel.notice)
            assertEquals(1, viewModel.saved.size)
        }

    @Test
    fun `at start a slow card is not taken for one that is out, and its bookmark waits for it`() =
        runTest(main.dispatcher) {
            bookmarks.add(roms, "ROMs")
            val cardsKnown = volumes.startWithoutCards()
            val viewModel = viewModel()
            val status =
                viewModel.state.value
                    .placesShown()
                    .bookmarks
                    .single()
                    .status
            assertEquals(BookmarkPlace.Status.Ready, status)

            viewModel.choose(roms)
            assertEquals(roms, viewModel.tab.folder)
            volumes.mount(card, cardFiles)
            cardsKnown.complete(Unit)

            assertEquals(listOf("GBA"), viewModel.rowNames)
        }

    @Test
    fun `a bookmark of a deleted folder says it is gone, and can be removed there`() =
        runTest(main.dispatcher) {
            val viewModel = withRoms()
            cardFiles.delete(roms)

            viewModel.choose(roms)
            assertEquals(FsError.NotFound, viewModel.tab.error)
            assertEquals(1, viewModel.saved.size)

            viewModel.send(PaneIntent.RemoveBookmark)
            assertEquals(0, viewModel.saved.size)
        }

    @Test
    fun `a bookmark is renamed, and its folder keeps its name`() =
        runTest(main.dispatcher) {
            val viewModel = withRoms()
            viewModel.onIntent(BrowserIntent.Bookmark(BookmarkIntent.AskName(viewModel.saved.single())))

            viewModel.name(NameIntent.Edit(" "))
            viewModel.name(NameIntent.Confirm)
            assertEquals(
                NameProblem.Empty,
                viewModel.state.value.bookmarks.renaming
                    ?.problem,
            )

            viewModel.name(NameIntent.Edit("My games "))
            viewModel.name(NameIntent.Confirm)
            assertNull(viewModel.state.value.bookmarks.renaming)
            assertEquals(listOf(roms to "My games"), viewModel.saved.map { it.folder to it.name })
        }

    @Test
    fun `a bookmark that cannot be saved says so`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            full = true

            viewModel.addFromRow("Music")

            assertEquals(BookmarkNotice.NotSaved, viewModel.notice)
        }

    @Test
    fun `common folders open like bookmarks, and one with a bookmark is listed once`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            assertEquals(
                mapOf(CommonFolder.Music to music),
                viewModel.state.value
                    .placesShown()
                    .common,
            )

            viewModel.choose(music)
            assertEquals(listOf("Rock"), viewModel.rowNames)
            assertEquals(
                music,
                viewModel.state.value
                    .placesShown()
                    .openFolder,
            )
            assertNull(
                viewModel.state.value
                    .placesShown()
                    .openVolume,
            )

            viewModel.send(PaneIntent.AddBookmark(music))
            val shown = viewModel.state.value.placesShown()
            assertEquals(emptyMap<CommonFolder, FsPath>(), shown.common)
            assertEquals(music, shown.openFolder)
        }

    @Test
    fun `showing Places finds a common folder made since`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            provider.addFolder(home.child("Pictures"))

            viewModel.onIntent(BrowserIntent.PlacesShown)

            assertEquals(setOf(CommonFolder.Pictures, CommonFolder.Music), viewModel.state.value.bookmarks.common.keys)
        }

    private companion object {
        const val GRANTED = "content://com.android.externalstorage.documents/tree/1234-ABCD%3AROMs"
    }
}
