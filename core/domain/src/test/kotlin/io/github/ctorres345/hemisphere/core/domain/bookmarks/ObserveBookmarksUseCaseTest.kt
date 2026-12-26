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

class ObserveBookmarksUseCaseTest {
    private val bookmarks = FakeBookmarkRepository()
    private val volumes = FakeVolumeRepository()
    private val observe = ObserveBookmarksUseCase(bookmarks, volumes)
    private val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)
    private val granted = VolumeId("content://com.android.externalstorage.documents/tree/1234-ABCD%3AROMs")

    @Test
    fun `a bookmark of a card that is out is listed as it was saved`() =
        runTest {
            val folder = card.root().child("ROMs")
            bookmarks.add(folder, "ROMs")

            assertEquals(listOf(folder to "ROMs"), observe().first().map { it.folder to it.name })
        }

    @Test
    fun `a bookmark in a folder granted by hand moves to its card once that can be read`() =
        runTest {
            val saved = FsPath.root(granted).child("GBA")
            bookmarks.add(saved, "GBA")
            assertEquals(listOf(saved), observe().first().map { it.folder })

            volumes.mount(card, InMemoryProvider())

            assertEquals(listOf(card.root().child("ROMs").child("GBA")), observe().first().map { it.folder })
        }
}
