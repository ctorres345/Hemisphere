package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryScratchSpace
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.util.concurrent.CancellationException

/** Scratch files, and files opened through a copy in one. */
class ScratchSpaceTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val content = ByteArray(200_000) { (it % 251).toByte() }
    private val file = FsPath.root(VolumeId("v")).child("a")
    private val provider = InMemoryProvider().apply { putFile(file, content) }

    @Test
    fun `a scratch file keeps its bytes while open and never has a name`() {
        val folder = temp.root.resolve("scratch")
        val scratch = LocalScratchSpace(folder)

        assertTrue(scratch.free() > 0)
        scratch.create().use {
            it.writeAll(ByteBuffer.wrap(content))
            it.position(100)
            val read = ByteBuffer.allocate(10)
            it.read(read)
            assertArrayEquals(content.copyOfRange(100, 110), read.array())
            assertEquals(emptyList<String>(), folder.list().orEmpty().toList())
        }
    }

    private suspend fun open(
        scratch: ScratchSpace,
        ensureActive: () -> Unit = {},
    ) = RandomAccessOpener(scratch).open(provider, file, ensureActive)

    private fun FsResult<SeekableSource>.bytes() =
        (this as FsResult.Ok).value.use { Channels.newInputStream(it).readBytes() }

    @Test
    fun `a file is copied only where the storage cannot seek`() =
        runTest {
            val scratch = MemoryScratchSpace()
            assertArrayEquals(content, open(scratch).bytes())
            assertEquals(0, scratch.files.size)

            provider.capabilities = provider.capabilities.copy(randomAccess = false)

            assertArrayEquals(content, open(scratch).bytes())
            assertTrue(scratch.files.none { it.isOpen })
        }

    @Test
    fun `no room for the copy means that internal storage is full, known before or not`() =
        runTest {
            provider.capabilities = provider.capabilities.copy(randomAccess = false)
            val small = MemoryScratchSpace(room = 100_000)
            val surprising = MemoryScratchSpace(room = 100_000, claimsFreeSpace = true)

            assertEquals(FsResult.Err(FsError.InternalStorageFull), open(small))
            assertEquals(0, small.files.size)
            assertEquals(FsResult.Err(FsError.InternalStorageFull), open(surprising))
            assertTrue(surprising.files.none { it.isOpen })
        }

    @Test
    fun `a missing file is not found, copied or not`() =
        runTest {
            provider.capabilities = provider.capabilities.copy(randomAccess = false)
            provider.delete(file)

            assertEquals(FsResult.Err(FsError.NotFound), open(MemoryScratchSpace()))
        }

    @Test
    fun `a stop ends the copy and leaves nothing`() =
        runTest {
            provider.capabilities = provider.capabilities.copy(randomAccess = false)
            val scratch = MemoryScratchSpace()
            var parts = 0

            val stopped =
                runCatching { open(scratch) { if (++parts == 2) throw CancellationException("stopped") } }

            assertThrows(CancellationException::class.java) { stopped.getOrThrow() }
            assertTrue(scratch.files.single().written in 1 until content.size)
            assertTrue(scratch.files.none { it.isOpen })
        }
}
