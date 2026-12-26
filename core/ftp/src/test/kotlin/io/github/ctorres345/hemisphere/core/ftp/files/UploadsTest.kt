package io.github.ctorres345.hemisphere.core.ftp.files

import io.github.ctorres345.hemisphere.core.data.ftp.PendingUpload
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.StreamFault
import io.github.ctorres345.hemisphere.core.ftp.RunningFtp
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.IOException

/** [Uploads] when something goes wrong part-way, and what a killed app left. */
class UploadsTest {
    @get:Rule
    internal val ftp = RunningFtp()

    private val temp = Uploads.TEMP_PREFIX + "1"
    private val old = "$temp-old"
    private val upload get() = PendingUpload(ftp.folder.child(temp), ftp.folder.child("a"))

    @Before
    fun aFileIsThere() = ftp.put("a", "old")

    private fun receive(
        text: String = "new",
        meanwhile: () -> Unit = {},
    ): Refusal? {
        val folder = SharedFolder(ftp.folder, ftp.volumes)
        val changes = FolderChanges(folder, ftp.queue) { true }
        return runBlocking {
            ftp.uploads.receive(changes, listOf("a")) {
                it.write(text.toByteArray())
                meanwhile()
                true
            }
        }
    }

    private fun mount(): Boolean = runBlocking { ftp.uploads.onMount(ftp.root.volume) }

    private fun left(vararg files: String) {
        runBlocking { ftp.files.delete(ftp.folder.child("a")) }
        files.forEach { ftp.put(it, it) }
        ftp.journal.uploads.value = setOf(upload)
    }

    private fun assertSettled(vararg files: Pair<String, String>) {
        assertEquals(files.toMap(), ftp.names().associateWith { ftp.textOf(it) })
        assertEquals(emptySet<PendingUpload>(), ftp.journal.uploads.value)
    }

    @Test
    fun `a disk that is full keeps the old file`() {
        ftp.files.memory.failNextStream(StreamFault.Write)
        assertTrue(receive() is Refusal.Failed)
        assertSettled("a" to "old")
        // As Android says it.
        val full = { throw IOException("write failed: ENOSPC (No space left on device)") }
        assertEquals(Refusal.Failed(FsError.NoSpace), receive(meanwhile = full))
        assertSettled("a" to "old")
        ftp.files.memory.failNextStream(StreamFault.Close)
        assertTrue(receive() is Refusal.Failed)
        assertSettled("a" to "old")
        ftp.files.memory.failNext(FsCall.OpenWrite, FsError.NoSpace)
        assertEquals(Refusal.Failed(FsError.NoSpace), receive())
        assertSettled("a" to "old")
    }

    @Test
    fun `a rename that fails keeps the old file`() {
        ftp.files.memory.failNext(FsCall.Rename, FsError.AccessDenied)
        assertEquals(Refusal.Failed(FsError.AccessDenied), receive())
        assertSettled("a" to "old")
    }

    @Test
    fun `the old file gets its name back when the new one cannot take it`() {
        ftp.files.refusesName = { name -> (name == "a").also { if (it) ftp.files.refusesName = { false } } }
        assertEquals(Refusal.Failed(FsError.AccessDenied), receive())
        assertSettled("a" to "old")

        ftp.files.refusesName = { it == "a" }
        assertEquals(Refusal.Failed(FsError.AccessDenied), receive())
        assertEquals("nothing is lost", listOf("new", "old"), ftp.names().mapNotNull { ftp.textOf(it) }.sorted())
        ftp.files.refusesName = { false }
        assertTrue(mount())
        assertSettled("a" to "old")
    }

    @Test
    fun `what another app makes under the name during the upload stays`() {
        val delete = { runBlocking { ftp.files.delete(ftp.folder.child("a")) } }
        assertEquals(
            Refusal.Failed(FsError.AlreadyExists),
            receive {
                delete()
                ftp.put("a/inside", "x")
            },
        )
        assertEquals("x", ftp.textOf("a/inside"))

        delete()
        assertEquals(Refusal.Failed(FsError.AlreadyExists), receive { ftp.put("a", "theirs") })
        assertSettled("a" to "theirs")
    }

    @Test
    fun `a killed app's upload is deleted when its volume mounts`() {
        left("a", temp)
        assertTrue(mount())
        assertSettled("a" to "a")
    }

    @Test
    fun `the file an upload was replacing gets its name back`() {
        left(temp, old)
        assertTrue(mount())
        assertSettled("a" to old)
    }

    @Test
    fun `the replaced file goes when the new one had taken its name`() {
        left("a", old)
        assertTrue(mount())
        assertSettled("a" to "a")
    }

    @Test
    fun `a file made meanwhile under the name is kept, and so is the replaced one`() {
        left("a", "a (2)", temp, old)
        assertTrue(mount())
        assertSettled("a" to "a", "a (2)" to "a (2)", "a (3)" to old)
    }

    @Test
    fun `what cannot be put right now is tried again`() {
        left("a", temp)
        ftp.files.memory.failNext(FsCall.Delete, FsError.Io("busy"))
        assertFalse(mount())
        assertEquals(setOf(upload), ftp.journal.uploads.value)
        assertTrue(mount())
        assertSettled("a" to "a")
    }

    @Test
    fun `a card that is out keeps its uploads for later`() {
        left("a", temp)
        ftp.files.memory.failNext(FsCall.Stat, FsError.VolumeUnavailable)
        assertFalse(mount())
        assertEquals(setOf(upload), ftp.journal.uploads.value)
    }

    @Test
    fun `an upload that a job stands in the way of waits`() {
        left("a", temp)
        ftp.queue.use(ftp.folder.child("a"))
        assertFalse(mount())
        assertEquals(setOf("a", temp), ftp.names())
    }

    @Test
    fun `only the uploads of the volume that mounts are looked at`() {
        left("a", temp)
        assertTrue(runBlocking { ftp.uploads.onMount(VolumeId("other")) })
        assertEquals(setOf("a", temp), ftp.names())
    }
}
