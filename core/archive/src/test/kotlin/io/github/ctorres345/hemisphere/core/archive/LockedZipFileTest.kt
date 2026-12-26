package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryScratchSpace
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import net.lingala.zip4j.model.enums.CompressionMethod
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.random.Random

class LockedZipFileTest {
    private val archives = TestArchives()
    private val text = "Hemisphere ".repeat(5000).toByteArray()
    private val noise = Random(1).nextBytes(70_000)

    private fun open(
        zip: ByteArray,
        password: String? = PASSWORD,
    ): FsResult<Archive> = archives.open(ArchiveType.Zip, zip, password?.let(::ArchivePassword))

    private fun opened(zip: ByteArray): Archive = (open(zip) as FsResult.Ok).value

    @Test
    fun `files locked the old way and with AES come out right`() {
        for (packing in listOf(CompressionMethod.DEFLATE, CompressionMethod.STORE)) {
            for (lock in ZipLock.entries) {
                val files =
                    listOf(Triple("text", text, lock), Triple("noise", noise, lock), Triple("none", ByteArray(0), lock))
                val archive = opened(lockedZipOf(files, packing))

                assertArrayEquals("$lock $packing", text, archive.bytes("text"))
                assertArrayEquals("$lock $packing", noise, archive.bytes("noise"))
                assertEquals("$lock $packing", 0, archive.bytes("none").size)
            }
        }
    }

    @Test
    fun `a zip of Info-ZIP opens, its files locked by their time`() {
        assertEquals("a.txt\n".repeat(20), String(opened(resource("locked-streamed.zip")).bytes("a.txt")))
        assertEquals("a.txt\n".repeat(20), String(opened(resource("locked.zip")).bytes("a.txt")))
    }

    @Test
    fun `without a password, or with a wrong one, it needs a password`() {
        for (lock in ZipLock.entries - ZipLock.None) {
            val zip = lockedZipOf(listOf(Triple("free", text, ZipLock.None), Triple("text", text, lock)))

            assertEquals(FsResult.Err(FsError.PasswordNeeded), open(zip, password = null))
            // One in 256 gets past the check byte of the old way, so many are tried.
            repeat(WRONG_ONES) { assertEquals("$lock $it", FsResult.Err(FsError.PasswordNeeded), open(zip, "no $it")) }
        }
    }

    @Test
    fun `changed bytes behind the start are damage, and only of that file`() {
        for (lock in listOf(ZipLock.Aes, ZipLock.Old)) {
            val files =
                listOf(Triple("small", ByteArray(9), lock), Triple("noise", noise, lock), Triple("text", text, lock))
            val zip = lockedZipOf(files, CompressionMethod.STORE)
            val middle = zip.indexOf("noise".toByteArray()) + noise.size / 2
            zip[middle] = (zip[middle].toInt() xor 1).toByte()
            val archive = opened(zip)

            assertEquals(FsError.Damaged, archive.errorOf("noise"))
            assertArrayEquals(text, archive.bytes("text"))
        }
    }

    @Test
    fun `storage that fails is told as such, not as damage or a wrong password`() {
        for (lock in listOf(ZipLock.Aes, ZipLock.Old)) {
            val zip = MemoryChannel(lockedZipOf(listOf(Triple("noise", noise, lock)), CompressionMethod.STORE))
            val failing =
                object : SeekableSource by zip {
                    override fun read(into: ByteBuffer): Int =
                        if (position() in 30_000L..40_000L) throw IOException("gone") else zip.read(into)
                }
            val opened = allArchives(MemoryScratchSpace()).open(ArchiveType.Zip, failing, "", ArchivePassword(PASSWORD))

            assertEquals("$lock", FsError.Io("gone"), (opened as FsResult.Ok).value.errorOf("noise"))
        }
    }

    @Test
    fun `a file locked or packed in an unknown way fails alone`() {
        val files = listOf("small", "odd").map { Triple(it, it.toByteArray() + ByteArray(it.length), ZipLock.Old) }
        val strong = lockedZipOf(files)
        val odd = strong.indexOf(byteArrayOf(0x50, 0x4b, 1, 2), from = strong.listStart() + 1)
        strong[odd + FLAGS_AT] = (strong[odd + FLAGS_AT].toInt() or STRONG_LOCK).toByte()

        // The smaller one is tried first, so the archive opens.
        val archive = open(strong)
        assertTrue(archive is FsResult.Ok)
        assertEquals(FsError.Unsupported, (archive as FsResult.Ok).value.errorOf("odd"))
    }

    @Test
    fun `no broken byte crashes the reader`() {
        for (lock in listOf(ZipLock.Aes, ZipLock.Old)) {
            val zip = lockedZipOf(listOf(Triple("a", ByteArray(20), lock)))
            for (at in zip.indices) {
                val broken = zip.clone().also { it[at] = (it[at].toInt() xor 0x55).toByte() }
                (open(broken) as? FsResult.Ok)?.value?.readAll()
            }
        }
    }

    private companion object {
        const val WRONG_ONES = 600
        const val FLAGS_AT = 8
        const val STRONG_LOCK = 0x40
    }
}
