package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.fs.AppHomeVolume
import io.github.ctorres345.hemisphere.core.fs.PrimaryVolume
import io.github.ctorres345.hemisphere.core.fs.StorageAccess
import io.github.ctorres345.hemisphere.core.fs.WriteMode
import io.github.ctorres345.hemisphere.core.fs.appHomeVolumes
import io.github.ctorres345.hemisphere.core.jobs.JobsTestKit
import io.github.ctorres345.hemisphere.core.jobs.RoomJobQueue
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.archiveOpener
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyJobRunner
import io.github.ctorres345.hemisphere.core.jobs.copy.CopySizes
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoJobRunner
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoTrash
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.StorageAccessState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Trash on internal storage through the app's real volumes: the fakes list capabilities of their own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InternalStorageTrashTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val volumes by lazy {
        val appFiles = temp.newFolder("files")
        appFiles.resolve("home").mkdirs()
        appHomeVolumes(appFiles, temp.newFolder("storage"), Granted, Dispatchers.IO)
    }
    private val provider by lazy { (volumes.providerFor(PrimaryVolume) as FsResult.Ok).value }
    private val root = FsPath.root(PrimaryVolume)
    private val jobs = JobsTestKit()
    private val support by lazy { TrashSupport(volumes) }
    private val queue by lazy { newQueue() }

    private fun newQueue(): RoomJobQueue {
        val oldFiles = jobs.oldFiles(volumes)
        val undoTrash = UndoTrash(jobs.locks, support, jobs.database.trash())
        val sizes = CopySizes(CHUNK, CHUNK.toLong())
        return jobs.queue(
            mapOf(
                JobKind.Trash to TrashJobRunner(volumes, jobs.locks, support, jobs.database),
                JobKind.Restore to RestoreJobRunner(volumes, jobs.locks, support, oldFiles, jobs.database),
                JobKind.Copy to
                    CopyJobRunner(
                        volumes,
                        oldFiles,
                        archiveOpener(),
                        Dispatchers.IO,
                        CHUNK,
                        CHUNK.toLong(),
                    ),
                JobKind.Undo to UndoJobRunner(volumes, undoTrash, oldFiles, jobs.database, Dispatchers.IO, sizes),
            ),
            volumes = volumes,
        )
    }

    private val photo = root.child("holiday.jpg")

    @Before
    fun setUp() = runBlocking { write(photo, "sun") }

    @After
    fun tearDown() = jobs.close()

    private suspend fun write(
        path: FsPath,
        text: String,
    ) = (provider.openWrite(path, WriteMode.Create) as FsResult.Ok).value.use { it.write(text.toByteArray()) }

    /** What the file at [path] holds; null when there is none. */
    private suspend fun read(path: FsPath): String? =
        (provider.openRead(path) as? FsResult.Ok)?.value?.use { String(it.readBytes()) }

    private suspend fun awaitDone(id: JobId) {
        val end =
            withTimeout(TIMEOUT_MS) {
                queue.observe().first { list -> list.any { it.id == id && it.status.isFinished } }
            }.first { it.id == id }
        assertEquals(JobStatus.Done, end.status)
    }

    private suspend fun run(request: JobRequest): JobId = queue.enqueue(request).id().also { awaitDone(it) }

    private suspend fun trashIds(): List<String> =
        jobs.database
            .trash()
            .onVolume(PrimaryVolume.value)
            .map { it.trashName }

    private suspend fun itemFolder(): FsPath = TrashFolder(provider, root).idFolder(trashIds().single())

    private suspend fun trashedPhoto(): String? = read(itemFolder().child("holiday.jpg"))

    @Test
    fun `internal storage has Trash, and so do the app's own files`() =
        runBlocking {
            assertTrue(support.hasTrash(PrimaryVolume))
            assertTrue(support.hasTrash(AppHomeVolume))
        }

    @Test
    fun `a deleted file is in Trash, and Undo and Restore each bring it back`() =
        runBlocking {
            val delete = JobRequest(JobKind.Trash, listOf(photo))

            val deleted = run(delete)
            assertNull(read(photo))
            assertEquals("sun", trashedPhoto())
            awaitDone(checkNotNull(queue.undo(deleted)).id())
            assertEquals("sun", read(photo))

            run(delete)
            assertNull(read(photo))
            run(JobRequest(JobKind.Restore, listOf(itemFolder())))
            assertEquals("sun", read(photo))
        }

    @Test
    fun `Replace puts the old file in Trash`() =
        runBlocking {
            val newer = root.child("New").child("holiday.jpg")
            provider.createDirectory(root.child("New"))
            write(newer, "rain")

            val copy = JobRequest(JobKind.Copy, listOf(newer), root)
            val id = queue.enqueue(copy).id()
            queue.answer(id, ConflictChoice.Replace, applyToAll = true)
            awaitDone(id)

            assertEquals("rain", read(photo))
            assertEquals("sun", trashedPhoto())
        }

    @Test
    fun `internal storage where the Trash folder cannot be made has no Trash`() =
        runBlocking {
            write(root.child(".Trash-hemisphere"), "a file in its place")

            assertFalse(support.hasTrash(PrimaryVolume))
            assertEquals("sun", read(photo))
        }

    private object Granted : StorageAccess {
        override val state = MutableStateFlow(StorageAccessState.Granted)

        override fun refresh() = Unit

        override fun onPermissionResult(
            granted: Boolean,
            canAskAgain: Boolean,
        ) = Unit
    }

    private companion object {
        const val CHUNK = 4
        const val TIMEOUT_MS = 10_000L
    }
}
