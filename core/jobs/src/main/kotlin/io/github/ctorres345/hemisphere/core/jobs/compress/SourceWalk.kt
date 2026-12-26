package io.github.ctorres345.hemisphere.core.jobs.compress

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.copy.compareCodePoints
import io.github.ctorres345.hemisphere.core.jobs.orThrow
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.KeepBothNames
import io.github.ctorres345.hemisphere.core.model.VolumeLimits

/** An entry on its way into the zip as [path], and where it is now. */
internal class Packed(
    val path: List<String>,
    val source: FsPath,
    val entry: Entry,
    val provider: FileSystemProvider,
)

/**
 * Goes through [roots] and all they hold, a folder before what is in it, each folder's entries in the order a copy
 * takes them. The app's own entries are left out, and so is what [isLeftOut] names below a root. Only the folders that
 * lead to the place it is at are in memory. [next] throws an `FsErrorException` for an entry that cannot be read, which
 * is then [current].
 */
internal class SourceWalk(
    roots: List<FsPath>,
    private val providerOf: suspend (FsPath) -> FsResult<FileSystemProvider>,
    private val isLeftOut: (FsPath) -> Boolean = { false },
) {
    /** Where to go next, the last one first. */
    private val ahead = ArrayDeque<suspend () -> Packed>()
    private val rootNames = mutableSetOf<String>()

    /** The entry [next] gave last, or could not read. */
    var current: FsPath? = null
        private set

    init {
        roots.asReversed().forEach { ahead += { rootAt(it) } }
    }

    /** The next entry, or `null` after the last one. */
    suspend fun next(): Packed? {
        val item = ahead.removeLastOrNull()?.invoke() ?: return null
        current = item.source
        if (item.entry.kind == Entry.Kind.Folder) ahead += childrenOf(item).asReversed().map { suspend { it } }
        return item
    }

    private suspend fun rootAt(root: FsPath): Packed {
        current = root
        val provider = providerOf(root).orThrow()
        val entry = provider.stat(root).orThrow()
        return Packed(listOf(freeName(entry)), root, entry, provider)
    }

    /**
     * What a search found can come from several folders and have one name. In the zip only one of them would be found
     * again, so the others get a number. Case does not make a difference, as it does not on a FAT card.
     */
    private fun freeName(entry: Entry): String =
        KeepBothNames
            .free(entry.name, entry.kind, VolumeLimits.NONE) { it.lowercase() in rootNames }
            .also { rootNames += it.lowercase() }

    private suspend fun childrenOf(folder: Packed): List<Packed> {
        val entries = mutableListOf<Entry>()
        folder.provider.list(folder.source).collect { entries += it.orThrow() }
        return entries
            .filterNot { InternalEntries.isInternal(it.name) }
            .sortedWith { a, b -> compareCodePoints(a.name, b.name) }
            .map { Packed(folder.path + it.name, folder.source.child(it.name, it.ref), it, folder.provider) }
            .filterNot { isLeftOut(it.source) }
    }
}

/** How many entries a walk finds, and the bytes of their files. What cannot be read counts as nothing. */
internal suspend fun SourceWalk.total(): JobProgress {
    var items = 0L
    var bytes = 0L
    while (true) {
        val entry =
            try {
                next()?.entry ?: return JobProgress(itemsTotal = items, bytesTotal = bytes)
            } catch (ignored: FsErrorException) {
                continue
            }
        items++
        if (entry.kind == Entry.Kind.File) bytes += entry.size ?: 0
    }
}
