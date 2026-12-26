package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import java.io.InputStream

/** One file packed on its own, such as `game.iso.gz`. Its size is not known before all of it was unpacked once. */
internal class PackedFileFormat(
    private val compression: Compression,
) : ArchiveFormat {
    override fun open(
        source: SeekableSource,
        name: String,
        password: ArchivePassword?,
    ): ArchiveReader {
        val entry =
            compression.unpack(source).use {
                it.passOver()
                ArchiveEntry(name, ArchiveEntry.Kind.File, size = it.count, modified = it.modified)
            }
        return object : ArchiveReader {
            override val entries = listOf(entry)

            override fun read(
                entry: ArchiveEntry,
                isWantedLater: (ArchiveEntry) -> Boolean,
            ): InputStream = compression.unpack(source)

            override fun close() = source.close()
        }
    }
}
