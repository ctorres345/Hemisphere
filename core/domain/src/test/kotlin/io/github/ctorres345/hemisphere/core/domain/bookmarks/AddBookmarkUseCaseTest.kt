package io.github.ctorres345.hemisphere.core.domain.bookmarks

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.core.testing.FakeBookmarkRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AddBookmarkUseCaseTest {
    private val bookmarks = FakeBookmarkRepository()
    private val volumes = FakeVolumeRepository()
    private val add = AddBookmarkUseCase(bookmarks, ObserveBookmarksUseCase(bookmarks, volumes))
    private val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)
    private val roms = card.root().child("ROMs")

    private suspend fun saved() = bookmarks.observe().first().map { it.folder to it.name }

    @Test
    fun `a folder is saved under its own name, and once`() =
        runTest {
            assertEquals(true, add(roms))
            assertEquals(false, add(roms))

            assertEquals(listOf(roms to "ROMs"), saved())
        }

    @Test
    fun `the root of a volume gets none`() =
        runTest {
            assertEquals(false, add(card.root()))

            assertEquals(emptyList<Pair<FsPath, String>>(), saved())
        }

    @Test
    fun `a folder saved while it was granted by hand is not saved again on its card`() =
        runTest {
            val granted = VolumeId("content://com.android.externalstorage.documents/tree/1234-ABCD%3AROMs")
            add(FsPath.root(granted).child("GBA"))
            volumes.mount(card, InMemoryProvider())

            assertEquals(false, add(roms.child("GBA")))
        }
}
