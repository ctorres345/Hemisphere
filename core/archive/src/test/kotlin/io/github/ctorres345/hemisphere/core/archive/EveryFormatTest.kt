package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException
import kotlin.random.Random

/** What must hold for every kind of archive that has a list of files, on real archives of it. */
@RunWith(Parameterized::class)
class EveryFormatTest(
    private val type: ArchiveType,
) {
    private val text = "some text ".repeat(100).toByteArray()
    private val archives = TestArchives()

    private fun opened(vararg items: Item): Archive = archives.opened(type, archiveOf(type, items.toList()))

    private fun assertAllClosed() {
        assertFalse(archives.source.isOpen)
        assertTrue(archives.scratch.files.none { it.isOpen })
    }

    @Test
    fun `names, sizes, dates and bytes come out right`() {
        val long = "a very long name ".repeat(12).trim() + ".txt"
        val archive =
            opened(
                Item("dir/"),
                Item("dir/a.txt", text),
                Item("日本/é.bin", ByteArray(5) { 1 }),
                Item(long),
                Item("z", text),
            )

        assertEquals(listOf("dir/", "dir/a.txt", "日本/", "日本/é.bin", long, "z"), archive.paths())
        val file = checkNotNull(archive.entry(listOf("dir", "a.txt")))
        assertEquals(text.size.toLong(), file.size)
        assertEquals(TIME, file.modified?.toEpochMilli())
        assertEquals(Entry.Kind.Folder, archive.entry(listOf("dir"))?.kind)
        assertArrayEquals(text, archive.bytes("dir", "a.txt"))
        assertArrayEquals(ByteArray(5) { 1 }, archive.bytes("日本", "é.bin"))
        assertArrayEquals(ByteArray(0), archive.bytes(long))
        assertArrayEquals(text, archive.bytes("z"))
        assertEquals(emptyList<String>(), archive.leftOut)
        archive.close()
        assertAllClosed()
    }

    @Test
    fun `files come out right in any order and more than once`() {
        val files = List(6) { Item("$it", Random(it).nextBytes(100_000)) }
        val archive = opened(*files.toTypedArray())

        for (at in listOf(3, 1, 1, 5, 0, 2, 4, 3)) assertArrayEquals(files[at].bytes, archive.bytes("$at"))
        archive.close()
        assertAllClosed()
    }

    @Test
    fun `an empty archive opens`() {
        assertEquals(emptyList<String>(), opened().paths())
    }

    @Test
    fun `a path that leads out and a link are left out`() {
        val archive =
            opened(Item("../up", text), Item("a/../../up", text), Item("link", target = "/data"), Item("/etc/x", text))

        assertEquals(listOf("etc/", "etc/x"), archive.paths())
        assertEquals(3, archive.leftOut.size)
        assertArrayEquals(text, archive.bytes("etc", "x"))
    }

    @Test
    fun `what is no such archive, or only half of one, is damaged`() {
        val whole = archiveOf(type, listOf(Item("a", Random(1).nextBytes(5_000)), Item("b", text)))

        for (bytes in listOf(text, ByteArray(0), whole.copyOf(whole.size / 2))) {
            assertEquals(FsResult.Err(FsError.Damaged), archives.open(type, bytes))
            assertAllClosed()
        }
    }

    @Test
    fun `no broken byte crashes the reader`() {
        val whole = archiveOf(type, listOf(Item("a/b", text), Item("c", text)))
        for (at in whole.indices) {
            for (value in listOf(0, 0x7F, 0xFF)) {
                val broken = whole.copyOf().also { it[at] = value.toByte() }
                (archives.open(type, broken) as? FsResult.Ok)?.value?.use { it.readAll() }
                assertAllClosed()
            }
        }
    }

    @Test
    fun `a stop ends the opening and the reading`() {
        val whole = archiveOf(type, List(3) { Item("$it", Random(it).nextBytes(200_000)) })
        val source = StopSource()

        source.readsLeft = 1
        assertThrows(CancellationException::class.java) { archives.open(type, whole, watch = source::watch) }
        assertAllClosed()

        source.readsLeft = Int.MAX_VALUE
        val archive = (archives.open(type, whole, watch = source::watch) as FsResult.Ok).value
        source.readsLeft = 1
        // The last one, so that what comes before it is passed over and kept.
        assertThrows(CancellationException::class.java) { archive.bytes("2") }
        archive.close()
        assertAllClosed()
    }

    private class StopSource {
        var readsLeft = 0

        fun watch(source: SeekableSource): SeekableSource =
            object : SeekableSource by source {
                override fun read(into: ByteBuffer): Int {
                    if (readsLeft-- <= 0) throw CancellationException("stopped")
                    return source.read(into)
                }
            }
    }

    private companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun types() = ArchiveType.entries - setOf(ArchiveType.Gzip, ArchiveType.Bzip2, ArchiveType.Xz)
    }
}
