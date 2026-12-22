package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.conflict.NameConflicts
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.conflict.Placement
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.asConflictSide
import io.github.ctorres345.hemisphere.core.model.encode
import io.github.ctorres345.hemisphere.core.model.isSamePlaceAs
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * What a move adds to the walk (architecture §4 "Fast paths", "Move across volumes"): entries moved in
 * one provider `move`, and the source of each copied file deleted once its copy checked out. [steps]
 * touch the source; the place and the records are the walk's [state].
 */
internal class MoveWalk(
    private val job: JobContext,
    private val state: WalkState,
    private val target: FileSystemProvider,
    private val steps: MoveSteps,
    private val conflicts: NameConflicts,
    private val oldFiles: OldFiles,
) {
    private val sourceDue = job.cursor.takeIf { it.tempPath == null && it.currentItem == it.lastItem }?.currentItem

    private val moveDue =
        job.cursor.takeIf { it.tempPath == null && it.currentItem != null && it.currentItem != it.lastItem }

    fun isWhole(item: WalkItem): Boolean = steps.movesWhole(item.provider, item.source, item.parent.child(item.name))

    /**
     * Moves [item] in one provider `move`, so no byte is copied. A folder whose name another folder has is
     * not moved but merged: this returns that folder, for the walk to move what is inside one by one.
     *
     * The position is saved as the current item first, so a run that died after the move knows, on
     * resume, that the entry it finds gone is in the destination because of it.
     */
    suspend fun move(item: WalkItem): FsPath? =
        if (state.reachedBefore(item.position)) mergedBefore(item) else moveNow(item)

    private suspend fun moveNow(item: WalkItem): FsPath? {
        val died = moveDue?.takeIf { it.currentItem == item.position.encode() }
        state.discardPending()
        state.showTotalsOrPauseForSpace(item.source)
        val found = if (died != null && landedUnsaved(item, died)) null else item.provider.stat(item.source)
        return when (found) {
            null -> {
                null
            }

            is FsResult.Ok -> {
                move(item, found.value, died)
            }

            is FsResult.Err -> {
                state.fail(item.position, item.source, found.error)
                null
            }
        }
    }

    private suspend fun move(
        item: WalkItem,
        entry: Entry,
        died: JobCursor?,
    ): FsPath? {
        val places = conflicts.placesFor(item.incoming(entry), beforeAsking = state::readyToAsk)
        var started = died
        var merged: FsPath? = null
        var place: Placement? = places.next()
        while (place is Placement.Write) {
            merged = place.mergesInto
            val ended = merged != null || moveTo(item, place, started)
            place = if (ended) null else places.next()
            started = null
        }
        when {
            place is Placement.Skip -> state.skip(item)
            place is Placement.NoName -> state.fail(item.position, item.source, FsError.AlreadyExists)
            merged != null -> state.landed(item.position)
        }
        return merged
    }

    /** The folder an earlier run merged [item] into, or `null` when that run was done with it. */
    private suspend fun mergedBefore(item: WalkItem): FsPath? {
        val source = item.provider.stat(item.source)
        val isFolder = (source as? FsResult.Ok)?.value?.kind == Entry.Kind.Folder
        val name = conflicts.nameOf(item.source, item.name)
        val there = if (isFolder) target.folderAt(item.parent, name) else null
        if (there == null) {
            val error = (source as? FsResult.Err)?.error ?: FsError.NotFound
            state.pauseIfGone(error)
            val lost = isFolder && wasMerged(item, name)
            if (error != FsError.NotFound || lost) state.fail(item.position, item.source, error)
        }
        return there?.takeUnless { it.isSamePlaceAs(item.source) }
    }

    /**
     * Whether an earlier run merged [item] into a folder that is missing now. A folder that was skipped
     * still has the entry it met under [name]; `false` for that one.
     */
    private suspend fun wasMerged(
        item: WalkItem,
        name: String,
    ): Boolean =
        state.resumeAfter?.let { item.position.holds(it) } == true ||
            target.stat(item.parent.child(name)) == FsResult.Err(FsError.NotFound)

    /**
     * Moves [item] to [place]; `false` when that name turned out to be taken. A cancel waits until the
     * move and its Undo step are saved: a cancelled job is never resumed.
     */
    private suspend fun moveTo(
        item: WalkItem,
        place: Placement.Write,
        died: JobCursor?,
    ): Boolean {
        val to = item.parent.child(place.name)
        state.mark {
            it.copy(
                currentItem = item.position.encode(),
                target = to,
                replacing = died?.replacing,
                replaced = died?.replaced == true,
            )
        }
        return withContext(NonCancellable) {
            val stopped = place.replacing?.let { removeOld(it) }
            val moved = if (stopped == null) steps.moveWhole(item.provider, item.source, to) else FsResult.Err(stopped)
            val taken = moved == FsResult.Err(FsError.AlreadyExists)
            if (taken) {
                state.mark { it.betweenItems() }
            } else {
                saveMove(item, to, moved)
            }
            !taken
        }
    }

    /** Removes the file [asked] about; why it could not, or `null` when the name is free. */
    private suspend fun removeOld(asked: ConflictDetails): FsError? {
        val (removal, _) =
            oldFiles.replace(target, asked, state.cursor) { place, records -> state.mark(records) { place } }
        return when (removal) {
            is OldFiles.Removal.Removed, OldFiles.Removal.NothingThere -> {
                null
            }

            OldFiles.Removal.Changed -> {
                FsError.AlreadyExists
            }

            is OldFiles.Removal.Failed -> {
                removal.error
            }
        }
    }

    private suspend fun saveMove(
        item: WalkItem,
        to: FsPath,
        moved: FsResult<Entry>,
    ) {
        state.clearItem()
        when (moved) {
            is FsResult.Err -> {
                state.fail(item.position, item.source, moved.error)
            }

            is FsResult.Ok -> {
                val landed = to.parent().child(moved.value.name, moved.value.ref)
                val left = moved.value.asConflictSide()
                val undo = JobRecord(RecordType.UndoStep, landed, item.source.encode(), left)
                state.landed(item.position, itemDone = true, records = listOf(undo))
            }
        }
    }

    private suspend fun landedUnsaved(
        item: WalkItem,
        died: JobCursor,
    ): Boolean {
        val to = died.target ?: item.parent.child(item.name)
        val gone = item.provider.stat(item.source) == FsResult.Err(FsError.NotFound)
        val landed = if (gone) target.stat(to) as? FsResult.Ok else null
        if (landed != null) saveMove(item, to, landed)
        return landed != null
    }

    /**
     * The entry of [folder] an earlier run moved without saving so: it is not in the source's [listing] any
     * more, so the walk would never see it, and its Undo step would be lost.
     */
    fun movedUnsaved(
        folder: WalkItem,
        listing: List<Entry>,
    ): Entry? {
        val at = WalkPosition.decode(moveDue?.currentItem) ?: return null
        val name = at.segments.last()
        val inFolder = at == folder.position.child(name)
        return if (inFolder && listing.none { it.name == name }) Entry(name, Entry.Kind.File) else null
    }

    /** Deletes the source an earlier run left due, when [item] is that file. */
    suspend fun finishSourceDue(item: WalkItem) {
        if (sourceDue == null || item.position.encode() != sourceDue) return
        finishFile(item, job.cursor.target ?: item.parent.child(item.name), due = job.cursor)
    }

    /**
     * A move's file landed at [landed]. When a fresh `stat` of both checks out, the Undo step is saved
     * with the cursor and a mark that the source is due ([sourceDue]); then the source is deleted and
     * the mark cleared. A run that died in between finds the mark ([due]) and deletes the source
     * then. A failed check keeps the source: as a failed item, or after the Undo step as a kept source.
     */
    suspend fun finishFile(
        item: WalkItem,
        landed: FsPath,
        due: JobCursor? = null,
    ) {
        // A cancel waits until the source is deleted or kept: a cancelled job is never resumed, so a
        // cancel between the rename and the delete would leave the file complete in both places.
        withContext(NonCancellable) {
            val problem = steps.check(item.provider, item.source, landed, due)
            if (problem != null) state.pauseIfGone(FsError.Io(problem))
            if (problem != null && due == null) {
                return@withContext state.fail(item.position, item.source, FsError.Io(problem), detail = problem)
            }
            if (due == null) saveUndoWithSourceDue(item, landed)
            val kept =
                if (problem == null) {
                    steps.deleteSource(item.provider, item.source)
                } else {
                    JobRecord(RecordType.SourceKept, item.source, problem)
                }
            if (kept != null) state.pauseIfGone(FsError.Io(kept.detail))
            state.clearMark(listOfNotNull(kept))
        }
    }

    private suspend fun saveUndoWithSourceDue(
        item: WalkItem,
        landed: FsPath,
    ) {
        // The source as it is now goes with the mark, so a later run deletes it only unchanged.
        val now = (item.provider.stat(item.source) as? FsResult.Ok)?.value
        val left = (target.stat(landed) as? FsResult.Ok)?.value?.asConflictSide()
        val undo = JobRecord(RecordType.UndoStep, landed, item.source.encode(), left)
        state.landed(item.position, itemDone = true, records = listOf(undo)) {
            it.copy(
                currentItem = item.position.encode(),
                target = landed,
                sourceSize = now?.size,
                sourceModified = now?.modified?.toEpochMilli(),
            )
        }
    }
}
