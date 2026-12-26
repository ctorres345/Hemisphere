package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryScratchSpace
import io.github.ctorres345.hemisphere.core.model.ArchiveType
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.CRC32

/** Real archives of RARLAB's rar (test resources), and ones it would not make. */
class RarFormatTest {
    private val archives = TestArchives()

    private fun open(bytes: ByteArray) = archives.open(ArchiveType.Rar, bytes)

    private fun opened(bytes: ByteArray) = (open(bytes) as FsResult.Ok).value

    private fun numbers(range: IntRange) = range.joinToString("") { "$it\n" }.toByteArray()

    private val files =
        mapOf(
            "b/numbers.txt" to numbers(1..4000),
            "a.txt" to numbers(5..3000),
            "zero" to ByteArray(0),
            "日本/é.txt" to numbers(1..50),
        )

    /** The files in another order than they are packed in, and some twice. */
    private fun Archive.assertFiles() {
        for (path in files.keys + files.keys.reversed()) {
            assertArrayEquals(path, files.getValue(path), bytes(*path.split('/').toTypedArray()))
        }
    }

    private fun assertWhole(rar: ByteArray) {
        val archive = opened(rar)
        val folders = listOf("b/", "empty/", "日本/")
        assertEquals((files.keys + folders).sorted(), (archive.paths() + archive.leftOut).minus("link").sorted())
        archive.assertFiles()
        archive.close()
        assertFalse(archives.source.isOpen)
    }

    @Test
    fun `every kind of rar comes out right in any order`() {
        for (name in listOf("rar4", "rar4-text", "rar5", "rar5-solid")) assertWhole(resource("$name.rar"))
    }

    @Test
    fun `a link is left out`() {
        for (name in listOf("rar4", "rar5", "rar5-solid")) {
            assertEquals(name, listOf("link"), opened(resource("$name.rar")).leftOut)
        }
    }

    /** It takes well under a second. When every part copied the list of those before, it took far longer than this. */
    @Test(timeout = 10_000)
    fun `a file in very many parts does not take long to list`() {
        val first = rarPart("a", isLater = false, goesOn = true)
        val last = rarPart("a", isLater = true, goesOn = false)
        val between = rarPart("a", isLater = true, goesOn = true).repeated(200_000)

        assertEquals(listOf("a"), opened(rarWith(first + between + last)).paths())
    }

    private val sets =
        listOf(
            List(3) { "rar4-set.part0${it + 1}.rar" },
            listOf("rar4-old-set.rar", "rar4-old-set.r00", "rar4-old-set.r01"),
            List(4) { "rar5-set.part0${it + 1}.rar" },
        )

    private fun joined(parts: List<String>) = parts.map(::resource).reduce(ByteArray::plus)

    @Test
    fun `a set of parts comes out right`() {
        for (parts in sets) assertWhole(joined(parts))
    }

    @Test
    fun `a set without one of its parts is not complete`() {
        for (parts in sets) {
            for (missing in parts) {
                assertEquals("without $missing", FsResult.Err(FsError.Damaged), open(joined(parts - missing)))
            }
        }
    }

    @Test
    fun `dates come out right`() {
        // Rar 4 has the time on the clock of whoever made it.
        val local = LocalDateTime.of(2020, 9, 13, 12, 26, 40).atZone(ZoneId.systemDefault())
        assertEquals(local.toInstant(), opened(resource("rar4.rar")).entry(listOf("a.txt"))?.modified)
        assertEquals(TIME, opened(resource("rar5.rar")).entry(listOf("a.txt"))?.modified?.toEpochMilli())
    }

    @Test
    fun `a solid rar comes out right without room to keep a file`() {
        val none = MemoryScratchSpace(room = 0)
        val archive = (
            allArchives(
                none,
            ).open(ArchiveType.Rar, MemoryChannel(resource("rar5-solid.rar")), "") as FsResult.Ok
        )

        archive.value.assertFiles()
        assertEquals(0, none.files.size)
    }

    @Test
    fun `a rar with a password cannot be opened, also when it hides its names`() {
        for (name in listOf("rar4-locked", "rar4-locked-names", "rar5-locked", "rar5-locked-names")) {
            assertEquals(name, FsResult.Err(FsError.PasswordNotSupported), open(resource("$name.rar")))
            assertFalse(archives.source.isOpen)
        }
    }

    @Test
    fun `what libarchive cannot unpack is refused whole`() {
        // Byte 24 of a rar 4 file's header is the version of rar that is needed to unpack it, times 10.
        val rar2 = resource("rar4.rar").withRar4Header(offset = 24, value = 20)
        val largeDictionary = rarWith(rarFile("a", ByteArray(9), packing = 1L shl 7 or (10L shl 10)))
        val rar7 = rarWith(rarFile("a", ByteArray(9), packing = 1L shl 7 or 1))

        for (rar in listOf(resource("rar4-solid.rar"), rar2, largeDictionary, rar7)) {
            assertEquals(FsResult.Err(FsError.Unsupported), open(rar))
        }
    }

    @Test
    fun `the largest dictionary libarchive takes is not refused`() {
        assertTrue(open(rarWith(rarFile("a", ByteArray(9), packing = 9L shl 10))) is FsResult.Ok)
    }

    @Test
    fun `a file with changed bytes is damaged and the ones behind it are not`() {
        // Byte 1000 is one of the packed bytes of a.txt, the first file.
        for (name in listOf("rar4", "rar5", "rar5-blake2")) {
            val archive = opened(resource("$name.rar").also { it[1000]++ })

            assertEquals(name, FsError.Damaged, archive.errorOf("a.txt"))
            if (name != "rar5-blake2") {
                assertArrayEquals(name, files["b/numbers.txt"], archive.bytes("b", "numbers.txt"))
            }
        }
    }

