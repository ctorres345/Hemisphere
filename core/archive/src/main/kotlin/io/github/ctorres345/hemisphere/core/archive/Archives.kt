package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import java.io.Closeable
import java.io.InputStream

/** Opens archives of every [ArchiveType] (architecture §3 "Archives"). Calls block: use an IO dispatcher. */
interface Archives {
    /**
     * Reads the list of what [source], an archive of type [type], holds, and checks it. `Unsafe` for a zip bomb,
     * `Damaged` for a list that cannot be read, `PasswordNeeded` when a file in it is locked: half of what an
     * archive holds helps nobody. [refuses] names the caller does not want written, at any depth.
     * The archive owns [source] from here: it is closed with it, or at once when this fails.
     */
    fun open(
        type: ArchiveType,
        source: SeekableSource,
        refuses: (String) -> Boolean = { false },
    ): FsResult<Archive>
}

/** An open archive as a folder tree with only safe names in it. */
interface Archive : Closeable {
    /** The entries right in the folder at [path], names from the top of the archive; `null` when it is no folder. */
    fun list(path: List<String>): List<Entry>?

    /** The entry at [path], or `null`. The top is a folder without a name. */
    fun entry(path: List<String>): Entry?

    /**
     * The entries left out of the tree, by the text the archive has: links, a path with `..`, too deep a path, a
     * refused name, or a file where the archive also has a folder. Of two files at one path the last one counts and
     * the first is not told, as other tools do it.
     */
    val leftOut: List<String>

    /**
     * The bytes of the file at [path], or `null` when it is no file. The stream fails with an `FsErrorException`:
     * `Unsupported` for a way to pack that is not known, or `Damaged` when the bytes are not those the list
     * promised, and never gives more than it promised.
     */
    fun read(path: List<String>): InputStream?
}

internal class CheckedArchives(
    private val formatOf: (ArchiveType) -> ArchiveFormat,
) : Archives {
    override fun open(
        type: ArchiveType,
        source: SeekableSource,
        refuses: (String) -> Boolean,
    ): FsResult<Archive> {
        val opened =
            try {
                FsResult.Ok(readingArchive { checked(formatOf(type), MarkedSource(source), refuses) })
            } catch (e: FsErrorException) {
                FsResult.Err(e.error)
            }
        if (opened is FsResult.Err) runCatching { source.close() }
        return opened
    }

    private fun checked(
        format: ArchiveFormat,
        source: SeekableSource,
        refuses: (String) -> Boolean,
    ): Archive {
        val size = source.size()
        val reader = format.open(source)
        if (reader.entries.any { it.isLocked }) throw FsErrorException(FsError.PasswordNeeded)
        if (looksLikeABomb(reader.entries, size)) throw FsErrorException(FsError.Unsafe)
        return OpenArchive(reader, ArchiveTree.of(reader.entries, refuses))
    }
}

private class OpenArchive(
    private val reader: ArchiveReader,
    private val tree: ArchiveTree,
) : Archive {
    override val leftOut = tree.leftOut

    override fun list(path: List<String>): List<Entry>? = tree.at(path)?.children?.map { (name, it) -> it.entry(name) }

    override fun entry(path: List<String>): Entry? = tree.at(path)?.entry(path.lastOrNull().orEmpty())

    override fun read(path: List<String>): InputStream? =
        tree.at(path)?.file?.let { file -> CheckedStream(file) { reader.read(file) } }

    override fun close() = reader.close()
}
