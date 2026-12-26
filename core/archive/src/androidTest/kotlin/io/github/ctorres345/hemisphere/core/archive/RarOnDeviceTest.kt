package io.github.ctorres345.hemisphere.core.archive

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryScratchSpace
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The rar unpacker as the phone runs it, built with the NDK for the phone's own processor. `RarFormatTest` has the
 * cases, but runs them with a build for the computer.
 */
@RunWith(AndroidJUnit4::class)
class RarOnDeviceTest {
    private val files =
        mapOf(
            listOf("a.txt") to numbers(5..3000),
            listOf("zero") to ByteArray(0),
            listOf("b", "numbers.txt") to numbers(1..4000),
            listOf("日本", "é.txt") to numbers(1..50),
        )

    private fun numbers(range: IntRange) = range.joinToString("") { "$it\n" }.toByteArray()

    private fun resource(name: String) =
        checkNotNull(javaClass.getResourceAsStream("/$name")) {
            name
        }.use { it.readBytes() }

    private fun open(vararg parts: String) =
        allArchives(MemoryScratchSpace())
            .open(ArchiveType.Rar, joined(parts.map { MemoryChannel(resource(it)) }), name = "")

    private fun assertWhole(vararg parts: String) {
        (open(*parts) as FsResult.Ok).value.use { archive ->
            for ((path, bytes) in files) {
                val read = checkNotNull(archive.read(path)) { "$path in ${parts.first()}" }.use { it.readBytes() }
                assertArrayEquals("$path in ${parts.first()}", bytes, read)
            }
        }
    }

    @Test
    fun rarOfEachKindComesOutRight() {
        for (name in listOf("rar4", "rar4-text", "rar5", "rar5-solid")) assertWhole("$name.rar")
    }

    @Test
    fun setOfPartsComesOutRight() {
        assertWhole("rar4-set.part01.rar", "rar4-set.part02.rar", "rar4-set.part03.rar")
        assertWhole("rar4-old-set.rar", "rar4-old-set.r00", "rar4-old-set.r01")
        assertWhole("rar5-set.part01.rar", "rar5-set.part02.rar", "rar5-set.part03.rar", "rar5-set.part04.rar")
    }

    @Test
    fun whatCannotBeReadSaysWhy() {
        assertEquals(FsResult.Err(FsError.PasswordNotSupported), open("rar4-locked.rar"))
        assertEquals(FsResult.Err(FsError.PasswordNotSupported), open("rar5-locked-names.rar"))
        assertEquals(FsResult.Err(FsError.Unsupported), open("rar4-solid.rar"))
        assertEquals(FsResult.Err(FsError.Damaged), open("rar5-set.part01.rar", "rar5-set.part02.rar"))
    }

    @Test
    fun checksumThatLibarchiveForgetsIsCompared() {
        val rar = resource("rar5-blake2.rar")
        for (change in 0..1) {
            rar[1000] = (rar[1000] + change).toByte()
            val archive = allArchives(MemoryScratchSpace()).open(ArchiveType.Rar, MemoryChannel(rar), name = "")
            val read = runCatching { (archive as FsResult.Ok).value.read(listOf("a.txt"))?.readBytes() }
            assertEquals(change == 0, read.isSuccess)
        }
    }

    /** A crash of the native code would end the whole run. */
    @Test
    fun brokenBytesDoNotCrash() {
        for (name in listOf("rar4", "rar4-text", "rar5-solid")) {
            val whole = resource("$name.rar")
            for (at in whole.indices step 13) {
                val broken = whole.copyOf().also { it[at] = (it[at] + 1 + at % 254).toByte() }
                val archive = allArchives(MemoryScratchSpace()).open(ArchiveType.Rar, MemoryChannel(broken), name = "")
                (archive as? FsResult.Ok)?.value?.use { opened ->
                    for (path in files.keys) runCatching { opened.read(path)?.use { it.readBytes() } }
                }
            }
        }
    }
}
