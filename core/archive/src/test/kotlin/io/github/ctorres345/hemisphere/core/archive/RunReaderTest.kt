package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.ScratchSpace
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryScratchSpace
import io.github.ctorres345.hemisphere.core.model.FsError
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

/** How often files that are packed together are unpacked, and what is kept for later. */
class RunReaderTest {
    /** Two runs of files called "0a", "0b" and so on; [opened] has each time a file was unpacked. */
    private class Runs(
        vararg sizes: Int,
    ) : FileRuns {
        override val runs =
            sizes.mapIndexed { run, size ->
                List(size) { ArchiveEntry("$run${'a' + it}", ArchiveEntry.Kind.File, SIZE.toLong()) }
            }
        val opened = mutableListOf<String>()

        fun file(path: String) = runs.flatten().first { it.path == path }

        override fun open(file: ArchiveEntry): InputStream {
            opened += file.path
            return bytesOf(file.path).inputStream()
        }

        override fun close() = Unit
    }

    private fun Runs.reader(scratch: ScratchSpace) = RunReader(runs.flatten(), this, scratch)

    /** Reads the files at [paths] in that order, where nothing that was read before is wanted again. */
    private fun RunReader.readInOrder(
        runs: Runs,
        vararg paths: String,
    ) = paths.forEachIndexed { index, path ->
        val later = paths.drop(index + 1)
        assertArrayEquals(bytesOf(path), read(runs.file(path)) { it.path in later }.use { it.readBytes() })
    }

    @Test
    fun `files in their own order are never kept`() {
        val scratch = MemoryScratchSpace()
        val runs = Runs(3, 2)

        runs.reader(scratch).readInOrder(runs, "0a", "0b", "0c", "1a", "1b")

        assertEquals(listOf("0a", "0b", "0c", "1a", "1b"), runs.opened)
        assertEquals(0, scratch.files.size)
    }

    @Test
    fun `files in another order are still unpacked once`() {
        val runs = Runs(4)

        runs.reader(MemoryScratchSpace()).readInOrder(runs, "0d", "0b", "0a", "0c")

        assertEquals(listOf("0a", "0b", "0c", "0d"), runs.opened)
    }

    @Test
    fun `going back and forth between two runs unpacks each once`() {
        val runs = Runs(3, 3)

        runs.reader(MemoryScratchSpace()).readInOrder(runs, "0a", "1a", "0b", "1b", "0c", "1c")

        assertEquals(listOf("0a", "0b", "0c", "1a", "1b", "1c"), runs.opened)
    }

    @Test
    fun `what is not wanted later is not kept`() {
        val scratch = MemoryScratchSpace()
        val runs = Runs(4)

        runs.reader(scratch).readInOrder(runs, "0d", "0b")

        assertEquals(SIZE.toLong(), scratch.files.single().written)
    }

    @Test
    fun `without room for all, the files still come out right`() {
        // Room for what is packed and one file more.
        val scratch = MemoryScratchSpace(room = 5L * SIZE)
        val runs = Runs(4)

        runs.reader(scratch).readInOrder(runs, "0d", "0c", "0b", "0a")

        assertTrue(scratch.files.single().written <= 3L * SIZE)
    }

    @Test
    fun `scratch space that fills up all the same is no failure`() {
        val scratch = MemoryScratchSpace(room = SIZE + 1L, claimsFreeSpace = true)
        val runs = Runs(4)

        runs.reader(scratch).readInOrder(runs, "0d", "0c", "0b", "0a")
    }

    @Test
    fun `room is used again once all that was kept is read`() {
        val scratch = MemoryScratchSpace(room = 5L * SIZE)
        val runs = Runs(2, 2)

        runs.reader(scratch).readInOrder(runs, "0b", "0a", "1b", "1a")

        assertEquals(listOf("0a", "0b", "1a", "1b"), runs.opened)
        assertEquals(2L * SIZE, scratch.files.single().written)
    }

    @Test
    fun `without room, files in the opposite order are given up before it takes hours`() {
        val runs = Runs(50)
        val none = MemoryScratchSpace(room = 0)
        val last = RunReader(runs.runs.flatten(), runs, none, maxAgain = 0)

        val failure =
            assertThrows(FsErrorException::class.java) {
                last.readInOrder(
                    runs,
                    *runs.runs
                        .single()
                        .map { it.path }
                        .reversed()
                        .toTypedArray(),
                )
            }

        assertEquals(FsError.InternalStorageFull, failure.error)
        assertTrue("${runs.opened.size}", runs.opened.size in 4..10)
    }

    @Test
    fun `a run that was never started is not unpacked for later`() {
        val scratch = MemoryScratchSpace()
        val runs = Runs(2, 2)

        runs.reader(scratch).readInOrder(runs, "1a", "1b", "0a", "0b")

        assertEquals(listOf("1a", "1b", "0a", "0b"), runs.opened)
        assertEquals(0, scratch.files.size)
    }

    @Test
    fun `room is left only for the files still to come`() {
        val memory = MemoryScratchSpace(room = 6L * SIZE)
        val runs = Runs(5)
        // The files are written to the same storage.
        val scratch =
            object : ScratchSpace by memory {
                override fun free() = memory.free() - 3L * SIZE
            }

        runs.reader(scratch).readInOrder(runs, "0a", "0b", "0c", "0e", "0d")

        assertEquals(listOf("0a", "0b", "0c", "0d", "0e"), runs.opened)
    }

    private companion object {
        const val SIZE = 100_000

        fun bytesOf(path: String) = ByteArray(SIZE) { (it * 31 + path.hashCode()).toByte() }
    }
}
