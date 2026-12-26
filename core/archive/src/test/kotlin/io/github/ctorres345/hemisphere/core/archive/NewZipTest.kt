package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import kotlin.random.Random

/** Making a zip (HEM-136), read back with the zip reader of Java and with ours. */
class NewZipTest {
    private val time = Instant.parse("2024-05-06T07:08:09Z")
    private val text = "some text ".repeat(20_000).toByteArray()
    private val noise = Random(1).nextBytes(300_000)

    private fun file(
        path: String,
        bytes: ByteArray,
        size: Long? = bytes.size.toLong(),
    ) = NewEntry(path.split('/'), size, time) { ByteArrayInputStream(bytes) }

    private fun folder(path: String) = NewEntry(path.split('/'), null, time, open = null)

    private fun zipOf(
        entries: Iterable<NewEntry>,
        maxSize: Long? = null,
    ): InputStream {
        val left = entries.iterator()
        return newZip(maxSize) { if (left.hasNext()) left.next() else null }
    }

    private fun zip(vararg entries: NewEntry): ByteArray = zipOf(entries.asIterable()).use { it.readBytes() }

    private fun javaReads(zip: ByteArray): Map<String, Pair<ZipEntry, ByteArray>> =
        ZipInputStream(ByteArrayInputStream(zip)).use { input ->
            generateSequence { input.nextEntry }
                .map { it to input.readBytes() }
                .toList()
                .associateBy { it.first.name }
        }

    private fun opened(zip: ByteArray): Archive = (TestArchives().open(ArchiveType.Zip, zip) as FsResult.Ok).value

    @Test
    fun `another reader finds the same files, folders, dates and names`() {
        val zip =
            zip(
                folder("Saves"),
                file("Saves/ポケモン é.sav", noise),
                folder("Saves/empty"),
                file("notes.txt", text),
                file("nothing", ByteArray(0)),
            )

        val read = javaReads(zip)

        assertEquals(
            listOf("Saves/", "Saves/ポケモン é.sav", "Saves/empty/", "notes.txt", "nothing"),
            read.keys.toList(),
        )
        assertArrayEquals(noise, read.getValue("Saves/ポケモン é.sav").second)
        assertArrayEquals(text, read.getValue("notes.txt").second)
        assertTrue(read.getValue("Saves/empty/").first.isDirectory)
        read.values.forEach { (entry, _) -> assertEquals(time, entry.lastModifiedTime.toInstant()) }
    }

    @Test
    fun `our own reader finds the same`() {
        val archive = opened(zip(folder("a"), file("a/b.bin", noise), folder("a/empty")))

        assertEquals(listOf("b.bin", "empty"), archive.list(listOf("a"))?.map { it.name })
        assertEquals(time, archive.entry(listOf("a", "b.bin"))?.modified)
        assertEquals(time, archive.entry(listOf("a", "empty"))?.modified)
        assertArrayEquals(noise, archive.bytes("a", "b.bin"))
    }

    @Test
    fun `a zip of nothing is a zip`() {
        assertEquals(0, javaReads(zip()).size)
        assertTrue(opened(zip()).list(emptyList()).orEmpty().isEmpty())
    }

    @Test
    fun `a file of unknown size is packed`() {
        assertArrayEquals(text, opened(zip(file("a", text, size = null))).bytes("a"))
    }

    @Test
    fun `more files than an old zip can list are all there`() {
        val count = 70_000
        val entries = generateSequence(0) { it + 1 }.take(count).map { file("f/$it", ByteArray(0)) }

        val archive = opened(zipOf(entries.asIterable()).use { it.readBytes() })

        assertEquals(count, archive.list(listOf("f"))?.size)
    }

    /** The first file does not pack, so the second one starts past 4 GB. The zip is checked while it is made. */
    @Test
    fun `a file over 4 GB, and one behind it, come out whole`() {
        val size = 4_400_000_000
        val large = NewEntry(listOf("large"), size, time) { Repeated(noise, size) }
        val zip = zipOf(listOf(large, file("behind", text)))

        ZipInputStream(zip.buffered()).use { input ->
            assertEquals("large", input.nextEntry?.name)
            assertEquals(CRC32().sumOf(Repeated(noise, size)), CRC32().sumOf(input))
            assertEquals("behind", input.nextEntry?.name)
            assertArrayEquals(text, input.readBytes())
            assertNull(input.nextEntry)
        }
    }

    @Test
    fun `the list of a zip says how large a file over 4 GB is, and where the next one starts`() {
        val size = 4_400_000_000
        val large = NewEntry(listOf("large"), size, time) { Repeated(ByteArray(1 shl 16), size) }
        val zip = zipOf(listOf(large, file("behind", text))).use { it.readBytes() }

        ZipFile.builder().setSeekableByteChannel(SeekableInMemoryByteChannel(zip)).get().use {
            assertEquals(size, it.getEntry("large").size)
            assertArrayEquals(text, it.getInputStream(it.getEntry("behind")).readBytes())
        }
    }

    @Test
    fun `a backslash in a name stays one`() {
        val zip = zip(file("a\\b.sav", noise), folder("c\\d"))

        assertEquals(setOf("a\\b.sav", "c\\d/"), javaReads(zip).keys)
    }

    @Test
    fun `a zip over the limit of its storage fails, and one at the limit does not`() {
        val whole = zip(file("a", noise))

        assertArrayEquals(whole, zipOf(listOf(file("a", noise)), whole.size.toLong()).readBytes())
        val failure =
            assertThrows(FsErrorException::class.java) {
                zipOf(listOf(file("a", noise)), whole.size - 1L).readBytes()
            }
        assertEquals(FsError.FileTooLarge, failure.error)
    }

    @Test
    fun `a file that cannot be read fails as it did, and is closed`() {
        val cause = IOException("gone")
        var isClosed = false
        val broken =
            object : InputStream() {
                override fun read(): Int = throw cause

                override fun read(
                    bytes: ByteArray,
                    start: Int,
                    count: Int,
                ): Int = throw cause

                override fun close() {
                    isClosed = true
                }
            }
        val zip = zipOf(listOf(NewEntry(listOf("a"), 5, time) { broken }))

        assertSame(cause, assertThrows(IOException::class.java) { zip.use { it.readBytes() } })
        assertTrue(isClosed)
    }

    private fun CRC32.sumOf(bytes: InputStream): Long {
        val buffer = ByteArray(1 shl 16)
        val checked = CheckedInputStream(bytes, this)
        do {
            val read = checked.read(buffer)
        } while (read >= 0)
        return value
    }

    /** [part] over and over, [size] bytes in all. */
    private class Repeated(
        private val part: ByteArray,
        private var size: Long,
    ) : InputStream() {
        private var at = 0

        override fun read(): Int = throw UnsupportedOperationException()

        override fun read(
            bytes: ByteArray,
            start: Int,
            count: Int,
        ): Int {
            if (size == 0L) return -1
            val given = minOf(count.toLong(), size, (part.size - at).toLong()).toInt()
            part.copyInto(bytes, start, at, at + given)
            at = (at + given) % part.size
            size -= given
            return given
        }
    }
}
