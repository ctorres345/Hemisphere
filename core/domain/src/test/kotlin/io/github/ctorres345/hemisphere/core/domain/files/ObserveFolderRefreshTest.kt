package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.ProviderRef
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.insideArchive
import io.github.ctorres345.hemisphere.core.testing.FakeFolderViewRepository
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A provider whose change signal the test sends by hand, and which counts the watches still open.
 * Listing and the rest come from an [InMemoryProvider].
 */
private class SignalledProvider(
    val memory: InMemoryProvider,
    watch: Boolean,
) : FileSystemProvider by memory {
    override val capabilities: Capabilities = memory.capabilities.copy(watch = watch)

    val signals = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    var openWatchers = 0
        private set
    var watchesStarted = 0
        private set

    override fun observe(dir: FsPath): Flow<Unit> =
        flow {
            openWatchers++
            watchesStarted++
            try {
                signals.collect { emit(it) }
            } finally {
                openWatchers--
            }
        }
}

@OptIn(ExperimentalCoroutinesApi::class) // advanceTimeBy, advanceUntilIdle, runCurrent
class ObserveFolderRefreshTest {
    private val dispatcher = StandardTestDispatcher()
    private val settings = FakeSettingsRepository()
    private val home = FsPath.root(FakeVolumeRepository.TEST_VOLUME)
    private val elsewhere = home.child("Elsewhere")
    private val jobs = FakeJobQueue()
    private val resumed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val seen = mutableListOf<Listing>()

    private fun provider(watch: Boolean) =
        SignalledProvider(
            InMemoryProvider().apply {
                addFolder(home, file("b"), folder("Elsewhere"))
                addFolder(elsewhere)
            },
            watch,
        )

    /** Collects [home] and reads it once; the caller cancels the returned job. */
    private fun TestScope.collect(provider: SignalledProvider): Job {
        val useCase =
            ObserveFolderUseCase(
                FakeVolumeRepository(provider, home),
                FakeFolderViewRepository(),
                jobs,
                settings,
                dispatcher,
            )
        val job = launch { useCase(home, resumed).collect { seen += it } }
        advanceUntilIdle()
        assertEquals(1, provider.memory.listCalls)
        seen.clear()
        return job
    }

    private fun Listing.names() = entries.map { it.name }

    @Test
    fun `five change signals inside 300 ms relist once, complete and in the saved order`() =
        runTest(dispatcher) {
            val provider = provider(watch = true)
            val job = collect(provider)

            provider.memory.putFile(home.child("a"), byteArrayOf())
            repeat(5) {
                provider.signals.emit(Unit)
                advanceTimeBy(50)
            }
            advanceUntilIdle()

            assertEquals(2, provider.memory.listCalls)
            assertEquals(listOf(listOf("Elsewhere", "a", "b")), seen.map { it.names() })
            assertTrue(seen.single().complete)
            job.cancel()
        }

    @Test
    fun `signals more than 300 ms apart relist each time`() =
        runTest(dispatcher) {
            val provider = provider(watch = true)
            val job = collect(provider)

            provider.signals.emit(Unit)
            advanceTimeBy(400)
            provider.signals.emit(Unit)
            advanceUntilIdle()

            assertEquals(3, provider.memory.listCalls)
            job.cancel()
        }

    @Test
    fun `a folder that keeps changing relists every 2 s, and once more when it goes quiet`() =
        runTest(dispatcher) {
            val provider = provider(watch = true)
            val job = collect(provider)

            repeat(50) {
                provider.signals.emit(Unit)
                advanceTimeBy(100)
            }
            runCurrent()
            assertEquals(1 + 2, provider.memory.listCalls)

            advanceUntilIdle()
            assertEquals(1 + 3, provider.memory.listCalls)
            job.cancel()
        }

    @Test
    fun `a job that finishes in a busy folder relists it at once`() =
        runTest(dispatcher) {
            val provider = provider(watch = true)
            val job = collect(provider)
            enqueueRename()
            repeat(3) {
                provider.signals.emit(Unit)
                advanceTimeBy(100)
            }
            assertEquals(1, provider.memory.listCalls)

            jobs.finishAll()
            provider.signals.emit(Unit)
            runCurrent()

            assertEquals(2, provider.memory.listCalls)
            job.cancel()
        }

    @Test
    fun `a job's relist also covers the changes before it`() =
        runTest(dispatcher) {
            val provider = provider(watch = true)
            val job = collect(provider)
            enqueueRename()
            repeat(3) {
                provider.signals.emit(Unit)
                advanceTimeBy(if (it < 2) 100 else 50)
            }

            jobs.finishAll()
            runCurrent()
            assertEquals(2, provider.memory.listCalls)

            advanceUntilIdle()
            assertEquals(2, provider.memory.listCalls)
            job.cancel()
        }

    @Test
    fun `a job that finishes while the folder is read has it read once more after that`() =
        runTest(dispatcher) {
            val provider = provider(watch = true)
            val job = collect(provider)
            enqueueRename()
            val slowRead = provider.memory.stallNext(FsCall.List)
            provider.signals.emit(Unit)
            advanceUntilIdle()
            assertEquals(2, provider.memory.listCalls)

            jobs.finishAll()
            advanceUntilIdle()
            assertEquals(2, provider.memory.listCalls)
            slowRead.release()
            advanceUntilIdle()

            assertEquals(3, provider.memory.listCalls)
            job.cancel()
        }

