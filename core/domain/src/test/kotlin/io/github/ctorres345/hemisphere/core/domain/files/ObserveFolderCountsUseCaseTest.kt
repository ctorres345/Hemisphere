package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class) // advanceUntilIdle
class ObserveFolderCountsUseCaseTest {
    private val dispatcher = StandardTestDispatcher()
    private val settings = FakeSettingsRepository()
    private val home = FsPath.root(FakeVolumeRepository.TEST_VOLUME)
    private val roms = home.child("ROMs")
    private val saves = home.child("Saves")
    private val jobs = FakeJobQueue()
    private val shown = MutableStateFlow(emptyList<FsPath>())
    private val resumed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val seen = mutableListOf<FolderCount>()
    private val provider =
        InMemoryProvider().apply {
            addFolder(home, folder("ROMs"), folder("Saves"))
            addFolder(roms, file("a.gba"), file("b.gba"), folder("Hacks"))
            addFolder(saves)
        }

    private fun counting(block: suspend TestScope.() -> Unit) =
        runTest(dispatcher) {
            val useCase = ObserveFolderCountsUseCase(FakeVolumeRepository(provider, home), jobs, settings, dispatcher)
            val job = launch { useCase(shown, resumed).collect { seen += it } }
            advanceUntilIdle()
            block()
            job.cancel()
        }

    private fun TestScope.show(vararg folders: FsPath) {
        shown.value = folders.toList()
        advanceUntilIdle()
    }

    @Test
    fun `counts files and folders of each folder shown, once`() =
        counting {
            show(roms, saves)
            assertEquals(listOf(FolderCount(roms, 3), FolderCount(saves, 0)), seen)

            show(saves)
            show(roms, saves)
            assertEquals(2, seen.size)
        }

    @Test
    fun `the app's own Trash folder is not counted`() =
        counting {
            provider.addFolder(roms.child(InternalEntries.TRASH_FOLDER))
            show(roms)
            assertEquals(listOf(FolderCount(roms, 3)), seen)
        }

    @Test
    fun `a folder that cannot be read has no count`() =
        counting {
            show(home.child("gone"), roms)
            assertEquals(listOf(FolderCount(home.child("gone"), null), FolderCount(roms, 3)), seen)
        }

    @Test
    fun `a folder scrolled away while it is read is dropped, and counted when it comes back`() =
        counting {
            val slow = provider.stallNext(FsCall.ChildNames)
            show(roms)
            show(saves)
            slow.release()
            advanceUntilIdle()
            assertEquals(listOf(FolderCount(saves, 0)), seen)

            show(roms)
            assertEquals(FolderCount(roms, 3), seen.last())
        }

    @Test
    fun `a folder still on screen is not read from the start again when others scroll in`() =
        counting {
            val slow = provider.stallNext(FsCall.ChildNames)
            show(roms)
            show(saves, roms)
            assertEquals(emptyList<FolderCount>(), seen)

            slow.release()
            advanceUntilIdle()
            assertEquals(listOf(FolderCount(roms, 3), FolderCount(saves, 0)), seen)
        }

    @Test
    fun `coming back to the app reads a half-read folder from the start`() =
        counting {
            provider.stallNext(FsCall.ChildNames)
            show(roms)
            resumed.emit(Unit)
            advanceUntilIdle()
            assertEquals(listOf(FolderCount(roms, 3)), seen)
        }

    @Test
    fun `a job that ends counts again only the folder it touched`() =
        counting {
            show(roms, saves)
            seen.clear()
            jobs.enqueue(JobRequest(JobKind.CreateFolder, listOf(saves.child("New"))))
            provider.addFolder(saves, folder("New"))
            advanceUntilIdle()
            assertEquals(emptyList<FolderCount>(), seen)

            jobs.observe().value.forEach { jobs.setState(it.copy(status = JobStatus.Done)) }
            advanceUntilIdle()
            assertEquals(listOf(FolderCount(saves, 1)), seen)
        }

    @Test
    fun `a folder copied onto one of the same name is counted again, and the folders next to it are not`() =
        counting {
            show(roms, saves)
            seen.clear()
            val elsewhere = FsPath.root(VolumeId("sd")).child("ROMs")
            jobs.enqueue(JobRequest(JobKind.Copy, listOf(elsewhere), destination = roms.parent()))
            provider.addFolder(roms, file("merged.gba"))

            jobs.observe().value.forEach { jobs.setState(it.copy(status = JobStatus.Done)) }
            advanceUntilIdle()
            assertEquals(listOf(FolderCount(roms, 1)), seen)
        }

    @Test
    fun `coming back to the app counts the folders on screen again`() =
        counting {
            show(roms)
            provider.addFolder(roms, file("only.gba"))
            resumed.emit(Unit)
            advanceUntilIdle()
            assertEquals(FolderCount(roms, 1), seen.last())
        }

    @Test
    fun `hidden files are counted only while they are shown, and the folders on screen follow the switch`() =
        counting {
            provider.addFolder(saves, file(".thumbs"), folder(".old"), file("a.sav"))
            show(saves)
            assertEquals(listOf(FolderCount(saves, 1)), seen)

            settings.setShowHiddenFiles(true)
            advanceUntilIdle()
            assertEquals(FolderCount(saves, 3), seen.last())

            settings.setShowHiddenFiles(false)
            advanceUntilIdle()
            assertEquals(FolderCount(saves, 1), seen.last())
        }
}
