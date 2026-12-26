package io.github.ctorres345.hemisphere.core.jobs.extract

import io.github.ctorres345.hemisphere.core.archive.ArchivePasswords
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryScratchSpace
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.RoomJobQueue
import io.github.ctorres345.hemisphere.core.jobs.archiveOpener
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyJobRunner
import io.github.ctorres345.hemisphere.core.jobs.copy.CopySizes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.root
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.needsPassword
import io.github.ctorres345.hemisphere.core.jobs.onlyJob
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.insideArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.util.Base64

/** Jobs that read an archive with a password (HEM-135): they wait for it, and it is saved nowhere. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LockedArchiveJobTest {
    private val kit = CopyTestKit()
    private val archive = root.child("game.zip")
    private val folder = root.child("game")
    private val extract = JobRequest(JobKind.Extract, listOf(archive), root, newName = "game")
    private val copy = JobRequest(JobKind.Copy, listOf(archive.insideArchive().child("a.txt")), folder)
    private val right = ArchivePassword("secret")
    private val text = "a.txt\n".repeat(20)

    init {
        kit.memory.putFile(archive, Base64.getDecoder().decode(LOCKED_ZIP))
    }

    @After
    fun tearDown() = kit.close()

    /** The app from its start on: it knows no password yet. */
    private inner class RunOfTheApp {
        private val opener = archiveOpener(MemoryScratchSpace(), ArchivePasswords())
        private val sizes = CopySizes(CopyTestKit.CHUNK, CopyTestKit.CHECKPOINT)
        private val oldFiles = kit.jobs.oldFiles(kit.volumes)
        private val runners: Map<JobKind, JobRunner> =
            mapOf(
                JobKind.Extract to ExtractJobRunner(kit.volumes, oldFiles, opener, Dispatchers.IO, sizes),
                JobKind.Copy to
                    CopyJobRunner(kit.volumes, oldFiles, opener, Dispatchers.IO, sizes.chunk, sizes.checkpoint),
            )
        val queue: RoomJobQueue = kit.jobs.queue(runners, volumes = kit.volumes)

        suspend fun unlock(password: ArchivePassword) = opener.unlock(kit.memory, archive, password)
    }

    private fun textOf(file: FsPath) = String(checkNotNull(kit.memory.bytesOf(file)))

    @Test
    fun `an extraction waits for the password, and writes nothing before it has the right one`() =
        runBlocking<Unit> {
            val app = RunOfTheApp()
            val id = app.queue.enqueue(extract).id()
            app.queue.awaitStatus(id, JobStatus.Paused)
            assertTrue(app.queue.onlyJob().needsPassword)

            assertEquals(FsResult.Err(FsError.PasswordNeeded), app.unlock(ArchivePassword("wrong")))
            app.queue.resume(id)
            app.queue.awaitStatus(id, JobStatus.Paused)
            assertTrue(app.queue.onlyJob().needsPassword)
            assertEquals(listOf("game.zip"), kit.names(root))

            assertEquals(FsResult.Ok(Unit), app.unlock(right))
            app.queue.resume(id)
            app.queue.awaitStatus(id, JobStatus.Done)
            assertEquals(text, textOf(folder.child("a.txt")))
        }

    @Test
    fun `after a restart of the app a copy out of a locked archive asks again`() =
        runBlocking<Unit> {
            kit.memory.addFolder(folder)
            val before = RunOfTheApp()
            before.unlock(right)
            val id = kit.jobs.saved(copy, JobStatus.Paused)

            val app = RunOfTheApp()
            app.queue.resume(id)
            app.queue.awaitStatus(id, JobStatus.Paused)
            assertTrue(app.queue.onlyJob().needsPassword)
            assertEquals(emptyList<String>(), kit.names(folder))

            app.unlock(right)
            app.queue.resume(id)
            app.queue.awaitStatus(id, JobStatus.Done)
            assertEquals(text, textOf(folder.child("a.txt")))
        }

    @Test
    fun `the password is in no table of the database and in no log`() =
        runBlocking<Unit> {
            val app = RunOfTheApp()
            val id = app.queue.enqueue(extract).id()
            app.queue.awaitStatus(id, JobStatus.Paused)
            app.unlock(ArchivePassword("secret2"))
            app.unlock(right)
            app.queue.resume(id)
            app.queue.awaitStatus(id, JobStatus.Done)

            val saved = everythingSaved()
            assertTrue(saved, "game.zip" in saved)
            assertFalse(saved, right.text in saved)
            assertFalse(ShadowLog.getLogs().any { right.text in "${it.msg}${it.throwable}" })
            assertFalse(right.text in right.toString())
        }

    /** Each value in each table of `state.db`. */
    private fun everythingSaved(): String {
        val database = kit.jobs.database.openHelper.readableDatabase
        val tables = database.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { it.allText() }
        return tables.joinToString("\n") { table ->
            database.query("SELECT * FROM `$table`").use { it.allText() }.joinToString()
        }
    }

    private fun android.database.Cursor.allText(): List<String> =
        buildList {
            while (moveToNext()) {
                repeat(
                    columnCount,
                ) { column -> add(runCatching { getString(column) }.getOrNull().orEmpty()) }
            }
        }

    private companion object {
        /** `a.txt`, locked with "secret" by Info-ZIP: Java makes no locked zip. */
        const val LOCKED_ZIP =
            "UEsDBBQACQAIAMNZml1lsnQYFwAAAHgAAAAFABwAYS50eHRVVAkAA36hL2t+oS9rdXgLAAEEAAAAAAQAAAAAVGu2M5kbl5ul" +
                "+HwOqT2kaYAT7mCbhstQSwcIZbJ0GBcAAAB4AAAAUEsBAh4DFAAJAAgAw1maXWWydBgXAAAAeAAAAAUAGAAAAAAAAQAAAKSB" +
                "AAAAAGEudHh0VVQFAAN+oS9rdXgLAAEEAAAAAAQAAAAAUEsFBgAAAAABAAEASwAAAGYAAAAAAA=="
    }
}