    @Test
    fun `what is behind the damage of a solid rar fails without unpacking up to there again`() {
        val rar = MemoryChannel(resource("rar5-solid.rar").also { it[FIRST_PACKED]++ })
        var reads = 0
        val source =
            object : SeekableSource by rar {
                override fun read(into: ByteBuffer) = rar.read(into).also { reads++ }
            }
        val archive = (allArchives(MemoryScratchSpace(room = 0)).open(ArchiveType.Rar, source, "") as FsResult.Ok).value
        assertEquals(FsError.Damaged, archive.errorOf("a.txt"))
        reads = 0

        assertEquals(FsError.Damaged, archive.errorOf("b", "numbers.txt"))
        assertEquals(FsError.Damaged, archive.errorOf("日本", "é.txt"))

        assertEquals(0, reads)
    }

    @Test
    fun `a RAR 4 volume without its end block is not taken for a whole rar`() {
        fun openWith(flags: Int): FsResult<Archive> {
            val main =
                ByteBuffer
                    .allocate(
                        11,
                    ).order(ByteOrder.LITTLE_ENDIAN)
                    .put(0x73)
                    .putShort(flags.toShort())
                    .putShort(13)
            val crc = CRC32().apply { update(main.array()) }.value.toInt()
            val rar = RAR_4_SIGNATURE + byteArrayOf(crc.toByte(), (crc shr 8).toByte()) + main.array()
            return allArchives(MemoryScratchSpace(room = 0)).open(ArchiveType.Rar, MemoryChannel(rar), "")
        }

        assertTrue(openWith(flags = 0) is FsResult.Ok)
        assertEquals(FsResult.Err(FsError.Damaged), openWith(flags = 0x0101))
    }

    @Test
    fun `a RAR 5 file too large for a 32-bit app is refused, not called damaged`() {
        val largest = numbers(1..4000).size.toLong()

        fun openWith(
            name: String,
            largestSize: Long,
        ) = runCatching {
            RarFormat(
                MemoryScratchSpace(room = 0),
            ) { largestSize }.open(MemoryChannel(resource(name)), "", null).close()
        }.exceptionOrNull()

        assertNull(openWith("rar5.rar", largest))
        assertEquals(FsError.Unsupported, (openWith("rar5.rar", largest - 1) as FsErrorException).error)
        assertNull(openWith("rar4.rar", 0))
        assertEquals(Long.MAX_VALUE, RarUnpacker.largestSize())
    }

    @Test
    fun `a file can be read again after its card could not be read`() {
        val rar = MemoryChannel(resource("rar5-solid.rar"))
        var failure: IOException? = null
        val source =
            object : SeekableSource by rar {
                override fun read(into: ByteBuffer) = failure?.let { throw it } ?: rar.read(into)
            }
        val archive = (allArchives(MemoryScratchSpace()).open(ArchiveType.Rar, source, "") as FsResult.Ok).value

        failure = IOException("pulled")
        assertThrows(IOException::class.java) { archive.bytes("a.txt") }
        failure = null

        archive.assertFiles()
    }

    @Test
    fun `reading a file of a closed archive fails`() {
        val archive = opened(resource("rar5.rar"))
        val file = checkNotNull(archive.read(listOf("a.txt")))
        file.read()
        archive.close()

        assertThrows(IOException::class.java) { file.readBytes() }
    }

    @Test
    fun `a file is never longer or shorter than the list says`() {
        for (size in listOf(4L, 6L)) {
            val archive = opened(rarWith(rarFile("a", ByteArray(5), size), rarFile("b", ByteArray(3))))

            assertEquals(FsError.Damaged, archive.errorOf("a"))
            assertArrayEquals(ByteArray(3), archive.bytes("b"))
        }
    }

    @Test
    fun `no broken byte of a packed rar crashes the reader`() {
        val single = listOf("rar4", "rar4-text", "rar5-solid").map { resource("$it.rar") }
        for (whole in single + joined(sets.last())) {
            for (at in whole.indices step 7) {
                val broken = whole.copyOf().also { it[at] = (it[at] + 1 + at % 254).toByte() }
                (open(broken) as? FsResult.Ok)?.value?.use { it.readAll() }
                assertFalse(archives.source.isOpen)
            }
        }
    }

    @Test
    fun `an old name in the letters of DOS is read as such`() {
        assertEquals("é", rar4NameOf(byteArrayOf(0x82.toByte()), isUnicode = false))
        assertEquals("é", rar4NameOf("é".toByteArray(), isUnicode = true))
    }

    @Test
    fun `an old name in the short form of Unicode is read in full`() {
        val old = "abcdef".toByteArray() + 0
        // Two bits for each step, from the top: a letter below 256, one with the shared byte, both bytes, a row.
        val steps = 0b00_01_10_11.toByte()
        val packed = byteArrayOf(0x04, steps, 'x'.code.toByte(), 0x16, 0x2C, 0x67, 0x01)

        assertEquals("xЖ本def", rar4NameOf(old + packed, isUnicode = true))
        // The row, moved by one and with the shared byte: 0x64 + 1 is 0x65 in the block that starts at 0x0400.
        val moved = packed.dropLast(1).toByteArray() + 0x81.toByte() + 1
        assertEquals("xЖ本ѥѦѧ", rar4NameOf(old + moved, isUnicode = true))
    }

    private companion object {
        /** Where the packed bytes of `a.txt`, the first file, start in `rar5-solid.rar`: with a checksum of a block. */
        const val FIRST_PACKED = 59
    }
}
