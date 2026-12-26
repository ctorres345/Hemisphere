package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.time.Instant

/** What only tar can get wrong, packed and not. */
class TarFormatTest {
    private val archives = TestArchives()

    @Test
    fun `a file with holes comes out whole`() {
        val whole = ByteArray(3 * MIB).also { it[2_000_000] = 'x'.code.toByte() }
        for (name in listOf("sparse-gnu.tar.xz", "sparse-pax.tar.xz")) {
            val packed = archives.opened(ArchiveType.TarXz, resource(name))
            val plain = archives.opened(ArchiveType.Tar, unpackedResource(name))
            repeat(2) {
                assertArrayEquals(whole, packed.bytes("sp"))
                assertArrayEquals(whole, plain.bytes("sp"))
            }
        }
    }

    @Test
    fun `a file with many holes comes out whole, and so does the one behind it`() {
        val holes = ByteArray(200 * 8192).also { for (at in it.indices step 8192) it[at] = 'x'.code.toByte() }
        val name = "sparse-many.tar.xz"

        for (archive in listOf(
            archives.opened(ArchiveType.TarXz, resource(name)),
            archives.opened(ArchiveType.Tar, unpackedResource(name)),
        )) {
            assertEquals(listOf("holes", "next"), archive.paths().sorted())
            assertArrayEquals(holes, archive.bytes("holes"))
            assertArrayEquals("next\n".toByteArray(), archive.bytes("next"))
        }
    }

    @Test
    fun `a list of holes too long to hold in memory is refused`() {
        val holes = "0,0,".repeat(5_000) + "0,0"
        val inHeader =
            tarWithPax("GNU.sparse.major=0", "GNU.sparse.minor=1", "GNU.sparse.map=$holes", "GNU.sparse.size=0")

        for ((heap, isRefused) in listOf(400_000L to true, 16L * MIB to false)) {
            for (tar in listOf(inHeader, unpackedResource("sparse-many.tar.xz"))) {
                val plain = TarFormat(archives.scratch, heap = heap).opens(tar)
                val packed = TarFormat(archives.scratch, Compression.Gzip, heap).opens(pack(ArchiveType.Gzip, tar))
                for (result in listOf(packed, plain)) {
                    assertEquals(isRefused, result == FsResult.Err(FsError.Unsafe))
                    assertEquals(!isRefused, result is FsResult.Ok)
                }
            }
        }
    }

    /** An empty file with [settings] in the extra header in front of it. */
    private fun tarWithPax(vararg settings: String): ByteArray =
        ByteArrayOutputStream()
            .also { bytes ->
                TarArchiveOutputStream(bytes, "UTF-8").use { out ->
                    val pax = TarArchiveEntry("pax", TarConstants.LF_PAX_EXTENDED_HEADER_LC)
                    val lines = settings.joinToString("") { paxLine(it) }.toByteArray()
                    pax.size = lines.size.toLong()
                    out.putArchiveEntry(pax)
                    out.write(lines)
                    out.closeArchiveEntry()
                    out.putArchiveEntry(TarArchiveEntry("file"))
                    out.closeArchiveEntry()
                }
            }.toByteArray()

    @Test
    fun `an impossible date is left out, and any other is kept`() {
        fun dateOf(seconds: Long): Instant? {
            val archive = archives.opened(ArchiveType.Tar, tarWithPax("mtime=$seconds"))
            return checkNotNull(archive.entry(listOf("file"))).modified
        }

        for (far in listOf(253_402_300_800, 20_000_000_000_000_000, -62_135_596_801)) assertNull(dateOf(far))
        for (date in listOf(253_402_300_799, 1_700_000_000, 0, -1)) assertEquals(date, dateOf(date)?.epochSecond)
        // Commons Compress takes the whole archive for broken from there on.
        val tooFar = archives.open(ArchiveType.Tar, tarWithPax("mtime=${Long.MAX_VALUE}"))
        assertEquals(FsResult.Err(FsError.Damaged), tooFar)
    }

    /** The line starts with its own length. */
    private fun paxLine(setting: String): String {
        val rest = " $setting\n"
        val length =
            generateSequence(rest.length) { rest.length + "$it".length }
                .zipWithNext()
                .first { (a, b) ->
                    a == b
                }.first
        return "$length$rest"
    }

    @Test
    fun `folders that claim a size do not make room for a longer list`() {
        val folder = tarOf(listOf(Item("d/"))).copyOf(512)
        // The size is 1 more, and the sum of the header with it.
        folder[SIZE_END_AT]++
        val sum = String(folder, SUM_AT, 6).toInt(8) + 1
        "%06o".format(sum).toByteArray().copyInto(folder, SUM_AT)
        val tar = folder.repeated(5_000)

        assertEquals(FsResult.Err(FsError.Unsafe), TarFormat(archives.scratch, heap = 4L * MIB).opens(tar))
        assertTrue(TarFormat(archives.scratch, heap = 16L * MIB).opens(tar) is FsResult.Ok)
    }

    /** The header that holds for all files behind it. */
    private fun globalHeader(records: String): ByteArray {
        val header = ByteArray(512)
        TarArchiveEntry("g", TarConstants.LF_PAX_GLOBAL_EXTENDED_HEADER)
            .apply { size = records.length.toLong() }
            .writeEntryHeader(header)
        return header + records.toByteArray().copyOf((records.length + 511) / 512 * 512)
    }

