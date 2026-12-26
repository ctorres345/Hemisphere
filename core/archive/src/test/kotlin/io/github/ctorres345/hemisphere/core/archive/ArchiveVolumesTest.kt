package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.RandomAccessOpener
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryScratchSpace
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.insideArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import net.lingala.zip4j.model.enums.CompressionMethod
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveVolumesTest {
    private val memory = InMemoryProvider()
    private val real = FakeVolumeRepository(memory)
    private val file = real.homeFolder().child("game.zip")
    private val inside = file.insideArchive()
    private val scratch = MemoryScratchSpace()
    private val passwords = ArchivePasswords()
    private val opened = mutableListOf<SeekableSource>()
    private val archives =
        object : Archives {
            override fun open(
                type: ArchiveType,
                source: SeekableSource,
                name: String,
                password: ArchivePassword?,
                refuses: (String) -> Boolean,
            ) = allArchives(scratch).open(type, source.also(opened::add), name, password, refuses)
        }
    private val volumes =
        ArchiveVolumes(real, ArchiveOpener(archives, RandomAccessOpener(scratch), passwords, Dispatchers.IO)) {
            it ==
                "mine"
        }

    private fun put(vararg items: Item) = memory.putFile(file, archiveOf(ArchiveType.Zip, items.toList()))

    private suspend fun listed(dir: FsPath): FsResult<List<String>> =
        when (val provider = volumes.providerFor(dir.volume)) {
            is FsResult.Err -> {
                provider
            }

            is FsResult.Ok -> {
                when (val batch = provider.value.list(dir).single()) {
                    is FsResult.Err -> batch
                    is FsResult.Ok -> FsResult.Ok(batch.value.map { it.name })
                }
            }
        }

    private fun provider(dir: FsPath) = (volumes.providerFor(dir.volume) as FsResult.Ok).value

    @Test
    fun `folders are listed and the archive is read once and closed`() =
        runBlocking {
            put(Item("a/b/c", byteArrayOf(1)), Item("d"), Item("mine"))

            assertEquals(FsResult.Ok(listOf("a", "d")), listed(inside))
            assertEquals(FsResult.Ok(listOf("b")), listed(inside.child("a")))
            assertEquals(FsResult.Ok(listOf("c")), listed(inside.child("a").child("b")))
            assertEquals(FsResult.Err(FsError.NotFound), listed(inside.child("x")))
            assertEquals(FsResult.Err(FsError.Unsupported), listed(inside.child("d")))
            assertEquals(Entry.Kind.Folder, (provider(inside).stat(inside) as FsResult.Ok).value.kind)
            assertEquals(1, opened.size)
            assertFalse(opened.single().isOpen)
        }

    @Test
    fun `a file is read, and the archive closed with it`() =
        runBlocking {
            put(Item("a", byteArrayOf(1, 2)))

            val source = (provider(inside).openRead(inside.child("a")) as FsResult.Ok).value
            assertTrue(opened.last().isOpen)
            assertArrayEquals(byteArrayOf(1, 2), source.use { it.readBytes() })
            assertFalse(opened.last().isOpen)
            assertEquals(FsResult.Err(FsError.NotFound), provider(inside).openRead(inside.child("x")))
            assertEquals(FsResult.Err(FsError.Unsupported), provider(inside).openRead(inside))
        }

    @Test
    fun `an archive that changed is read again, and one that is gone has nothing`() =
        runBlocking {
            put(Item("a"))
            listed(inside)

            put(Item("a"), Item("b"))
            assertEquals(FsResult.Ok(listOf("a", "b")), listed(inside))

            memory.delete(file)
            assertEquals(FsResult.Err(FsError.NotFound), listed(inside))
            real.unmount(file.volume)
            assertEquals(FsResult.Err(FsError.VolumeUnavailable), listed(inside))
        }

    @Test
    fun `an archive that is damaged is not read again and again`() =
        runBlocking {
            memory.putFile(file, byteArrayOf(1))

            repeat(3) { assertEquals(FsResult.Err(FsError.Damaged), listed(inside)) }
            assertEquals(1, opened.size)
        }

    @Test(timeout = 20_000)
    fun `an archive with 10,000 files in 100 folders is listed at once, and read only once`() =
        runBlocking {
            put(*Array(10_000) { Item("folder ${it % 100}/file $it", byteArrayOf(1)) })

            assertEquals(100, (listed(inside) as FsResult.Ok).value.size)
            repeat(100) { assertEquals(100, (listed(inside.child("folder $it")) as FsResult.Ok).value.size) }
            assertEquals(1, opened.size)
        }

    @Test
    fun `nothing inside can be changed`() =
        runBlocking {
            put(Item("a"))

            assertEquals(FsResult.Err(FsError.ReadOnly), provider(inside).delete(inside.child("a")))
            assertEquals(FsResult.Err(FsError.ReadOnly), provider(inside).createDirectory(inside.child("b")))
            assertEquals(FsResult.Err(FsError.ReadOnly), provider(inside).rename(inside.child("a"), "b"))
        }

    @Test
    fun `an archive whose reader is stopped as it opens is closed`() =
        runBlocking {
            put(Item("a"))
            val opener = ArchiveOpener(archives, RandomAccessOpener(scratch), passwords, Dispatchers.IO)

            // The names are looked at when all is read, so nothing stops the opening itself any more.
            launch(Dispatchers.Default) {
                val reader = currentCoroutineContext().job
                val result = opener.open(memory, file, refuses = { false.also { reader.cancel() } })
                // It can be done before this coroutine waits for it. Then the archive does reach it.
                (result as? FsResult.Ok)?.value?.close()
            }.join()

            assertFalse(opened.single().isOpen)
        }

    @Test
    fun `a locked archive opens once its password is known, and one that takes its place needs its own`() =
        runBlocking {
            val opener = ArchiveOpener(archives, RandomAccessOpener(scratch), passwords, Dispatchers.IO)
            val files = listOf(Triple("a", byteArrayOf(1), ZipLock.Aes))
            memory.putFile(file, lockedZipOf(files))
            assertEquals(FsResult.Err(FsError.PasswordNeeded), listed(inside))

            assertEquals(FsResult.Err(FsError.PasswordNeeded), opener.unlock(memory, file, ArchivePassword("wrong")))
            assertEquals(FsResult.Err(FsError.PasswordNeeded), listed(inside))
            assertEquals(FsResult.Ok(Unit), opener.unlock(memory, file, ArchivePassword(PASSWORD)))
            assertEquals(FsResult.Ok(listOf("a")), listed(inside))
            assertArrayEquals(byteArrayOf(1), readOf("a"))
            assertTrue(opened.none { it.isOpen })

            memory.putFile(file, lockedZipOf(files + files.map { it.copy(first = "b") }, password = "other"))
            assertEquals(FsResult.Err(FsError.PasswordNeeded), listed(inside))
            memory.putFile(file, byteArrayOf(1, 2, 3))
            assertEquals(FsResult.Err(FsError.PasswordNeeded), opener.unlock(memory, file, ArchivePassword(PASSWORD)))
            memory.delete(file)
            assertEquals(FsResult.Err(FsError.NotFound), opener.unlock(memory, file, ArchivePassword(PASSWORD)))
        }

    @Test
    fun `a wrong password is found out also behind the start of files that are only locked`() =
        runBlocking {
            val opener = ArchiveOpener(archives, RandomAccessOpener(scratch), passwords, Dispatchers.IO)
            val films = real.homeFolder().child("films.7z")
            val film = ByteArray(3 * 1024 * 1024) { it.toByte() }
            memory.putFile(films, lockedSevenZipOf(film))

            assertEquals(FsResult.Err(FsError.PasswordNeeded), opener.unlock(memory, films, ArchivePassword("wrong")))
            assertEquals(FsResult.Ok(Unit), opener.unlock(memory, films, ArchivePassword(PASSWORD)))

            // One in 256 gets past the check byte of an old zip, so many are tried.
            memory.putFile(file, lockedZipOf(listOf(Triple("film", film, ZipLock.Old)), CompressionMethod.STORE))
            val wrong = (0 until 1500).map { opener.unlock(memory, file, ArchivePassword("wrong $it")) }
            assertEquals(setOf(FsResult.Err(FsError.PasswordNeeded)), wrong.toSet())
            assertEquals(FsResult.Ok(Unit), opener.unlock(memory, file, ArchivePassword(PASSWORD)))
            assertTrue(opened.none { it.isOpen })
        }

    private suspend fun readOf(name: String) =
        (provider(inside).openRead(inside.child(name)) as FsResult.Ok).value.use { it.readBytes() }
}
