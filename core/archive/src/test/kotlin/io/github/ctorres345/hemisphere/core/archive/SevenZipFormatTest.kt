package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.RandomAccessOpener
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryScratchSpace
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.andThen
import kotlinx.coroutines.test.runTest
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import kotlin.random.Random

class SevenZipFormatTest {
    private val archives = TestArchives()

    private fun open(name: String) = archives.open(ArchiveType.SevenZip, resource(name))

    private fun opened(name: String) = (open(name) as FsResult.Ok).value

    private fun textOf(name: String) = "$name ".repeat(50).toByteArray()

    private fun Archive.assertSolidFiles() {
        for (file in listOf("b" to "2", "a" to "3", "a" to "0", "b" to "0", "b" to "1", "a" to "1", "a" to "2")) {
            val (folder, number) = file
            assertArrayEquals(textOf(folder + number), bytes(folder, "$number.txt"))
        }
    }

    @Test
    fun `a solid 7z of 7-Zip comes out right in any order`() {
        val archive = opened("solid.7z")

        val files = List(4) { "a/$it.txt" } + List(3) { "b/$it.txt" }
        assertEquals((files + listOf("a/", "b/", "empty/", "zero")).sorted(), archive.paths().sorted())
        assertEquals(listOf("link"), archive.leftOut)
        assertEquals(TIME, archive.entry(listOf("a", "0.txt"))?.modified?.toEpochMilli())
        archive.assertSolidFiles()
        assertArrayEquals(ByteArray(0), archive.bytes("zero"))
    }

    @Test
    fun `it comes out right without room to keep a file`() {
        val none = MemoryScratchSpace(room = 0)
        val archive = (archives.openSevenZip(resource("solid.7z"), HEAP, none) as FsResult.Ok).value

        archive.assertSolidFiles()
        assertEquals(0, none.files.size)
    }

    @Test
    fun `a locked 7z needs a password, with its names locked or not`() {
        assertEquals(FsResult.Err(FsError.PasswordNeeded), open("locked.7z"))
        assertEquals(FsResult.Err(FsError.PasswordNeeded), open("locked-names.7z"))
    }

    @Test
    fun `an unknown way to pack is told, for the archive or only for its files`() {
        assertEquals(FsResult.Err(FsError.Unsupported), open("ppmd.7z"))
        assertEquals(FsResult.Err(FsError.Unsupported), open("bcj2.7z"))
        val half = opened("half-unknown.7z")
        repeat(4) { assertEquals(FsError.Unsupported, half.errorOf("a", "$it.txt")) }
        repeat(3) { assertArrayEquals(textOf("b$it"), half.bytes("b", "$it.txt")) }
    }

