package io.github.ctorres345.hemisphere.core.jobs.move

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.copy.WalkPosition
import io.github.ctorres345.hemisphere.core.jobs.copy.discardTemp
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobRequest

/**
 * Settles the item a cancelled move stopped in, from the cursor its run saved, so the entry ends in
 * exactly one place (architecture §4 "Move across volumes"). A cancelled job is never resumed, and a
 * run that died mid-item and was then cancelled left that item's last steps undone:
 * - the source was due (its Undo step is saved): the source is deleted once the copy checks out
 *   and the source is unchanged; else it is kept and recorded, as a resumed run does;
 * - the file was renamed into place (marked rename-due) but no Undo step was saved: the copy is
 *   deleted, as the source still holds the file, so the cancel leaves it where it was;
 * - a whole root was moved but no Undo step was saved: the root is moved back.
 * Otherwise only a temp file is left, and it is deleted. Every step is best effort.
 */
internal class CancelledMove(
    private val volumes: VolumeRepository,
) {
    suspend fun settle(
        request: JobRequest,
        cursor: JobCursor,
    ): List<JobRecord> {
        val item = item(request, cursor)
        val steps = item?.let { SourceMoves(it.target) }
        when {
            item == null || steps == null -> {
                volumes.discardTemp(cursor)
            }

            cursor.tempPath != null -> {
                undoRename(item, cursor)
            }

            cursor.currentItem == cursor.lastItem -> {
                // As a resumed run does: the Undo step is saved, so a kept source is recorded.
                val problem = steps.check(item.source, item.from, item.to, due = cursor)
                val kept = problem?.let { JobRecord(RecordType.SourceKept, item.from, it) }
                return listOfNotNull(kept ?: steps.deleteSource(item.source, item.from))
            }

            item.whole && steps.movesWhole(item.source, item.from, item.to) -> {
                moveBack(item.source, item.from, item.to)
            }
        }
        return emptyList()
    }

    /** The item the cursor stopped in: its source and destination paths and their providers. */
    private class Item(
        val source: FileSystemProvider,
        val target: FileSystemProvider,
        val from: FsPath,
        val to: FsPath,
        val whole: Boolean,
    )

    private fun item(
        request: JobRequest,
        cursor: JobCursor,
    ): Item? {
        val position = WalkPosition.decode(cursor.currentItem)
        val root = position?.let { request.roots.getOrNull(it.root) }
        val destination = request.destination
        val source = root?.let(::provider)
        val target = destination?.let(::provider)
        if (position == null || source == null || target == null) return null
        return Item(
            source = source,
            target = target,
            from = position.segments.drop(1).fold(checkNotNull(root)) { path, name -> path.child(name) },
            to = position.segments.fold(checkNotNull(destination)) { path, name -> path.child(name) },
            whole = position.segments.size == 1,
        )
    }

    private fun provider(path: FsPath): FileSystemProvider? = (volumes.providerFor(path.volume) as? FsResult.Ok)?.value

    /** Deletes the temp file, or, when it was renamed into place, the copy that matches the source. */
    private suspend fun undoRename(
        item: Item,
        cursor: JobCursor,
    ) {
        val temp = checkNotNull(cursor.tempPath)
        val tempEntry = item.target.stat(temp)
        val stillTemp = (tempEntry as? FsResult.Ok)?.value?.name?.startsWith(InternalEntries.COPY_TEMP_PREFIX) == true
        if (stillTemp || (tempEntry is FsResult.Err && tempEntry.error != FsError.NotFound)) {
            return volumes.discardTemp(cursor)
        }
        val copy = (item.target.stat(item.to) as? FsResult.Ok)?.value
        val original = (item.source.stat(item.from) as? FsResult.Ok)?.value
        // Only the place saved right before the rename is marked, so the file under the final name is
        // this job's. Its time is not compared: SAF cannot set it, and FAT rounds it.
        // The source still holds the file (changed or not), so this job's copy is the one to go.
        if (cursor.renameDue && copy.isFileOf(cursor.sourceSize) && original?.kind == Entry.Kind.File) {
            item.target.delete(item.to)
        }
    }

    /** Moves a root back when it is gone and its destination is there: the move landed unrecorded. */
    private suspend fun moveBack(
        provider: FileSystemProvider,
        root: FsPath,
        to: FsPath,
    ) {
        if (provider.stat(root) == FsResult.Err(FsError.NotFound) && provider.stat(to) is FsResult.Ok) {
            provider.move(to, root)
        }
    }

    private fun Entry?.isFileOf(size: Long?): Boolean =
        this?.kind == Entry.Kind.File && size != null && this.size == size
}