    @Test
    fun `a tar of git, which starts with a comment for all files, opens`() {
        val tar = globalHeader("52 comment=${"0".repeat(40)}\n") + tarOf(listOf(Item("n")))

        assertEquals(listOf("n"), archives.opened(ArchiveType.Tar, tar).paths())
    }

    @Test
    fun `a header for all files that gives each a very long name is refused`() {
        val file = tarOf(listOf(Item("n"))).copyOf(512)
        val record = " path=/${"a".repeat(7000)}\n"
        val many = globalHeader("${record.length + 4}$record") + file.repeated(20_000)

        assertEquals(FsResult.Err(FsError.Unsafe), TarFormat(archives.scratch, heap = 256L * MIB).opens(many))
    }

    @Test
    fun `headers for all files that give more and more are refused`() {
        val file = tarOf(listOf(Item("n"))).copyOf(512)
        val many =
            (0 until 2000).map { part ->
                globalHeader(
                    (0 until 40).joinToString("") { "11 %05d=x\n".format(part * 40 + it) },
                ) +
                    file
            }
        val all = ByteArrayOutputStream().also { out -> many.forEach(out::write) }.toByteArray()

        assertEquals(FsResult.Err(FsError.Unsafe), TarFormat(archives.scratch, heap = 256L * MIB).opens(all))
    }

    @Test
    fun `100,000 files fit on a device with 256 MB for the app`() {
        // A tenth of both. The long name takes a header of its own and a block, and so does an exact date.
        for ((name, size) in listOf("n" to 512, "n".repeat(120) to 3 * 512)) {
            val many = tarOf(listOf(Item(name))).copyOf(size).repeated(10_000)

            assertTrue(name, TarFormat(archives.scratch, heap = 256L * MIB / 10).opens(many) is FsResult.Ok)
        }
    }

    @Test
    fun `one cut off in the middle of a file is damaged`() {
        val tar = tarOf(listOf(Item("a", ByteArray(1000)), Item("b", ByteArray(1000))))

        for (size in listOf(512, 1000, 2048, 2500)) {
            val cut = tar.copyOf(size)
            assertEquals("$size", FsResult.Err(FsError.Damaged), archives.open(ArchiveType.Tar, cut))
            assertEquals(
                "$size",
                FsResult.Err(FsError.Damaged),
                archives.open(ArchiveType.TarGzip, pack(ArchiveType.Gzip, cut)),
            )
        }
    }

    @Test
    fun `the list of one that is not packed is read without its files`() {
        var read = 0L
        val tar = tarOf(List(20) { Item("$it", ByteArray(MIB)) })
        archives.open(ArchiveType.Tar, tar) {
            object : SeekableSource by it {
                override fun read(into: ByteBuffer): Int = it.read(into).also { count -> read += count }
            }
        }

        assertTrue("$read", read < 4 * MIB)
    }

    private fun ArchiveFormat.opens(bytes: ByteArray) =
        CheckedArchives { this }.open(ArchiveType.Tar, MemoryChannel(bytes), "any")

    @Test
    fun `a list of holes that the library cannot read is told apart from damage`() {
        val name = "sparse-long-name.tar.xz"

        assertEquals(FsResult.Err(FsError.Unsupported), archives.open(ArchiveType.TarXz, resource(name)))
        assertEquals(FsResult.Err(FsError.Unsupported), archives.open(ArchiveType.Tar, unpackedResource(name)))
    }

    @Test
    fun `a bomb of holes is refused`() {
        val name = "sparse-bomb.tar.xz"

        assertEquals(FsResult.Err(FsError.Unsafe), archives.open(ArchiveType.TarXz, resource(name)))
        assertEquals(FsResult.Err(FsError.Unsafe), archives.open(ArchiveType.Tar, unpackedResource(name)))
    }

    @Test
    fun `headers without end are refused`() {
        // A long name in front of a long name in front of a long name.
        val name = tarOf(listOf(Item("n", ByteArray(1)))).copyOf(1024)
        name[TYPE_AT] = 'L'.code.toByte()
        val endless = name.repeated(20_000)

        for (type in listOf(ArchiveType.Tar, ArchiveType.TarGzip)) {
            val bytes = if (type == ArchiveType.Tar) endless else pack(ArchiveType.Gzip, endless)
            // Which one depends on whether the stack or the budget ends first.
            assertTrue(
                archives.open(type, bytes) in listOf(FsResult.Err(FsError.Unsafe), FsResult.Err(FsError.Damaged)),
            )
        }
    }

    @Test
    fun `a list too long to hold in memory is refused`() {
        // Only the headers count, not what fills up the last block of each file.
        val many = tarOf(List(5_000) { Item("$it", ByteArray(1)) })

        fun open(
            heap: Long,
            isPacked: Boolean,
        ): FsResult<Archive> {
            val format = TarFormat(archives.scratch, if (isPacked) Compression.Gzip else null, heap)
            val bytes = if (isPacked) pack(ArchiveType.Gzip, many) else many
            return format.opens(bytes)
        }

        for (isPacked in listOf(false, true)) {
            assertEquals(FsResult.Err(FsError.Unsafe), open(heap = 4L * MIB, isPacked))
            assertTrue(open(heap = 16L * MIB, isPacked) is FsResult.Ok)
        }
    }

    private companion object {
        const val MIB = 1024 * 1024
        const val TYPE_AT = 156
        const val SIZE_END_AT = 134
        const val SUM_AT = 148
    }
}
