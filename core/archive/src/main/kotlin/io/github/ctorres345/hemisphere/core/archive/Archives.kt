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
     * [name] is given to a file the archive has no name for, such as the one in a `.gz`.
     *
     * The archive owns [source] from here: it is closed with it, or at once when this fails. A packed tar and a
     * single packed file have no list, so all of it is unpacked once to find out. [source] can end that, and any
     * later reading, by throwing a `CancellationException`, which comes out as it is.
     */
    fun open(
        type: ArchiveType,
        source: SeekableSource,
        name: String,
        refuses: (String) -> Boolean = { false },
    ): FsResult<Archive>
}

/** What an archive holds, as a folder tree with only safe names in it. It needs nothing of the archive any more. */
interface ArchiveContents {
    /** The entries right in the folder at [path], names from the top of the archive; `null` when it is no folder. */
    fun list(path: List<String>): List<Entry>?

    /** The entry at [path], or `null`. The top is a folder without a name. */
    fun entry(path: List<String>): Entry?
}

/** An open archive. */
interface Archive :
    ArchiveContents,
    Closeable {
    /** What it holds, to keep after it is closed. */
    val contents: ArchiveContents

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
     *
     * Some archives can only be unpacked from the start. [isWantedLater] tells for the path of a file whether it may
     * still be read after this one: when such an archive comes by it on the way, it is kept on internal storage if
     * there is room, so that the archive is not unpacked again for every file.
     */
    fun read(
        path: List<String>,
        isWantedLater: (List<String>) -> Boolean = { true },
    ): InputStream?
}

internal class CheckedArchives(
    private val formatOf: (ArchiveType) -> ArchiveFormat,
) : Archives {
    override fun open(
        type: ArchiveType,
        source: SeekableSource,
        name: String,
        refuses: (String) -> Boolean,
    ): FsResult<Archive> {
        var opened: Archive? = null
        return try {
            opened = readingArchive { checked(formatOf(type), MarkedSource(source), name, refuses) }
            FsResult.Ok(opened)
        } catch (e: FsErrorException) {
            FsResult.Err(e.error)
        } finally {
            if (opened == null) runCatching { source.close() }
        }
    }

    private fun checked(
        format: ArchiveFormat,
        source: SeekableSource,
        name: String,
        refuses: (String) -> Boolean,
    ): Archive {
        val size = source.size()
        val reader = format.open(source, name)
        if (reader.entries.any { it.isLocked }) throw FsErrorException(FsError.PasswordNeeded)
        if (looksLikeABomb(reader.entries, size)) throw FsErrorException(FsError.Unsafe)
        return OpenArchive(reader, ArchiveTree.of(reader.entries, refuses))
    }
}

private class OpenArchive(
    private val reader: ArchiveReader,
    private val tree: ArchiveTree,
) : Archive,
    ArchiveContents by tree {
    override val contents get() = tree

    override val leftOut = tree.leftOut

    override fun read(
        path: List<String>,
        isWantedLater: (List<String>) -> Boolean,
    ): InputStream? =
        tree.at(path)?.file?.let { file ->
            CheckedStream(file) { reader.read(file) { other -> tree.pathOf(other)?.let(isWantedLater) == true } }
        }

    override fun close() = reader.close()
}