    @Test
    fun `a cancelled job relists after a wait, so its clean-up is seen`() =
        runTest(dispatcher) {
            val provider = provider(watch = false)
            val job = collect(provider)
            enqueueRename()

            jobs.finishAll(JobStatus.Cancelled)
            runCurrent()
            assertEquals(1, provider.memory.listCalls)
            provider.memory.putFile(home.child("put back"), byteArrayOf())
            advanceUntilIdle()

            assertEquals(2, provider.memory.listCalls)
            assertTrue("put back" in seen.last().names())
            job.cancel()
        }

    @Test
    fun `without watch, a finished job relists its folder and not another folder`() =
        runTest(dispatcher) {
            val provider = provider(watch = false)
            val job = collect(provider)

            jobs.enqueue(JobRequest(JobKind.CreateFolder, listOf(elsewhere.child("New"))))
            jobs.finishAll()
            advanceUntilIdle()
            assertEquals(1, provider.memory.listCalls)

            jobs.enqueue(JobRequest(JobKind.Rename, listOf(home.child("b")), newName = "c"))
            runCurrent()
            assertEquals(1, provider.memory.listCalls)
            jobs.finishAll()
            advanceUntilIdle()

            assertEquals(2, provider.memory.listCalls)
            assertEquals(0, provider.watchesStarted)
            job.cancel()
        }

    @Test
    fun `a job that copies into the folder relists it when it finishes`() =
        runTest(dispatcher) {
            val provider = provider(watch = true)
            val job = collect(provider)

            jobs.enqueue(JobRequest(JobKind.Copy, listOf(elsewhere.child("x")), destination = home))
            jobs.finishAll()
            advanceUntilIdle()

            assertEquals(2, provider.memory.listCalls)
            job.cancel()
        }

    @Test
    fun `without watch the screen coming back relists, with watch it does not`() =
        runTest(dispatcher) {
            val noWatch = provider(watch = false)
            val first = collect(noWatch)
            resumed.emit(Unit)
            advanceUntilIdle()
            assertEquals(2, noWatch.memory.listCalls)
            first.cancel()

            val watching = provider(watch = true)
            val second = collect(watching)
            resumed.emit(Unit)
            advanceUntilIdle()
            assertEquals(1, watching.memory.listCalls)
            second.cancel()
        }

    @Test
    fun `cancelling the collector stops the watch`() =
        runTest(dispatcher) {
            val provider = provider(watch = true)
            val job = collect(provider)
            assertEquals(1, provider.openWatchers)

            job.cancel()
            advanceUntilIdle()

            assertEquals(0, provider.openWatchers)
        }

    @Test
    fun `a restore touches every folder on its volume, and none on another`() {
        val item =
            FsPath
                .root(VolumeId("sd"))
                .child(".Trash-hemisphere")
                .child("files")
                .child("aaaaaaaaaaa1")
        val restore = JobState(JobId(1), JobKind.Restore, JobStatus.Done, roots = listOf(item))

        assertTrue(restore.touches(FsPath.root(VolumeId("sd")).child("Docs")))
        assertFalse(restore.touches(FsPath.root(VolumeId("primary")).child("Docs")))
    }

    @Test
    fun `on an id-addressed volume a job touches the open folder whether or not the paths carry refs`() {
        val root = FsPath.root(VolumeId("tree"), idAddressed = true)
        val open = root.child("DCIM", ProviderRef("doc:1"))
        val photo = FsPath(open.volume, open.segments + "a.jpg", ProviderRef("doc:2"), idAddressed = true)
        val other = root.child("Music", ProviderRef("doc:3"))

        val rename = JobState(JobId(1), JobKind.Rename, JobStatus.Done, roots = listOf(photo))
        val copyIn =
            JobState(JobId(2), JobKind.Copy, JobStatus.Done, roots = listOf(other), destination = root.child("DCIM"))
        val moveAway =
            JobState(JobId(3), JobKind.Move, JobStatus.Done, roots = listOf(root.child("DCIM")), destination = other)
        val elsewhereOnly =
            JobState(JobId(4), JobKind.Copy, JobStatus.Done, roots = listOf(other.child("x")), destination = other)

        assertTrue(rename.touches(open))
        assertTrue(copyIn.touches(open))
        assertTrue(moveAway.touches(open.child("Camera", ProviderRef("doc:4"))))
        assertFalse(elsewhereOnly.touches(open))
    }

    @Test
    fun `a job that changes an archive touches the folders inside it`() {
        val sd = FsPath.root(VolumeId("sd"))
        val zip = sd.child("Games").child("a.zip")
        val inside = zip.insideArchive().child("saves")

        fun job(
            root: FsPath,
            into: FsPath? = null,
        ) = JobState(JobId(1), JobKind.Move, JobStatus.Done, roots = listOf(root), destination = into)

        assertTrue(job(zip, into = sd).touches(inside))
        assertTrue(job(sd.child("Games"), into = sd.child("Old")).touches(inside))
        assertTrue(job(sd.child("a.zip"), into = sd.child("Games")).touches(inside))
        assertFalse(job(sd.child("Music"), into = sd.child("Old")).touches(inside))
    }

    private suspend fun enqueueRename() =
        jobs.enqueue(JobRequest(JobKind.Rename, listOf(home.child("b")), newName = "c"))

    private fun FakeJobQueue.finishAll(status: JobStatus = JobStatus.Done) =
        observe().value.forEach { state: JobState -> setState(state.copy(status = status)) }
}
