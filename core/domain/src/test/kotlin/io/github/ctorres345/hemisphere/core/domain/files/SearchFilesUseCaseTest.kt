package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.AppHomeVolume
import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.LockedFolders
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.ContinuationInterceptor

@OptIn(ExperimentalCoroutinesApi::class) // advanceUntilIdle
class SearchFilesUseCaseTest {
    private val dispatcher = StandardTestDispatcher()
    private val background = StandardTestDispatcher(dispatcher.scheduler)
    private val settings = FakeSettingsRepository()
    private val jobs = FakeJobQueue()
    private val provider = InMemoryProvider()
    private val home = FsPath.root(FakeVolumeRepository.TEST_VOLUME)
    private val download = home.child("Download")
    private val roms = download.child("ROMs")
    private val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)
    private val seen = mutableListOf<SearchResults>()
    private var volumes = FakeVolumeRepository(provider)

    init {
        provider.addFolder(home, folder("Download"), folder("Music"), file("racer.txt"))
        provider.addFolder(download, folder("ROMs"), file("Racer 10.zip"), file("Racer 2.zip"), file("other.zip"))
        provider.addFolder(roms, file("Pocket Racer.gba"), folder("Racers"))
        provider.addFolder(roms.child("Racers"), file("notes.txt"))
        provider.addFolder(home.child("Music"), file("song.mp3"))
    }

    private fun TestScope.search(
        text: String = "racer",
        within: FsPath? = home,
    ): Job {
        val locks = GetFolderLockUseCase(LockedFolders(LockedFolders.API_R), volumes)
        val useCase = SearchFilesUseCase(volumes, locks, jobs, settings, background)
        return launch { useCase(NameQuery(text), within).collect { seen += it } }
    }

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher, testBody = block)

    private fun SearchResults.paths() = found.map { it.path.segments.joinToString("/") }

    private fun paths() = seen.last().paths()

    private fun serve(served: FileSystemProvider) {
        volumes = FakeVolumeRepository(served)
    }

    private fun mountCard(vararg names: String) {
        val served = InMemoryProvider().apply { addFolder(card.root(), *names.map { file(it) }.toTypedArray()) }
        volumes.mount(card, served)
    }

    /** Queues [request] and ends it, after [change] did in the folders what it would do. */
    private suspend fun runJob(
        request: JobRequest,
        change: suspend () -> Unit,
    ) {
        jobs.enqueue(request)
        change()
        jobs.setState(
            jobs
                .observe()
                .value
                .last()
                .copy(status = JobStatus.Done),
        )
    }

    @Test
    fun `a folder and all below it are searched, the nearest first and each in the order of its list`() =
        test {
            val job = search(within = download)
            advanceUntilIdle()
            job.cancel()

            val expected =
                listOf(
                    "Download/Racer 2.zip",
                    "Download/Racer 10.zip",
                    "Download/ROMs/Racers",
                    "Download/ROMs/Pocket Racer.gba",
                )
            assertEquals(expected, paths())
            assertEquals(SearchResults(seen.last().found, complete = true), seen.last())
            assertEquals(
                download,
                seen
                    .last()
                    .found
                    .first()
                    .folder,
            )
        }

    @Test
    fun `the first results show while the search goes on`() =
        test {
            val job = search()
            val stalls = List(2) { provider.stallNext(FsCall.List) }
            stalls.first().release()
            advanceUntilIdle()

            assertEquals(listOf("racer.txt"), paths())
            assertFalse(seen.last().complete)

            stalls.last().release()
            advanceUntilIdle()
            job.cancel()
            assertEquals(5, paths().size)
            assertTrue(seen.last().complete)
        }

    @Test
    fun `cancelling it stops the search, as a new letter or Back does`() =
        test {
            val job = search()
            val stall = List(2) { provider.stallNext(FsCall.List) }
            stall.first().release()
            advanceUntilIdle()

            job.cancel()
            stall.last().release()
            advanceUntilIdle()

            assertEquals(2, provider.listCalls)
            assertEquals(1, seen.size)
        }

    @Test
    fun `a folder that cannot be read is skipped, and what was read of it stays`() =
        test {
            val inParts = InMemoryProvider(batchSize = 2)
            inParts.addFolder(home, folder("A"), folder("B"))
            inParts.addFolder(home.child("A"), file("racer 1"), file("racer 2"), file("racer 3"))
            inParts.addFolder(home.child("B"), file("racer 4"))
            inParts.failNext(home.child("A"), FsError.Io("disk"), failAfterBatches = 1)
            serve(inParts)

            val job = search()
            advanceUntilIdle()
            job.cancel()

            assertEquals(listOf("A/racer 1", "A/racer 2", "B/racer 4"), paths())
            assertTrue(seen.last().complete)
        }

    @Test
    fun `the app's own files and private folders are neither found nor entered`() =
        test {
            val android = home.child("Android")
            provider.addFolder(home, folder("Android"), folder(".Trash-hemisphere"))
            provider.addFolder(home.child(".Trash-hemisphere"), file("data in trash"))
            provider.addFolder(android, folder("data"), folder("media"))
            provider.addFolder(android.child("data"), file("data.db"))
            provider.addFolder(android.child("media"), file("data.jpg"))
            settings.setShowHiddenFiles(true)

            val job = search("data")
            advanceUntilIdle()
            job.cancel()

            assertEquals(listOf("Android/media/data.jpg"), paths())
        }

    @Test
    fun `a link to a folder is found but not entered, unless the search starts there`() =
        test {
            val withLink =
                object : FileSystemProvider by provider {
                    override suspend fun isLink(path: FsPath) = path == roms
                }
            serve(withLink)

            val fromAbove = search("ro")
            advanceUntilIdle()
            fromAbove.cancel()
            assertEquals(listOf("Download/ROMs"), paths())

            val inside = search("racer", within = roms)
            advanceUntilIdle()
            inside.cancel()
            assertEquals(listOf("Download/ROMs/Racers", "Download/ROMs/Pocket Racer.gba"), paths())
        }

    @Test
    fun `hidden files and what hidden folders hold follow the switch, also during the search`() =
        test {
            provider.addFolder(home, folder(".cache"), file(".racer"), file("racer.txt"))
            provider.addFolder(home.child(".cache"), file("racer.tmp"))
            val job = search()
            advanceUntilIdle()
            assertEquals(listOf("racer.txt"), paths())

            settings.setShowHiddenFiles(true)
            advanceUntilIdle()
            assertEquals(listOf(".racer", "racer.txt", ".cache/racer.tmp"), paths())

            settings.setShowHiddenFiles(false)
            advanceUntilIdle()
            job.cancel()
            assertEquals(listOf("racer.txt"), paths())
        }

    @Test
    fun `too many results stop the search at the limit, which says so`() =
        test {
            val more = SearchFilesUseCase.MAX_RESULTS + 5
            provider.addFolder(roms, *Array(more) { file("racer $it") })

            val job = search()
            advanceUntilIdle()

            assertEquals(SearchFilesUseCase.MAX_RESULTS, seen.last().found.size)
            assertTrue(seen.last().limited)

            runJob(JobRequest(JobKind.Trash, listOf(roms))) { provider.addFolder(download, file("racer.zip")) }
            advanceUntilIdle()
            job.cancel()
            assertEquals(listOf("racer.txt", "Download/racer.zip"), paths())
            assertFalse(seen.last().limited)
        }

    @Test
    fun `a rename, a move and a delete change the results, without a new search`() =
        test {
            val job = search()
            advanceUntilIdle()
            val before = provider.listCalls

            val renamed = roms.child("Racers")
            runJob(JobRequest(JobKind.Rename, listOf(renamed), newName = "Old racers")) {
                provider.rename(renamed, "Old racers")
            }
            runJob(JobRequest(JobKind.Trash, listOf(home.child("racer.txt")))) {
                provider.delete(home.child("racer.txt"))
            }
            runJob(JobRequest(JobKind.Move, listOf(download.child("Racer 2.zip")), destination = home.child("Music"))) {
                provider.move(download.child("Racer 2.zip"), home.child("Music").child("Racer 2.zip"))
            }
            advanceUntilIdle()
            job.cancel()

            val expected =
                listOf(
                    "Download/Racer 10.zip",
                    "Download/ROMs/Old racers",
                    "Download/ROMs/Pocket Racer.gba",
                    "Music/Racer 2.zip",
                )
            assertEquals(expected, paths())
            assertTrue("read ${provider.listCalls - before} folders", provider.listCalls - before <= 7)
        }

    @Test
    fun `every storage is searched except the app's own folder, and one that needs access`() =
        test {
            mountCard("Racer on card.gba")
            val own = Volume(AppHomeVolume, "App", Volume.Kind.Internal)
            volumes.mount(own, InMemoryProvider().apply { addFolder(own.root(), file("racer")) })
            val locked = Volume(VolumeId("locked"), "USB", Volume.Kind.Usb, access = Volume.Access.NeedsGrant)
            volumes.mount(locked, InMemoryProvider().apply { addFolder(locked.root(), file("racer")) })

            val job = search(within = null)
            advanceUntilIdle()
            job.cancel()

            assertEquals(
                setOf(home.volume, card.id),
                seen
                    .last()
                    .found
                    .map { it.folder.volume }
                    .toSet(),
            )
            assertEquals(6, paths().size)
        }

    @Test
    fun `a card that is pulled takes its results along, and brings them back`() =
        test {
            mountCard("Racer on card.gba")
            val job = search(within = null)
            advanceUntilIdle()

            volumes.unmount(card.id)
            advanceUntilIdle()
            assertFalse("Racer on card.gba" in paths())
            assertEquals(setOf(card.id), seen.last().gone)

            mountCard("Racer on card.gba")
            advanceUntilIdle()
            job.cancel()
            assertTrue("Racer on card.gba" in paths())
            assertEquals(emptySet<VolumeId>(), seen.last().gone)
        }

    @Test
    fun `50,000 files are searched off the main thread and with few updates, so that the screen keeps up`() =
        test {
            val large = InMemoryProvider(batchSize = 100)
            val folders = List(50) { "Folder $it" }
            large.addFolder(home, *folders.map { folder(it) }.toTypedArray())
            val files = Array(1_000) { file(if (it == 500) "Racer.gba" else "file $it.bin") }
            folders.forEach { large.addFolder(home.child(it), *files) }
            val readOn = mutableSetOf<ContinuationInterceptor?>()
            serve(
                object : FileSystemProvider by large {
                    override fun list(dir: FsPath) =
                        large.list(dir).onEach { readOn += currentCoroutineContext()[ContinuationInterceptor] }
                },
            )

            val job = search()
            advanceUntilIdle()
            job.cancel()

            assertEquals(50, seen.last().found.size)
            assertTrue(seen.last().complete)
            assertTrue("${seen.size} updates", seen.size <= folders.size + 1)
            assertEquals(setOf<ContinuationInterceptor?>(background), readOn)
        }
}
