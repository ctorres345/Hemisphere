package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class IsoFormatTest {
    private val archives = TestArchives()

    private fun open(bytes: ByteArray) = archives.open(ArchiveType.Iso, bytes)

    private fun opened(bytes: ByteArray): Archive = archives.opened(ArchiveType.Iso, bytes)

    /** What a real tool made of the folder that the README of the test resources names. */
    private fun image(tool: String) = unpackedResource("iso-$tool.iso.xz")

    private val deep = List(9) { "${it + 1}" }
    private val long = "a long name ".repeat(7) + "é.txt"

    @Test
    fun `a disc with Rock Ridge has the whole names`() {
        for (tool in listOf("both", "xorriso")) {
            val archive = opened(image(tool))
            // `rr_moved` is where genisoimage puts folders that are too deep; it is empty then.
            val names = archive.list(emptyList()).orEmpty().map { it.name } - "rr_moved"
            assertEquals(tool, setOf("1", long, "empty", "noending", "readme.txt"), names.toSet())
            assertEquals("deep", archive.bytes(*deep.toTypedArray(), "deep.txt").decodeToString())
            assertEquals("long", archive.bytes(long).decodeToString())
            assertEquals(0L, archive.entry(listOf("empty"))?.size)
            assertEquals(5000, archive.bytes("noending").size)
            assertEquals(TIME, archive.entry(listOf("readme.txt"))?.modified?.toEpochMilli())
            assertEquals(listOf("link"), archive.leftOut)
        }
    }

    @Test
    fun `a disc without Rock Ridge has the names of Joliet`() {
        val archive = opened(image("joliet"))

        val names = archive.list(emptyList()).orEmpty().map { it.name }
        assertEquals(5, names.size)
        assertTrue("$names", names.containsAll(listOf("1", "empty", "noending", "readme.txt")))
        assertTrue("$names", names.any { it.startsWith("a long name a long name") })
        assertEquals("deep", archive.bytes(*deep.toTypedArray(), "deep.txt").decodeToString())
    }

    @Test
    fun `a disc with only the old names has them without a version`() {
        val archive = opened(image("plain"))

        val names = archive.list(emptyList()).orEmpty().map { it.name }
        assertTrue("$names", names.containsAll(listOf("1", "EMPTY", "NOENDING", "README.TXT")))
        assertEquals("hello\n", archive.bytes("README.TXT").decodeToString())
    }

    @Test
    fun `a file in many parts comes out whole`() {
        val bytes = Random(1).nextBytes(10_000)
        val archive = opened(isoOf(listOf(Item("a", bytes), Item("b", bytes.copyOf(10))), partSize = 2048))

        assertEquals(10_000L, archive.entry(listOf("a"))?.size)
        assertArrayEquals(bytes, archive.bytes("a"))
        assertArrayEquals(bytes.copyOf(10), archive.bytes("b"))
    }

    @Test
    fun `the songs of a CD are left out`() {
        // CD-ROM XA: its owner, what kind of file it is, and its mark.
        val song = byteArrayOf(0, 0, 0, 0, 0x45, 0x55, 'X'.code.toByte(), 'A'.code.toByte(), 1, 0, 0, 0, 0, 0)
        val archive = opened(isoOf(listOf(Item("song"), Item("b"))) { if (it.path == "song") song else null })

        assertEquals(listOf("b"), archive.paths())
        assertEquals(1, archive.leftOut.size)
    }

    @Test
    fun `an image of another kind of disc is not known`() {
        assertEquals(FsResult.Err(FsError.Unsupported), open(ByteArray(100_000)))
    }

    @Test
    fun `a folder that holds itself is read once`() {
        val image = isoOf(listOf(Item("a/b/"), Item("a/c", byteArrayOf(1))))
        // The folder `b` is the third one, at sector 20; it is made to be `a`, at sector 19.
        val at = (19 * 2048 until 20 * 2048).first { image[it].toInt() == 20 && image[it + 7].toInt() == 20 }
        image[at] = 19

        assertEquals(listOf("a/", "a/b/", "a/c"), opened(image).paths())
    }

    @Test
    fun `a list without end is refused`() {
        val image = isoOf(listOf(Item("a/")))
        val huge = image + ByteArray(40 * 1024 * 1024)
        // The size of the top folder, in the description of the disc.
        val size = 16 * 2048 + 156 + 10
        byteArrayOf(0, 0, 0, 2).copyInto(huge, size)

        assertEquals(FsResult.Err(FsError.Unsafe), open(huge))
    }

    @Test
    fun `a small disc whose paths would fill the memory is refused`() {
        // 12,000 letters above each file, which the disc has only once.
        val deep = List(60) { "f".repeat(200) }.joinToString("/")

        assertEquals(1, opened(isoOf(listOf(Item("$deep/a")))).paths().count { it.endsWith("/a") })
        assertEquals(FsResult.Err(FsError.Unsafe), open(isoOf(List(1_200) { Item("$deep/$it") })))
    }

    @Test
    fun `a disc of many small folders opens, though each takes a whole sector`() {
        val archive = opened(isoOf(List(5_000) { Item("$it/") }))

        assertEquals(5_000, archive.list(emptyList())?.size)
    }
}
