package io.github.ctorres345.hemisphere.core.domain.details

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.model.FileFacts
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GetFileFactsUseCaseTest {
    private val home = FsPath.root(FakeVolumeRepository.TEST_VOLUME)
    private val getFacts =
        GetFileFactsUseCase { FileFacts.Picture(width = 4, height = 3).takeIf { _ -> it.entry.name == "photo.jpg" } }

    @Test
    fun `the facts are those of the file asked for`() =
        runTest {
            assertEquals(FileFacts.Picture(4, 3), getFacts(LocatedEntry(home, file("photo.jpg"))))
            assertNull(getFacts(LocatedEntry(home, file("notes.txt"))))
        }
}
