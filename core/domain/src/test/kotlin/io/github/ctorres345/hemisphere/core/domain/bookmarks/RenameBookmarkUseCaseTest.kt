package io.github.ctorres345.hemisphere.core.domain.bookmarks

import io.github.ctorres345.hemisphere.core.fs.PrimaryVolume
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.testing.FakeBookmarkRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RenameBookmarkUseCaseTest {
    private val bookmarks = FakeBookmarkRepository()
    private val music = FsPath.root(PrimaryVolume).child("Music")

    @Test
    fun `the name is saved without spaces around it, and the folder stays the same`() =
        runTest {
            bookmarks.add(music, "Music")

            RenameBookmarkUseCase(bookmarks)(bookmarks.observe().first().single(), " My songs ")

            assertEquals(listOf(music to "My songs"), bookmarks.observe().first().map { it.folder to it.name })
        }
}