    @Test
    fun `one that needs more memory than the app may use is refused`() {
        val large =
            sevenZipOf(listOf(Item("a", textOf("a")))) {
                setContentMethods(listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2, 4 * MIB)))
            }

        assertEquals(FsResult.Err(FsError.TooMuchMemory), archives.openSevenZip(large, heap = 4L * MIB))
        assertTrue(archives.openSevenZip(large, heap = 8L * MIB) is FsResult.Ok)
    }

    @Test
    fun `one made with a dictionary too large for any device needs too much memory`() {
        fun packed(method: SevenZMethod) =
            sevenZipOf(listOf(Item("a", textOf("a")))) { setContentMethods(listOf(SevenZMethodConfiguration(method))) }

        // The marks are the method's ID and how long its settings are; the settings end with the dictionary's size.
        val lzma2 = packed(SevenZMethod.LZMA2).withHeaderBytes(byteArrayOf(0x21, 0x21, 1), 0, byteArrayOf(39))
        val lzma = packed(SevenZMethod.LZMA).withHeaderBytes(byteArrayOf(0x23, 3, 1, 1, 5), 4, byteArrayOf(-64))

        assertEquals(FsResult.Err(FsError.TooMuchMemory), archives.open(ArchiveType.SevenZip, lzma2))
        assertEquals(FsResult.Err(FsError.TooMuchMemory), archives.open(ArchiveType.SevenZip, lzma))
    }

    /** This 7z with [bytes] written [skip] bytes behind [mark] in its header, and the sums that cover it made right. */
    private fun ByteArray.withHeaderBytes(
        mark: ByteArray,
        skip: Int,
        bytes: ByteArray,
    ): ByteArray {
        val changed = copyOf()
        val numbers = ByteBuffer.wrap(changed).order(ByteOrder.LITTLE_ENDIAN)
        val header = START_SIZE + numbers.getLong(START_AT).toInt()
        val at = (header until size).first { at -> mark.indices.all { this[at + it] == mark[it] } }
        bytes.copyInto(changed, at + mark.size + skip)
        numbers.putInt(START_AT + 16, sumOf(changed, header, size - header))
        numbers.putInt(START_AT - 4, sumOf(changed, START_AT, START_SIZE - START_AT))
        return changed
    }

    private fun sumOf(
        bytes: ByteArray,
        from: Int,
        count: Int,
    ) = CRC32().apply { update(bytes, from, count) }.value.toInt()

    @Test
    fun `a list that needs more memory than the app may use is refused`() {
        val many = sevenZipOf(List(5_000) { Item("$it/") })

        assertEquals(FsResult.Err(FsError.TooMuchMemory), archives.openSevenZip(many, heap = 4L * MIB))
        assertTrue(archives.openSevenZip(many, HEAP) is FsResult.Ok)
    }

    @Test
    fun `a packed list that says it unpacks to more than fits is refused before it is unpacked`() {
        // In "solid.7z" the list has 406 bytes, written as 0x81 0x96. Now it says 64 MiB.
        val large = resource("solid.7z").withHeaderBytes(byteArrayOf(0x0C), 0, byteArrayOf(-0x10, 0, 0, 0, 4))

        assertEquals(406L, sevenZipListSize(MemoryChannel(resource("solid.7z")), limit = HEAP))
        assertEquals(FsResult.Err(FsError.TooMuchMemory), archives.openSevenZip(large, HEAP))
    }

    private fun runsOf(methodsOf: (Int) -> List<SevenZMethodConfiguration>) =
        sevenZipOf(List(10) { Item("$it", textOf("$it")) }, { methodsOf(it.path.toInt()) })

    private fun lzma2(dictionary: Int) = SevenZMethodConfiguration(SevenZMethod.LZMA2, dictionary)

    private fun openWithin(
        maxDictionaries: Long,
        bytes: ByteArray,
    ) = CheckedArchives { SevenZipFormat(archives.scratch, HEAP, maxDictionaries) }
        .open(ArchiveType.SevenZip, MemoryChannel(bytes), "many")

    @Test
    fun `many runs that each take another large dictionary are refused`() {
        val many = runsOf { listOf(lzma2(if (it % 2 == 0) MIB else 2 * MIB)) }

        assertEquals(FsResult.Err(FsError.TooMuchMemory), openWithin(14L * MIB, many))
        assertTrue(openWithin(16L * MIB, many) is FsResult.Ok)
    }

    @Test
    fun `many runs with dictionaries of one size share the memory and open`() {
        assertTrue(openWithin(2L * MIB, runsOf { listOf(lzma2(MIB)) }) is FsResult.Ok)
    }

    @Test
    fun `many runs that take a large dictionary and then cannot be unpacked are refused`() {
        val filter = byteArrayOf(3, 3, 1, 3)
        val unknown = byteArrayOf(3, 3, 1, 0x7F)
        val many =
            (1..10).fold(
                runsOf { listOf(lzma2(MIB), SevenZMethodConfiguration(SevenZMethod.BCJ_X86_FILTER)) },
            ) { bytes, _ ->
                bytes.withHeaderBytes(filter, -filter.size, unknown)
            }

        assertEquals(FsResult.Err(FsError.TooMuchMemory), openWithin(5L * MIB, many))
        assertEquals(FsResult.Err(FsError.Unsupported), openWithin(11L * MIB, many))
    }

    @Test
    fun `a bomb is refused by its list`() {
        val zeros = ByteArray(8 * MIB)
        val bomb =
            sevenZipOf(List(140) { Item("$it", zeros) }) {
                setContentMethods(listOf(SevenZMethodConfiguration(SevenZMethod.DEFLATE, 6)))
            }

        assertEquals(FsResult.Err(FsError.Unsafe), archives.open(ArchiveType.SevenZip, bomb))
    }

    @Test
    fun `on storage that cannot seek it is read from a copy, which is gone afterwards`() =
        runTest {
            val path = FsPath.root(VolumeId("v")).child("solid.7z")
            val provider = InMemoryProvider().apply { capabilities = Capabilities() }
            provider.putFile(path, resource("solid.7z"))
            val scratch = MemoryScratchSpace()

            val opened =
                RandomAccessOpener(scratch).open(provider, path) {}.andThen {
                    allArchives(scratch).open(ArchiveType.SevenZip, it, "solid")
                }
            val archive = (opened as FsResult.Ok).value

            assertEquals(1, scratch.files.count { it.isOpen })
            archive.assertSolidFiles()
            archive.close()
            assertTrue(scratch.files.none { it.isOpen })
        }

    @Test
    fun `a changed file is damage, and those packed with it still come out right`() {
        fun sumInList(name: String): ByteArray {
            val text = textOf(name)
            return ByteBuffer
                .allocate(4)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(sumOf(text, 0, text.size))
                .array()
        }
        val changed =
            resource("solid-open-list.7z")
                .withHeaderBytes(sumInList("a0"), -4, ByteArray(4))
                .withHeaderBytes(sumInList("a1"), -4, ByteArray(4))
        val archive = (archives.openSevenZip(changed, HEAP, MemoryScratchSpace(room = 0)) as FsResult.Ok).value

        assertArrayEquals(textOf("a3"), archive.bytes("a", "3.txt"))
        assertEquals(FsError.Damaged, archive.errorOf("a", "1.txt"))
        assertArrayEquals(textOf("a2"), archive.bytes("a", "2.txt"))
        assertEquals(FsError.Damaged, archive.errorOf("a", "0.txt"))
    }

    @Test
    fun `changed bytes are damage`() {
        val content = Random(1).nextBytes(1_000)
        val changed = sevenZipOf(listOf(Item("a", content))).also { it[200]++ }

        assertEquals(FsError.Damaged, archives.opened(ArchiveType.SevenZip, changed).errorOf("a"))
    }

    private companion object {
        const val MIB = 1024 * 1024
        const val HEAP = 256L * MIB

        /** Where a 7z notes how far behind its start (of [START_SIZE] bytes) its header is. */
        const val START_AT = 12
    }

    @Test
    fun `a locked 7z opens with its password only`() {
        for (name in listOf("locked.7z", "locked-names.7z")) {
            val zip = resource(name)
            val archive = (archives.open(ArchiveType.SevenZip, zip, ArchivePassword(PASSWORD)) as FsResult.Ok).value
            val wrong = archives.open(ArchiveType.SevenZip, zip, ArchivePassword("wrong"))

            repeat(4) { assertArrayEquals(textOf("a$it"), archive.bytes("a", "$it.txt")) }
            assertTrue("$name $wrong", wrong is FsResult.Err)
        }
        val wrong = archives.open(ArchiveType.SevenZip, resource("locked.7z"), ArchivePassword("wrong"))
        assertEquals(FsResult.Err(FsError.PasswordNeeded), wrong)
    }

    @Test
    fun `a lock that would take forever to try a password on is refused`() {
        val lock = byteArrayOf(0x06, 0xF1.toByte(), 0x07, 0x01)
        // Behind the number of settings: 2 to the power of 62 rounds, and the flags that were there.
        val hiddenNames = resource("locked-names.7z").withHeaderBytes(lock, 1, byteArrayOf(0x7E))
        val openList = lockedSevenZipOf(byteArrayOf(1)).withHeaderBytes(lock, 1, byteArrayOf(-2))
        val password = ArchivePassword(PASSWORD)

        for (endless in listOf(hiddenNames, openList, openList.withPackedList())) {
            val opened = archives.open(ArchiveType.SevenZip, endless, password)
            assertEquals(FsResult.Err(FsError.Unsupported), opened)
        }
        val packed = lockedSevenZipOf(byteArrayOf(1)).withPackedList()
        val archive = (archives.open(ArchiveType.SevenZip, packed, password) as FsResult.Ok).value
        assertArrayEquals(byteArrayOf(1), archive.bytes("film"))
    }
}
