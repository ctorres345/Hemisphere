package io.github.ctorres345.hemisphere.core.domain.details

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.time.Instant

class ReadChecksumsUseCaseTest {
    private val memory = InMemoryProvider()
    private val home = FsPath.root(FakeVolumeRepository.TEST_VOLUME)
    private val rom = home.child("game.gba")

    private fun TestScope.checksumsOf(
        path: FsPath,
        provider: FileSystemProvider = memory,
    ) = ReadChecksumsUseCase(FakeVolumeRepository(provider), StandardTestDispatcher(testScheduler))(path)

    @Test
    fun `a file has the checksums that other tools give`() =
        runTest {
            memory.putFile(rom, "123456789".toByteArray())

            val done = checksumsOf(rom).last() as ChecksumProgress.Done

            assertEquals(
                mapOf(
                    ChecksumKind.Crc32 to "cbf43926",
                    ChecksumKind.Md5 to "25f9e794323b453885f5181f1b624d0b",
                    ChecksumKind.Sha1 to "f7c3bc1d808e04732adf679965ccc34ca7ae3441",
                    ChecksumKind.Sha256 to "15e2b0d3c33891ebb0f1ef609ec419420c20e320ce94c65fbc8c3312448eb225",
                ),
                done.checksums.values,
            )
        }

    @Test
    fun `an empty file has checksums, with the zeros in front`() =
        runTest {
            memory.putFile(rom, ByteArray(0))

            val done = checksumsOf(rom).last() as ChecksumProgress.Done

            assertEquals("00000000", done.checksums.values[ChecksumKind.Crc32])
            assertEquals("d41d8cd98f00b204e9800998ecf8427e", done.checksums.values[ChecksumKind.Md5])
        }

    @Test
    fun `a file of 30 GB says how far it is and is never held in memory`() =
        runTest {
            val huge = ServedProvider(size = 30L * 1024 * 1024 * 1024) { Endless() }

            val seen = checksumsOf(rom, huge).first { it is ChecksumProgress.Reading && it.read > 1024 * 1024 }

            assertEquals(30L * 1024 * 1024 * 1024, (seen as ChecksumProgress.Reading).total)
        }

    @Test
    fun `a stop closes the file`() =
        runTest {
            val stream = Endless()

            checksumsOf(rom, ServedProvider(size = Long.MAX_VALUE) { stream }).first()

            assertTrue(stream.closed)
        }

    @Test
    fun `a file that is written to while it is read has changed`() =
        runTest {
            val served = ServedProvider(size = 9) { "123456789".byteInputStream() }
            served.afterRead = { it.copy(modified = Instant.ofEpochSecond(2)) }

            assertEquals(ChecksumProgress.Changed, checksumsOf(rom, served).last())
        }

    @Test
    fun `a file that grows while it is read has changed, and is not read for ever`() =
        runTest {
            val served = ServedProvider(size = 9) { Endless() }

            assertEquals(ChecksumProgress.Changed, checksumsOf(rom, served).last())
        }

    @Test
    fun `a file cut short while it is read has changed`() =
        runTest {
            val served = ServedProvider(size = 9) { "1234".byteInputStream() }

            assertEquals(ChecksumProgress.Changed, checksumsOf(rom, served).last())
        }

    @Test
    fun `a read that breaks off says so`() =
        runTest {
            val served =
                ServedProvider(size = 9) {
                    object : InputStream() {
                        override fun read(): Int = throw IOException("gone")
                    }
                }

            assertEquals(ChecksumProgress.Failed(FsError.Io("gone")), checksumsOf(rom, served).last())
        }

    @Test
    fun `a missing file says so at once`() =
        runTest {
            assertEquals(listOf(ChecksumProgress.Failed(FsError.NotFound)), checksumsOf(rom).toList())
        }

    /** A stream with no end, for a file too big to make. */
    private class Endless : InputStream() {
        var closed = false

        override fun read(): Int = 0

        override fun read(
            bytes: ByteArray,
            start: Int,
            count: Int,
        ): Int = count

        override fun close() {
            closed = true
        }
    }

    /** Serves one file of [size] bytes, which is [afterRead] once it was opened. */
    private inner class ServedProvider(
        size: Long,
        private val content: () -> Source,
    ) : FileSystemProvider by memory {
        private var entry = Entry("game.gba", Entry.Kind.File, size, Instant.ofEpochSecond(1))
        var afterRead: (Entry) -> Entry = { it }

        override suspend fun stat(path: FsPath): FsResult<Entry> = FsResult.Ok(entry)

        override suspend fun openRead(
            path: FsPath,
            offset: Long,
        ): FsResult<Source> = FsResult.Ok(content()).also { entry = afterRead(entry) }
    }
}
