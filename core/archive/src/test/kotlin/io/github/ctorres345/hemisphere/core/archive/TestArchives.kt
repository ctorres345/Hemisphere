package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.ScratchSpace
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryScratchSpace
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.FsResult
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel
import org.junit.Assert.assertThrows
import org.tukaani.xz.LZMA2Options
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.file.attribute.FileTime
import java.util.zip.GZIPOutputStream

/** An entry to put in an archive: a folder when [path] ends in `/`, a link when it has a [target]. */
internal class Item(
    val path: String,
    val bytes: ByteArray = ByteArray(0),
    val target: String? = null,
)

internal const val TIME = 1_600_000_000_000

/** An archive of [type], one that has a list of files, with [items] in it. */
internal fun archiveOf(
    type: ArchiveType,
    items: List<Item>,
): ByteArray =
    when (type) {
        ArchiveType.Zip -> zipOf { items.forEach { putZip(it) } }
        ArchiveType.SevenZip -> sevenZipOf(items)
        ArchiveType.Rar -> rarOf(items)
        ArchiveType.Tar -> tarOf(items)
        ArchiveType.TarGzip -> pack(ArchiveType.Gzip, tarOf(items))
        ArchiveType.TarBzip2 -> pack(ArchiveType.Bzip2, tarOf(items))
        ArchiveType.TarXz -> pack(ArchiveType.Xz, tarOf(items))
        ArchiveType.Iso -> isoOf(items)
        ArchiveType.Gzip, ArchiveType.Bzip2, ArchiveType.Xz -> error("holds one file")
    }

private fun ZipArchiveOutputStream.putZip(item: Item) =
    add(item.path, item.target?.toByteArray() ?: item.bytes) {
        time = TIME
        if (item.target != null) unixMode = 0xA1FF
    }

/** Every file is a run of its own: this library cannot make a solid 7z. */
internal fun sevenZipOf(
    items: List<Item>,
    methodsOf: (Item) -> List<SevenZMethodConfiguration>? = { null },
    setUp: SevenZOutputFile.() -> Unit = {},
): ByteArray {
    val channel = SeekableInMemoryByteChannel()
    SevenZOutputFile(channel).use { out ->
        out.setUp()
        items.forEach { item ->
            val bytes = item.target?.toByteArray() ?: item.bytes
            out.putArchiveEntry(sevenZipEntryOf(item).apply { methodsOf(item)?.let(::setContentMethods) })
            if (bytes.isNotEmpty()) out.write(bytes)
            out.closeArchiveEntry()
        }
    }
    return channel.array().copyOf(channel.size().toInt())
}

private fun sevenZipEntryOf(item: Item) =
    SevenZArchiveEntry().apply {
        name = item.path.trimEnd('/')
        isDirectory = item.path.endsWith('/')
        setLastModifiedTime(FileTime.fromMillis(TIME))
        if (item.target != null) {
            hasWindowsAttributes = true
            windowsAttributes = 0x8000 or (0xA1FF shl 16)
        }
    }

internal fun tarOf(items: List<Item>): ByteArray =
    ByteArrayOutputStream()
        .also { bytes ->
            TarArchiveOutputStream(bytes, "UTF-8").use { out ->
                out.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                out.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                items.forEach { item ->
                    val entry =
                        if (item.target != null) {
                            TarArchiveEntry(item.path, TarConstants.LF_SYMLINK).apply { linkName = item.target }
                        } else {
                            TarArchiveEntry(item.path, true).apply { size = item.bytes.size.toLong() }
                        }
                    entry.setLastModifiedTime(FileTime.fromMillis(TIME))
                    out.putArchiveEntry(entry)
                    out.write(item.bytes)
                    out.closeArchiveEntry()
                }
            }
        }.toByteArray()

/** [bytes] packed as [type], one that holds a single file. */
internal fun pack(
    type: ArchiveType,
    bytes: ByteArray,
): ByteArray = ByteArrayOutputStream().also { packer(type, it).use { out -> out.write(bytes) } }.toByteArray()

private fun packer(
    type: ArchiveType,
    out: OutputStream,
): OutputStream =
    when (type) {
        ArchiveType.Gzip -> GZIPOutputStream(out)
        ArchiveType.Bzip2 -> BZip2CompressorOutputStream(out)
        ArchiveType.Xz -> XZCompressorOutputStream(out, LZMA2Options.PRESET_MIN)
        else -> error("holds many files")
    }

/** A file of the test resources. */
internal fun resource(name: String): ByteArray =
    checkNotNull(TestArchives::class.java.getResourceAsStream("/$name")) { name }.use { it.readBytes() }

/** Opens archives in memory; [source] and [scratch] are what the last one used. */
internal class TestArchives(
    val scratch: MemoryScratchSpace = MemoryScratchSpace(),
) {
    lateinit var source: SeekableSource
        private set

    fun open(
        type: ArchiveType,
        bytes: ByteArray,
        password: ArchivePassword? = null,
        watch: (SeekableSource) -> SeekableSource = { it },
    ): FsResult<Archive> {
        source = MemoryChannel(bytes)
        return allArchives(scratch).open(type, watch(source), NAME, password)
    }

    fun opened(
        type: ArchiveType,
        bytes: ByteArray,
    ): Archive = (open(type, bytes) as FsResult.Ok).value

    /** As [open], for a 7z on a device where the app may use [heap] bytes. */
    fun openSevenZip(
        bytes: ByteArray,
        heap: Long,
        space: ScratchSpace = scratch,
    ): FsResult<Archive> =
        CheckedArchives { SevenZipFormat(space, heap) }.open(ArchiveType.SevenZip, MemoryChannel(bytes), NAME)

    companion object {
        /** What a file without a name is called. */
        const val NAME = "inside"
    }
}

internal fun Archive.bytes(vararg path: String): ByteArray = checkNotNull(read(path.toList())).use { it.readBytes() }

internal fun Archive.errorOf(vararg path: String) = assertThrows(FsErrorException::class.java) { bytes(*path) }.error

/** Every path in the archive, each folder with a `/` behind it. */
internal fun Archive.paths(folder: List<String> = emptyList()): List<String> =
    list(folder).orEmpty().flatMap { entry ->
        val path = folder + entry.name
        val isFolder = list(path) != null
        listOf(path.joinToString("/") + if (isFolder) "/" else "") + if (isFolder) paths(path) else emptyList()
    }

/** Reads every file. One that fails the way callers expect is fine; any other failure is not. */
internal fun Archive.readAll() =
    paths().filterNot { it.endsWith('/') }.forEach { path ->
        try {
            bytes(*path.split('/').toTypedArray())
        } catch (
            @Suppress("SwallowedException") e: FsErrorException, // the one failure a caller expects
        ) {
            return@forEach
        }
    }

/** What the `tar.xz` file [name] of the test resources unpacks to. */
internal fun unpackedResource(name: String): ByteArray =
    Compression.Xz.unpack(MemoryChannel(resource(name))).use { it.readBytes() }

internal fun ByteArray.repeated(times: Int): ByteArray =
    ByteArrayOutputStream(size * times)
        .also { out ->
            repeat(times) { ByteArrayInputStream(this).copyTo(out) }
        }.toByteArray()
