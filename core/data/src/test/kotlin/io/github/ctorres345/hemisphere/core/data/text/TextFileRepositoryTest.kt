package io.github.ctorres345.hemisphere.core.data.text

import android.database.sqlite.SQLiteFullException
import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.StreamFault
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.Volume
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** On storage that puts one file in the place of another in one step, and on storage that has no such step. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34])
class TextFileRepositoryTest(
    private val replaces: Boolean,
) {
    private val memory =
        InMemoryProvider(idAddressed = !replaces).apply { capabilities = capabilities.copy(replace = replaces) }
    private val root = FsPath.root(FakeVolumeRepository.TEST_VOLUME, idAddressed = !replaces)
    private val volumes = FakeVolumeRepository(memory, root)
    private val claims = Claims()
    private val saves = PrivateFiles(RuntimeEnvironment.getApplication(), "text-saves")
    private val journal = SaveJournal(saves)
    private val file = root.child("game.cfg")

    private fun TestScope.repository() =
        ProviderTextFiles(volumes, claims, journal, StandardTestDispatcher(testScheduler))

    private suspend fun names(): List<String> =
        memory
            .list(root)
            .toList()
            .flatMap { (it as FsResult.Ok).value }
            .map { it.name }
            .sorted()

    private fun textOf(path: FsPath) = memory.bytesOf(path)?.decodeToString()

    private fun version(text: String) = text.encodeToByteArray().version()

    private fun failed(error: FsError) = FileWriteResult.Failed(error)

    /** Nothing but the original, whole, and nothing left to settle. */
    private suspend fun assertUntouched() {
        assertEquals("old", textOf(file))
        assertEquals(listOf("game.cfg"), names())
        assertEquals(emptyList<PendingSave>(), journal.all())
    }

    @Test
    fun `a save takes the place of the file it was opened from and leaves nothing beside it`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            val read = (repository().read(file, MAX) as FsResult.Ok).value
            assertEquals("old", read.bytes.decodeToString())
            assertFalse(read.readOnly)

            val saved = repository().write(file, "new".encodeToByteArray(), read.version)

            assertEquals(FileWriteResult.Written(version("new")), saved)
            assertEquals("new", textOf(file))
            assertEquals(listOf("game.cfg"), names())
            assertEquals(emptyList<PendingSave>(), journal.all())
        }

    @Test
    fun `a path that carries the entry's own id is saved too`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            val entry = (memory.stat(file) as FsResult.Ok).value
            val withId = root.child(entry.name, entry.ref)

            assertEquals(
                FileWriteResult.Written(version("new")),
                repository().write(withId, "new".encodeToByteArray(), version("old")),
            )
            assertEquals("new", textOf(file))
        }

    @Test
    fun `full storage, a failed write and a failed close leave the original`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            val new = "new".encodeToByteArray()

            memory.setCapacity(root.volume, 4)
            assertEquals(failed(FsError.NoSpace), repository().write(file, new, version("old")))
            assertUntouched()
            memory.setCapacity(root.volume, null)

            for (fault in listOf(StreamFault.Write, StreamFault.Close)) {
                memory.failNextStream(fault)
                assertTrue(repository().write(file, new, version("old")) is FileWriteResult.Failed)
                assertUntouched()
            }
        }

    @Test
    fun `a step that fails while the new file gets its name leaves the original`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            memory.failNext(if (replaces) FsCall.Replace else FsCall.Rename, FsError.AccessDenied)

            assertEquals(
                failed(FsError.AccessDenied),
                repository().write(file, "new".encodeToByteArray(), version("old")),
            )
            assertUntouched()
        }

    @Test
    fun `a file that somebody changed or removed is not written over`() =
        runTest {
            memory.putFile(file, "theirs".encodeToByteArray())
            assertEquals(FileWriteResult.Changed, repository().write(file, "mine".encodeToByteArray(), version("old")))
            assertEquals("theirs", textOf(file))

            memory.delete(file)
            assertEquals(FileWriteResult.Changed, repository().write(file, "mine".encodeToByteArray(), version("old")))
            assertEquals(emptyList<String>(), names())
        }

    @Test
    fun `without a version the text takes the place of whatever is there, or of nothing`() =
        runTest {
            assertTrue(repository().write(file, "a".encodeToByteArray(), version = null) is FileWriteResult.Written)
            assertTrue(repository().write(file, "b".encodeToByteArray(), version = null) is FileWriteResult.Written)
            assertEquals("b", textOf(file))
            assertEquals(listOf("game.cfg"), names())
        }

    @Test
    fun `a new file never takes a name that is there`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            assertEquals(failed(FsError.AlreadyExists), repository().create(file, "new".encodeToByteArray()))
            assertUntouched()
        }

    @Test
    fun `a file that a job uses is not saved over`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            claims.isBusy = true
            assertEquals(FileWriteResult.InUse, repository().write(file, "new".encodeToByteArray(), version("old")))
            assertUntouched()
        }

    @Test
    fun `when the app cannot tell which files its jobs use nothing is saved`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            claims.fails = true
            assertEquals(
                failed(FsError.InternalStorageFull),
                repository().write(file, "new".encodeToByteArray(), version("old")),
            )
            assertUntouched()
        }

    @Test
    fun `a file opens also when a save of it cannot be settled yet`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            journal.add(PendingSave("1", file, version("new")))
            claims.fails = true
            assertEquals("old", (repository().read(file, MAX) as FsResult.Ok).value.bytes.decodeToString())
            assertEquals(1, journal.all().size)
        }

    @Test
    fun `a file that changes while the new text is written is not replaced`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            val stall = memory.stallNext(FsCall.OpenWrite)
            val save = async { repository().write(file, "new".encodeToByteArray(), version("old")) }
            stall.awaitReached()
            memory.putFile(file, "theirs".encodeToByteArray())
            stall.release()
            assertEquals(FileWriteResult.Changed, save.await())
            assertEquals("theirs", textOf(file))
            assertEquals(listOf("game.cfg"), names())
        }

    @Test
    fun `a link is not saved over`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            memory.links += file
            assertTrue((repository().read(file, MAX) as FsResult.Ok).value.readOnly)
            assertEquals(
                failed(FsError.ReadOnly),
                repository().write(file, "new".encodeToByteArray(), version("old")),
            )
            assertUntouched()
        }

    @Test
    fun `a pulled card is told apart from a removed file`() =
        runTest {
            assertEquals(FsResult.Err(FsError.NotFound), repository().read(file, MAX))
            volumes.unmount(root.volume)
            assertEquals(FsResult.Err(FsError.VolumeUnavailable), repository().read(file, MAX))
            assertEquals(
                failed(FsError.VolumeUnavailable),
                repository().write(file, "new".encodeToByteArray(), version("old")),
            )
        }

    @Test
    fun `a file above the limit is refused, also when its size is not known before`() =
        runTest {
            memory.putFile(file, ByteArray(MAX + 1))
            assertEquals(FsResult.Err(FsError.FileTooLarge), repository().read(file, MAX))
            assertEquals(FsResult.Err(FsError.FileTooLarge), memory.readAll(file, MAX, size = null))
            memory.putFile(file, ByteArray(MAX))
            assertTrue(repository().read(file, MAX) is FsResult.Ok)
        }

    @Test
    fun `a file on storage that can only be read opens read only`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            val volume = volumes.observeVolumes().first().single()
            volumes.mount(volume.copy(access = Volume.Access.ReadOnly), memory)
            assertTrue((repository().read(file, MAX) as FsResult.Ok).value.readOnly)
        }

    @Test
    fun `a save ends even when its caller goes away`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            val stall = memory.stallNext(FsCall.OpenWrite)
            val save = launch { repository().write(file, "new".encodeToByteArray(), version("old")) }
            stall.awaitReached()
            save.cancel()
            stall.release()
            save.join()
            assertEquals("new", textOf(file))
            assertEquals(listOf("game.cfg"), names())
        }

    /** What a crash leaves at each step, and what [TextFileRepository.settle] makes of it. */
    @Test
    fun `a save that a crash cut short is settled`() =
        runTest {
            val save = PendingSave("1", file, version("new"))
            val old = "old".encodeToByteArray()
            val new = "new".encodeToByteArray()

            suspend fun settled(vararg left: Pair<FsPath, ByteArray>): Map<String, String?> {
                names().forEach { memory.delete(root.child(it)) }
                left.forEach { (path, bytes) -> memory.putFile(path, bytes) }
                assertTrue(journal.add(save))
                assertTrue(repository().settle(root.volume))
                assertEquals(emptyList<PendingSave>(), journal.all())
                return names().associateWith { textOf(root.child(it)) }
            }

            val original = mapOf<String, String?>("game.cfg" to "old")
            assertEquals("before the temp file", original, settled(file to old))
            assertEquals("temp file half written", original, settled(file to old, save.temp to new))
            assertEquals("original moved away", original, settled(save.backup to old, save.temp to new))
            assertEquals("original moved away, no temp", original, settled(save.backup to old))
            assertEquals("in place", mapOf("game.cfg" to "new"), settled(file to new, save.backup to old))
            assertEquals(
                "in place, but not what was written",
                mapOf("game.cfg" to "ne", "game (2).cfg" to "old"),
                settled(file to "ne".encodeToByteArray(), save.backup to old),
            )
            assertEquals(
                "another app took the name",
                mapOf("game.cfg" to "theirs", "game (2).cfg" to "old"),
                settled(file to "theirs".encodeToByteArray(), save.backup to old, save.temp to new),
            )
        }

    @Test
    fun `a save on a card that is out waits, and one that cannot get its original back keeps both files`() =
        runTest {
            val save = PendingSave("1", file, version("new"))
            memory.putFile(save.backup, "old".encodeToByteArray())
            memory.putFile(save.temp, "new".encodeToByteArray())
            journal.add(save)

            memory.failNext(FsCall.Rename, FsError.AccessDenied)
            assertFalse(repository().settle(root.volume))
            assertEquals("old", textOf(save.backup))
            assertEquals("new", textOf(save.temp))

            val volume = volumes.observeVolumes().first().single()
            volumes.unmount(root.volume)
            assertFalse(repository().settle(root.volume))
            volumes.mount(volume, memory)

            val settledByOpening = repository().read(file, MAX) as FsResult.Ok
            assertEquals("old", settledByOpening.value.bytes.decodeToString())
            assertEquals(listOf("game.cfg"), names())
        }

    @Test
    fun `a card pulled while a save is settled keeps the save for later`() =
        runTest {
            val save = PendingSave("1", file, version("new"))
            memory.putFile(save.backup, "old".encodeToByteArray())
            memory.putFile(save.temp, "new".encodeToByteArray())
            journal.add(save)
            val volume = volumes.observeVolumes().first().single()
            var isIn = true
            val pulled =
                object : FileSystemProvider by memory {
                    override suspend fun stat(path: FsPath): FsResult<Entry> =
                        if (isIn) memory.stat(path).also { isIn = false } else FsResult.Err(FsError.NotFound)
                }
            volumes.mount(volume, pulled)
            assertFalse(repository().settle(root.volume))
            assertEquals(1, journal.all().size)

            volumes.mount(volume, memory)
            assertTrue(repository().settle(root.volume))
            assertEquals("old", textOf(file))
            assertEquals(listOf("game.cfg"), names())
        }

    @Test
    fun `an entry of the journal that says nothing useful is passed over`() =
        runTest {
            memory.putFile(file, "old".encodeToByteArray())
            listOf("", "abc", "abc\n", "\nabc").forEachIndexed { i, entry ->
                assertTrue(saves.write("bad$i", entry.encodeToByteArray()))
            }
            assertEquals(emptyList<PendingSave>(), journal.all())
            assertTrue(repository().read(file, MAX) is FsResult.Ok)
        }

    @Test
    fun `a folder is not a text file`() =
        runTest {
            memory.addFolder(file, *emptyArray<Entry>())
            assertEquals(FsResult.Err(FsError.Unsupported), repository().read(file, MAX))
            assertTrue(repository().write(file, ByteArray(1), FileVersion("x")) !is FileWriteResult.Written)
        }

    private class Claims : FileClaims {
        var isBusy = false
        var fails = false

        override suspend fun <T : Any> claim(
            path: FsPath,
            block: suspend () -> T,
        ): T? {
            if (fails) throw SQLiteFullException("database or disk is full")
            return if (isBusy) null else block()
        }
    }

    companion object {
        private const val MAX = 100_000

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "replaces={0}")
        fun storages(): List<Boolean> = listOf(true, false)
    }
}
