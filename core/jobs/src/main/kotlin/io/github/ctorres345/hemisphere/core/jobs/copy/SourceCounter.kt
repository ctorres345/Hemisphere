package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.conflict.nameKey
import io.github.ctorres345.hemisphere.core.jobs.trash.entries
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeLimits

/** Something a copy's walk deals with, and the [bytes] it brings to the destination. */
internal data class CountedItem(
    val position: WalkPosition,
    val bytes: Long = 0,
    /**
     * False for a file whose name is already taken at the destination: whether it brings its bytes there is
     * the user's answer, so only the check of that file alone covers it.
     */
    val staysThere: Boolean = true,
)

/**
 * The counting pass (architecture §4 "Counting"): reports each item a copy's walk still has ahead of
 * it after [resumeAfter] to [onItem], in walk order. It follows the rules of [CopyWalk], so both
 * agree on what an item is: one per file, per entry moved whole, unreachable or without a name, and
 * per entry [limits] refuse (no bytes, and nothing inside a refused folder). Other folders are no
 * items, and a folder that cannot be read counts as empty.
 */
internal class SourceCounter(
    private val limits: VolumeLimits,
    private val resumeAfter: WalkPosition?,
    private val onItem: (CountedItem) -> Unit,
) {
    private class DestinationFolder(
        val provider: FileSystemProvider,
        val path: FsPath,
        val entriesByName: Map<EntryKey, Entry>,
        /** Entries move here in one call each, without a byte copied. */
        val movesWhole: Boolean,
    )

    /** Counts every root; [move] tells which of them go to [destination] whole, without a byte copied. */
    suspend fun roots(
        roots: List<FsPath>,
        destination: FsPath,
        target: FileSystemProvider,
        move: MoveSteps?,
        source: suspend (FsPath) -> FsResult<FileSystemProvider>,
    ) {
        val listed = destinationFolder(target, destination, movesWhole = false)
        roots.forEachIndexed { index, root ->
            val name = root.name
            val position = WalkPosition(index, listOf(name.orEmpty()))
            if (!position.finishedBy(resumeAfter)) {
                val provider = if (name == null) null else (source(root) as? FsResult.Ok)?.value
                val whole =
                    provider != null && move?.movesWhole(provider, root, destination.child(name.orEmpty())) == true
                val taken = listed.entriesByName[limits.nameKey(destination, name.orEmpty())]
                val asked = provider.takeUnless { whole && taken?.kind != Entry.Kind.Folder }
                val entry = (asked?.stat(root) as? FsResult.Ok)?.value
                val there = DestinationFolder(target, destination, listed.entriesByName, whole)
                if (provider == null || entry == null) {
                    item(CountedItem(position))
                } else {
                    entry(provider, root, entry, position, there)
                }
            }
        }
    }

    /** Counts what is inside [folder], as if nothing were at the destination yet. */
    suspend fun inside(
        provider: FileSystemProvider,
        folder: FsPath,
        position: WalkPosition,
    ) = inside(provider, folder, position, there = null)

    private suspend fun inside(
        provider: FileSystemProvider,
        folder: FsPath,
        position: WalkPosition,
        there: DestinationFolder?,
    ) {
        val children = provider.entries(folder, missingIsEmpty = false).orEmpty()
        for (child in children.sortedWith { a, b -> compareCodePoints(a.name, b.name) }) {
            if (InternalEntries.isInternal(child.name)) continue
            entry(provider, folder.child(child.name, child.ref), child, position.child(child.name), there)
        }
    }

    private suspend fun entry(
        provider: FileSystemProvider,
        path: FsPath,
        entry: Entry,
        position: WalkPosition,
        there: DestinationFolder?,
    ) {
        val taken = there?.entriesByName?.get(limits.nameKey(there.path, entry.name))
        when {
            position.finishedBy(resumeAfter) -> {
                Unit
            }

            there?.movesWhole == true && !(entry.kind == Entry.Kind.Folder && taken?.kind == Entry.Kind.Folder) -> {
                item(CountedItem(position))
            }

            there?.movesWhole != true && limits.check(entry.name, entry.size ?: 0) != null -> {
                item(CountedItem(position))
            }

            entry.kind == Entry.Kind.Folder -> {
                val merged =
                    taken?.let {
                        destinationFolder(
                            there.provider,
                            there.path.child(it.name, it.ref),
                            there.movesWhole,
                        )
                    }
                inside(provider, path, position, merged)
            }

            else -> {
                item(CountedItem(position, entry.size ?: 0, staysThere = taken == null))
            }
        }
    }

    private suspend fun destinationFolder(
        provider: FileSystemProvider,
        path: FsPath,
        movesWhole: Boolean,
    ) = DestinationFolder(
        provider,
        path,
        provider.entries(path, missingIsEmpty = true).orEmpty().associateBy { limits.nameKey(path, it.name) },
        movesWhole,
    )

    private fun item(found: CountedItem) {
        if (found.position != resumeAfter) onItem(found)
    }
}
