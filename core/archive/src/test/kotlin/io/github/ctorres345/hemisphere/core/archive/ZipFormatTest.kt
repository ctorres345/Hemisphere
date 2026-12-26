package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream.UnicodeExtraFieldPolicy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.CRC32
import java.util.zip.ZipEntry

class ZipFormatTest {
    private val text = "some text ".repeat(100).toByteArray()

    private fun open(zip: ByteArray): FsResult<Archive> = allArchives().open(ArchiveType.Zip, MemoryChannel(zip))

    private fun opened(zip: ByteArray): Archive = (open(zip) as FsResult.Ok).value

    private fun Archive.bytes(vararg path: String) = checkNotNull(read(path.toList())).use { it.readBytes() }

    private fun Archive.errorOf(vararg path: String) = assertThrows(FsErrorException::class.java) { bytes(*path) }.error

    private fun names(build: ZipArchiveOutputStream.() -> Unit) =
        opened(zipOf(build)).list(emptyList())?.map { it.name }

    @Test
    fun `reads packed and unpacked files, folders and times`() {
        val time = 1_700_000_000_000
        val archive =
            opened(
                zipOf {
                    add("dir/") { setTime(time) }
                    add("dir/packed.txt", text) { setTime(time) }
                    setMethod(ZipEntry.STORED)
                    add("plain.txt", text) {
                        crc =
                            java.util.zip
                                .CRC32()
                                .apply { update(text) }
                                .value
                    }
                },
            )

        assertEquals(Entry.Kind.Folder, archive.entry(listOf("dir"))?.kind)
        assertEquals(time, archive.entry(listOf("dir", "packed.txt"))?.modified?.toEpochMilli())
        assertArrayEquals(text, archive.bytes("dir", "packed.txt"))
        assertArrayEquals(text, archive.bytes("plain.txt"))
        assertEquals(0, archive.leftOut.size)
    }

    @Test
    fun `reads an empty zip`() {
        assertEquals(emptyList<Entry>(), opened(zipOf { }).list(emptyList()))
    }

    @Test
    fun `reads names however they were written`() {
        assertEquals(listOf("日本.txt"), names { add("日本.txt") })
        assertEquals(
            listOf("日本.txt"),
            names {
                setUseLanguageEncodingFlag(false)
                add("日本.txt")
            },
        )
        assertEquals(
            listOf("é.txt"),
            names {
                setEncoding("IBM437")
                add("é.txt")
            },
        )
        assertEquals(
            listOf("日本.txt"),
            names {
                setEncoding("IBM437")
                setCreateUnicodeExtraFields(UnicodeExtraFieldPolicy.ALWAYS)
                add("日本.txt")
            },
        )
    }

    @Test
    fun `a backslash is a separator only in a zip from Windows`() {
        fun namesFrom(unixMode: Int): List<String>? {
            val zip = zipOf { add("a|b") { if (unixMode != 0) this.unixMode = unixMode } }
            // Commons Compress would turn it into `/` while writing.
            zip.indices.filter { zip[it] == '|'.code.toByte() }.forEach { zip[it] = '\\'.code.toByte() }
            return opened(zip).list(emptyList())?.map { it.name }
        }
        assertEquals(listOf("a"), namesFrom(unixMode = 0))
        assertEquals(listOf("a\\b"), namesFrom(unixMode = 0x81A4))
    }

    @Test
    fun `a link is left out`() {
        val archive = opened(zipOf { add("link", "/data".toByteArray()) { unixMode = 0xA1FF } })

        assertEquals(1, archive.leftOut.size)
        assertEquals(emptyList<Entry>(), archive.list(emptyList()))
    }

    @Test
    fun `a folder is one by its mode too`() {
        val archive =
            opened(
                zipOf {
                    add("sub") { unixMode = 0x41ED }
                    add("sub/a", text)
                },
            )

        assertEquals(Entry.Kind.Folder, archive.entry(listOf("sub"))?.kind)
        assertEquals(emptyList<String>(), archive.leftOut)
    }

    @Test
    fun `a zip with a locked file needs a password`() {
        val zip = zipOf { listOf("locked", "fine").forEach { add(it, text) } }
        val first = zip.listStart()
        zip[first + FLAGS_AT] = (zip[first + FLAGS_AT].toInt() or 1).toByte()

        assertEquals(FsResult.Err(FsError.PasswordNeeded), open(zip))
    }

    @Test
    fun `a file packed in an unknown way fails alone`() {
        val zip = zipOf { listOf("odd", "fine").forEach { add(it, text) } }
        zip[zip.listStart() + METHOD_AT] = 95
        val archive = opened(zip)

        assertEquals(FsError.Unsupported, archive.errorOf("odd"))
        assertArrayEquals(text, archive.bytes("fine"))
    }

    @Test
    fun `changed bytes are damage`() {
        val zip = zipOf { add("a", text) }
        zip[zip.listStart() - 30]++

        assertEquals(FsError.Damaged, opened(zip).errorOf("a"))
    }

    @Test
    fun `a file cannot grow past its listed size`() {
        val zip = zipOf { add("a", text) }
        zip.putInt(zip.listStart() + SIZE_AT, 10)

        assertEquals(FsError.Damaged, opened(zip).errorOf("a"))
    }

    @Test
    fun `what is not a zip, or only half of one, is damaged`() {
        val zip = zipOf { add("a", text) }

        assertEquals(FsResult.Err(FsError.Damaged), open(text))
        assertEquals(FsResult.Err(FsError.Damaged), open(ByteArray(0)))
        assertEquals(FsResult.Err(FsError.Damaged), open(zip.copyOf(zip.size / 2)))
        assertEquals(FsResult.Err(FsError.Damaged), open(zip.copyOfRange(zip.size / 2, zip.size)))
    }

    @Test
    fun `no broken byte in the list crashes the reader`() {
        val zip = zipOf { listOf("a/b", "c").forEach { add(it, text) } }
        for (at in zip.listStart() until zip.size) {
            for (value in listOf(0, 0x7F, 0xFF)) {
                val broken = zip.copyOf().also { it[at] = value.toByte() }
                (open(broken) as? FsResult.Ok)?.value?.readAll()
            }
        }
    }

    /** Reads every file at the top. A file that fails the way callers expect is fine; any other failure is not. */
    private fun Archive.readAll() {
        list(emptyList()).orEmpty().filter { it.kind == Entry.Kind.File }.forEach {
            try {
                bytes(it.name)
            } catch (
                @Suppress("SwallowedException") e: FsErrorException, // the one failure a caller expects
            ) {
                return@forEach
            }
        }
    }

    @Test
    fun `a list too long to hold in memory is refused`() {
        val name = "n".repeat(60_000)
        val zip = zipOf { repeat(220) { add("$it$name") } }

        assertEquals(FsResult.Err(FsError.Unsafe), open(zip))
    }

    @Test
    fun `a small device takes a shorter list`() {
        val megabyte = 1024L * 1024

        assertTrue(ZipFormat.maxListBytes(128 * megabyte) < 128 * megabyte / 50)
        assertTrue(ZipFormat.maxListBytes(256 * megabyte) > 4 * megabyte)
    }

    private companion object {
        const val FLAGS_AT = 8
        const val METHOD_AT = 10
        const val SIZE_AT = 24
    }
}
