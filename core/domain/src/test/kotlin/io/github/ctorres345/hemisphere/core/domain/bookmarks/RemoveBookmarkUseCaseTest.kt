package io.github.ctorres345.hemisphere.core.domain.bookmarks

import io.github.ctorres345.hemisphere.core.fs.PrimaryVolume
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.testing.FakeBookmarkRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoveBookmarkUseCaseTest {
    private val bookmarks = FakeBookmarkRepository()
    private val music = FsPath.root(PrimaryVolume).child("Music")

    @Test
    fun `only the chosen bookmark goes`() =
        runTest {
            bookmarks.add(music, "Music")
            bookmarks.add(music.child("Rock"), "Rock")

            RemoveBookmarkUseCase(bookmarks)(bookmarks.observe().first().first())

            assertEquals(listOf("Rock"), bookmarks.observe().first().map { it.name })
        }
}
