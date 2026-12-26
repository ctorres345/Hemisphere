package io.github.ctorres345.hemisphere.core.jobs.compress

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.copy.compareCodePoints
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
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
    private fun freeName(entry: Entry): String {
        val isTaken = { name: String -> name.lowercase() in rootNames }
        val name =
            if (isTaken(entry.name)) {
                KeepBothNames.next(entry.name, entry.kind, VolumeLimits.NONE, isTaken) ?: entry.name
            } else {
                entry.name
            }
        rootNames += name.lowercase()
        return name
    }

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

internal fun <T> FsResult<T>.orThrow(): T =
    when (this) {
        is FsResult.Ok -> value
        is FsResult.Err -> throw FsErrorException(error)
    }

/** The files a walk finds and their bytes. What cannot be read counts as nothing. */
internal suspend fun SourceWalk.count(onItem: (Long) -> Unit) {
    while (true) {
        val item =
            try {
                next() ?: return
            } catch (ignored: FsErrorException) {
                continue
            }
        onItem(if (item.entry.kind == Entry.Kind.File) item.entry.size ?: 0 else 0)
    }
}
