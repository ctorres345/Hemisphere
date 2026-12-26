package io.github.ctorres345.hemisphere.core.domain.details

import io.github.ctorres345.hemisphere.core.domain.files.GetFolderLockUseCase
import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.LockedFolders
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MeasureItemsUseCaseTest {
    private val provider = InMemoryProvider()
    private val home = FsPath.root(FakeVolumeRepository.TEST_VOLUME)
    private val roms = home.child("ROMs")
    private val android = home.child("Android")

    init {
        provider.addFolder(home, folder("ROMs"), folder("Android"), file("notes.txt", size = 5))
        provider.addFolder(roms, folder("GBA"), file("a.zip", size = 100), file(".hidden", size = 20))
        provider.addFolder(roms.child("GBA"), file("b.gba", size = 1_000))
        provider.addFolder(android, folder("data"), folder("media"))
        provider.addFolder(android.child("data"), file("secret", size = 7))
    }

    private fun TestScope.measure(
        vararg items: Entry,
        served: FileSystemProvider = provider,
    ) = FakeVolumeRepository(served).let { volumes ->
        val lock = GetFolderLockUseCase(LockedFolders(LockedFolders.API_R), volumes)
        MeasureItemsUseCase(volumes, lock, StandardTestDispatcher(testScheduler))(items.map { LocatedEntry(home, it) })
    }

    @Test
    fun `a folder is measured by all that is in it, hidden files too`() =
        runTest {
            assertEquals(
                ItemsTotal(files = 3, folders = 1, bytes = 1_120, complete = true),
                measure(folder("ROMs")).last(),
            )
        }

    @Test
    fun `a selection is counted with what its folders hold`() =
        runTest {
            assertEquals(
                ItemsTotal(files = 4, folders = 2, bytes = 1_125, complete = true),
                measure(folder("ROMs"), file("notes.txt", size = 5)).last(),
            )
        }

    @Test
    fun `what Android keeps private is left out, and it says so`() =
        runTest {
            assertEquals(
                ItemsTotal(files = 0, folders = 1, bytes = 0, leavesOutPrivate = true, complete = true),
                measure(folder("Android")).last(),
            )
        }

    @Test
    fun `a folder that cannot be read is left out, and it says so`() =
        runTest {
            provider.failNext(FsCall.List, FsError.AccessDenied)

            assertEquals(ItemsTotal(leavesOutUnread = true, complete = true), measure(folder("ROMs")).last())
        }

    @Test
    fun `a folder that is a link is not looked into`() =
        runTest {
            val linked =
                object : FileSystemProvider by provider {
                    override suspend fun isLink(path: FsPath) = path.name == "GBA"
                }

            assertEquals(120, measure(folder("ROMs"), served = linked).last().bytes)
        }

    @Test
    fun `the total shows before the count is done`() =
        runTest {
            assertFalse(measure(folder("ROMs")).first().complete)
        }
}
