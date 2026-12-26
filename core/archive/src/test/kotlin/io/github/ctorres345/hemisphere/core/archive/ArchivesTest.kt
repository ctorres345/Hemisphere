package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.archive.ArchiveEntry.Kind
import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.time.Instant
import java.util.zip.CRC32

/** The checks every format gets, on a made-up format: a new one needs no copy of these tests. */
class ArchivesTest {
    private var latestSource = MemoryChannel(ByteArray(ARCHIVE_SIZE))

    private fun open(
        entries: List<ArchiveEntry>,
        refuses: (String) -> Boolean = { false },
        read: (ArchiveEntry) -> InputStream = { error("not read") },
    ): FsResult<Archive> {
        val format =
            ArchiveFormat { source, _, _ ->
                object : ArchiveReader {
                    override val entries = entries

                    override fun read(
                        entry: ArchiveEntry,
                        isWantedLater: (ArchiveEntry) -> Boolean,
                    ) = read(entry)

                    override fun close() = source.close()
                }
            }
        latestSource = MemoryChannel(ByteArray(ARCHIVE_SIZE))
        return CheckedArchives { format }.open(ArchiveType.Zip, latestSource, "x", refuses = refuses)
    }

    private fun opened(vararg entries: ArchiveEntry): Archive = (open(entries.toList()) as FsResult.Ok).value

    private fun file(
        path: String,
        size: Long = 0,
        packed: Long? = null,
    ) = ArchiveEntry(path, Kind.File, size, packed)

    private fun Archive.names(vararg path: String) = list(path.toList())?.map { it.name }

    @Test
    fun `folders come from the paths, listed or not`() {
        val time = Instant.ofEpochSecond(1_000)
        val archive = opened(ArchiveEntry("a/", Kind.Folder, modified = time), file("a/b/one"), file("two", size = 5))

        assertEquals(listOf("a", "two"), archive.names())
        assertEquals(listOf("b"), archive.names("a"))
        assertEquals(listOf("one"), archive.names("a", "b"))
        assertEquals(Entry("a", Entry.Kind.Folder, modified = time), archive.entry(listOf("a")))
        assertEquals(Entry("two", Entry.Kind.File, size = 5), archive.entry(listOf("two")))
        assertNull(archive.entry(listOf("two", "x")))
        assertEquals(0, archive.leftOut.size)
    }

    @Test
    fun `a path that leads out of the folder is left out`() {
        val archive =
            opened(file("../up"), file("a/../../up"), file("a/.."), file("nul\u0000l"), file("ok"), file("..hidden"))

        assertEquals(listOf("ok", "..hidden"), archive.names())
        assertEquals(4, archive.leftOut.size)
    }

    @Test
    fun `an absolute path lands inside the folder`() {
        val archive = opened(file("/etc/hosts"), file("./a//b"))

        assertEquals(listOf("etc", "a"), archive.names())
        assertEquals(listOf("b"), archive.names("a"))
    }

    @Test
    fun `links and devices are left out, and so is what would go through a link`() {
        val archive = opened(ArchiveEntry("link", Kind.Special), file("link/file"))

        // `link` is a plain new folder here: nothing of the link itself is left to follow.
        assertEquals(Entry.Kind.Folder, archive.entry(listOf("link"))?.kind)
        assertEquals(1, archive.leftOut.size)
    }

    @Test
    fun `refused names are left out at any depth`() {
        val archive =
            (
                open(
                    listOf(file("a/bad"), file("bad/b"), file("c")),
                    refuses = { it == "bad" },
                ) as FsResult.Ok
            ).value

        assertEquals(listOf("c"), archive.names())
        assertEquals(2, archive.leftOut.size)
    }

    @Test
    fun `a file and a folder at one path keep the first`() {
        val folderOverFile = ArchiveEntry("a/", ArchiveEntry.Kind.Folder)
        val archive = opened(file("a"), file("a/b"), folderOverFile, file("c/d"), file("c"))

        assertEquals(Entry.Kind.File, archive.entry(listOf("a"))?.kind)
        assertEquals(Entry.Kind.Folder, archive.entry(listOf("c"))?.kind)
        assertEquals(listOf("a/b", "a/", "c"), archive.leftOut)
        assertNull("a file is no folder", archive.list(listOf("a")))
    }

    @Test
    fun `of two files at one path the last counts`() {
        val archive = opened(file("a", size = 1), file("a", size = 2))

        assertEquals(2L, archive.entry(listOf("a"))?.size)
        assertEquals(listOf("a"), archive.names())
    }

    @Test
    fun `too deep a path is left out`() {
        val deep = List(ArchiveTree.MAX_DEPTH) { "d" }.joinToString("/")
        val archive = opened(file(deep), file("$deep/d"))

        assertEquals(1, archive.leftOut.size)
    }

    @Test
    fun `a small device takes fewer files`() {
        val megabyte = 1024L * 1024

        assertTrue(ArchiveTree.maxNodes(128 * megabyte) < ArchiveTree.maxNodes(256 * megabyte))
        assertEquals(ArchiveTree.MAX_NODES, ArchiveTree.maxNodes(1024 * megabyte))
    }

    @Test
    fun `too many files are refused`() {
        val many = List(ArchiveTree.MAX_NODES.toInt() / 50 + 1) { file("$it/" + "d/".repeat(48) + "f") }

        assertEquals(FsResult.Err(FsError.Unsafe), open(many))
        assertFalse(latestSource.isOpen)
    }

    @Test
    fun `a bomb is refused, a large or a well packed archive is not`() {
        val gib = 1024L * 1024 * 1024
        assertEquals(FsResult.Err(FsError.Unsafe), open(listOf(file("a", gib), file("b", 1))))
        assertEquals(FsResult.Err(FsError.Unsafe), open(List(3) { file("$it", Long.MAX_VALUE) }))
        assertTrue(open(listOf(file("a", gib))) is FsResult.Ok)
    }

    @Test
    fun `files that share their packed bytes are refused`() {
        val packed = ARCHIVE_SIZE / 2L
        assertEquals(FsResult.Err(FsError.Unsafe), open(List(3) { file("$it", 1, packed) }))
        assertTrue(open(List(2) { file("$it", 1, packed) }) is FsResult.Ok)
    }

    @Test
    fun `a file gives its bytes only when they are as listed`() {
        val bytes = "hello".toByteArray()
        val sum = CRC32().apply { update(bytes) }.value

        fun read(
            size: Long,
            crc: Long?,
        ): ByteArray {
            val entry = ArchiveEntry("a", Kind.File, size, crc = crc)
            val archive = (open(listOf(entry), read = { bytes.inputStream() }) as FsResult.Ok).value
            return checkNotNull(archive.read(listOf("a"))).use { it.readBytes() }
        }
        assertArrayEquals(bytes, read(5, sum))
        assertArrayEquals(bytes, read(5, null))
        assertFailsAsDamaged { read(4, null) }
        assertFailsAsDamaged { read(6, null) }
        assertFailsAsDamaged { read(0, null) }
        assertFailsAsDamaged { read(5, sum + 1) }
    }

    @Test
    fun `a reader that breaks is a damaged archive`() {
        val entry = file("a", size = 1)
        listOf<Exception>(IllegalArgumentException(), IOException("block overrun")).forEach { failure ->
            val archive = (open(listOf(entry), read = { throw failure }) as FsResult.Ok).value
            assertFailsAsDamaged { archive.read(listOf("a"))?.read() }
        }
    }

    @Test
    fun `an archive that needs all memory or endless headers fails like any other`() {
        val failures = mapOf(OutOfMemoryError() to FsError.TooMuchMemory, StackOverflowError() to FsError.Damaged)
        for ((failure, error) in failures) {
            latestSource = MemoryChannel(ByteArray(1))
            val opened =
                CheckedArchives {
                    ArchiveFormat {
                        _,
                        _,
                        _,
                        ->
                        throw failure
                    }
                }.open(ArchiveType.Zip, latestSource, "x")
            assertEquals(FsResult.Err(error), opened)
            assertFalse(latestSource.isOpen)
        }
    }

    @Test
    fun `a storage failure is not called damage`() {
        val broken =
            object : SeekableSource by latestSource {
                override fun read(into: ByteBuffer): Int = throw java.nio.file.AccessDeniedException("x")
            }
        val format = ArchiveFormat { source, _, _ -> source.read(ByteBuffer.allocate(1)).let { error("read") } }
        val opened = CheckedArchives { format }.open(ArchiveType.Zip, broken, "x")

        assertEquals(FsResult.Err(FsError.AccessDenied), opened)
        assertFalse(latestSource.isOpen)
    }

    private fun assertFailsAsDamaged(block: () -> Unit) {
        assertEquals(FsError.Damaged, assertThrows(FsErrorException::class.java) { block() }.error)
    }

    private companion object {
        const val ARCHIVE_SIZE = 1000
    }
}
