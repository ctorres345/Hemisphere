package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.conflict.Incoming
import io.github.ctorres345.hemisphere.core.jobs.conflict.NameConflicts
import io.github.ctorres345.hemisphere.core.jobs.conflict.Placement
import io.github.ctorres345.hemisphere.core.jobs.failure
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
 * One run of a copy's walk (architecture §4 "What is stored"). Entries go in [WalkPosition] order;
 * on resume everything at or before the saved position is skipped, except the folders that lead
 * to it. Folders are created (an existing folder is merged into) and count as items for the
 * cursor; files go through [FileCopy]. An item that fails is recorded and the walk goes on; a
 * folder that fails skips what is inside it. The place and the progress are in [WalkState].
 *
 * A name that is taken is a conflict: [conflicts] asks before a byte is copied, and again when the name
 * was taken in the meantime. A folder kept under another name is found again on resume by that answer.
 *
 * A move ([moves]) walks the same way and adds its own steps ([MoveWalk]): an entry on the destination's
 * volume goes in one provider `move`, and every other file's source is deleted once it landed and
 * checked out (architecture §4 "Move across volumes").
 *
 * An entry the destination's limits refuse is recorded as failed without writing anything. A full
 * destination is no item's failure: it pauses the job, at the item it stopped in. Nor is a card that was
 * pulled: [state] pauses the job before it records a failure, with the cursor as saved.
 */
internal class CopyWalk(
    private val state: WalkState,
    private val target: FileSystemProvider,
    private val files: FileCopy,
    private val space: CopySpace,
    private val conflicts: NameConflicts,
    private val moves: MoveWalk? = null,
) {
    private val limits = conflicts.limits
    private val leftOut = LeftOut(state, space)
    private val entered = mutableSetOf<Int>()

    suspend fun root(
        index: Int,
        root: FsPath,
        destination: FsPath,
        source: suspend () -> FsResult<FileSystemProvider>,
    ) {
        val position = WalkPosition(index, listOf(root.name.orEmpty()))
        if (position.finishedBy(state.resumeAfter)) return
        val name = root.name ?: return state.fail(position, root, FsError.InvalidName)
        when (val found = source()) {
            is FsResult.Err -> {
                state.fail(position, root, found.error)
            }

            is FsResult.Ok -> {
                val item = WalkItem(found.value, root, name, destination, position)
                if (moves?.isWhole(item) == true) moveWhole(moves, item) else visitRoot(item)
            }
        }
    }

    /** Whether the walk went into root [index], a folder, now or maybe in an earlier run. */
    fun mayHaveEntered(index: Int): Boolean = index in entered || state.resumeAfter?.let { index <= it.root } == true

    /** Saves [records] that belong to no item of their own. */
    suspend fun record(records: List<JobRecord>) = state.checkpoint(state.cursor, records)

    /** Ends the run, see [WalkState.end]. */
    suspend fun end() = state.end()

    private suspend fun visitRoot(item: WalkItem) {
        when (val entry = item.provider.stat(item.source)) {
            is FsResult.Ok -> {
                val named = WalkItem(item.provider, item.source, entry.value.name, item.parent, item.position)
                visit(named, entry.value)
            }

            is FsResult.Err -> {
                state.pauseIfGone(entry.error)
                // HEM-48: a root a move finished in an earlier run and that is gone now is no failure.
                val movedBefore = moves != null && state.reachedBefore(item.position)
                if (movedBefore && entry.error == FsError.NotFound) return
                state.fail(item.position, item.source, entry.error)
            }
        }
    }

    private suspend fun visit(
        item: WalkItem,
        entry: Entry,
    ) {
        val passedThrough = state.reachedBefore(item.position)
        val refused = limits.check(entry.name, entry.size ?: 0)
        when {
            passedThrough && entry.kind != Entry.Kind.Folder -> {
                moves?.finishSourceDue(item)
            }

            refused != null -> {
                val recordedByEarlierRun = item.position == state.resumeAfter
                if (recordedByEarlierRun) return
                state.discardPending()
                state.showTotalsOrPauseForSpace(item.source)
                state.fail(item.position, item.source, refused)
            }

            passedThrough -> {
                passThrough(item)
            }

            entry.kind == Entry.Kind.Folder -> {
                copyFolder(item, entry)
            }

            else -> {
                copyFile(item, entry)
            }
        }
    }

    private suspend fun passThrough(item: WalkItem) {
        val name = conflicts.nameOf(item.source, item.name)
        val ontoItself = item.parent.child(name).isSamePlaceAs(item.source)
        val made = if (ontoItself) FsResult.Err(FsError.AlreadyExists) else folder(item.parent, name)
        when (made) {
            is FsResult.Ok -> {
                children(item, made.value.path)
            }

            is FsResult.Err -> {
                // HEM-48: the earlier run ended at this folder, so a file with its name means it was skipped or failed.
                val endedBefore = item.position == state.resumeAfter && made.error == FsError.AlreadyExists
                if (!endedBefore) leftOut.failFolder(item, made.error)
            }
        }
    }

    private suspend fun copyFolder(
        item: WalkItem,
        entry: Entry,
    ) {
        state.discardPending()
        val places = conflicts.placesFor(item.incoming(entry), beforeAsking = state::readyToAsk)
        var made: FsResult<DestinationFolder>
        do {
            made =
                when (val place = places.next()) {
                    is Placement.Skip -> {
                        return leftOut.skipFolder(item)
                    }

                    Placement.NoName -> {
                        return leftOut.failFolder(item, FsError.AlreadyExists)
                    }

                    is Placement.Write -> {
                        landFolder(item, place)
                    }
                }
        } while (made == FsResult.Err(FsError.AlreadyExists))
        when (made) {
            is FsResult.Ok -> {
                children(item, made.value.path)
            }

            is FsResult.Err -> {
                leftOut.failFolder(item, made.error)
            }
        }
    }

    /** Makes or merges the folder and saves that. A stop waits for both: Undo removes only folders it knows. */
    private suspend fun landFolder(
        item: WalkItem,
        place: Placement.Write,
    ): FsResult<DestinationFolder> =
        withContext(NonCancellable) {
            val made = folder(item.parent, place.name, merge = place.mergesInto != null || place.keptBefore)
            if (made is FsResult.Ok) {
                val isUndoable = moves != null && made.value.isNew
                val record =
                    if (isUndoable) JobRecord(RecordType.FolderMade, made.value.path, item.source.encode()) else null
                state.landed(item.position, records = listOfNotNull(record))
            }
            made
        }

    private suspend fun copyFile(
        item: WalkItem,
        entry: Entry,
    ) {
        val bytes = entry.size ?: 0
        var resume = state.pendingAt(item.position)
        state.discardPending(deleteTemp = resume == null)
        if (resume == null) state.showTotalsOrPauseForSpace(item.source)
        val places =
            conflicts.placesFor(
                item.incoming(entry),
                beforeAsking = { if (resume == null) state.readyToAsk() else state.pauseIfGone() },
                isOurs = { state.mayHaveLanded && files.placing.isCopyOf(it, entry) },
            )
        var place = if (resume?.tempPath != null) places.resumed(resume.replaced) else places.next()
        while (place is Placement.Write) {
            when (val outcome = files.copy(item, entry, place, resume, state)) {
                CopyOutcome.Landed -> {
                    return fileLanded(item, place, bytes)
                }

                is CopyOutcome.Failed -> {
                    return leftOut.failFile(item, outcome.error, bytes)
                }

                is CopyOutcome.NameTaken -> {
                    resume = outcome.written
                    place = places.next()
                }
            }
        }
        resume?.let { state.dropTemp(it) }
        if (place is Placement.Skip) {
            leftOut.skipFile(item, bytes)
        } else {
            leftOut.failFile(item, FsError.AlreadyExists, bytes)
        }
    }

    private suspend fun fileLanded(
        item: WalkItem,
        place: Placement.Write,
        bytes: Long,
    ) {
        space.settled(item.position, bytes)
        val landed = item.parent.child(place.name)
        if (moves == null) {
            // A stop waits for this: without the Undo step the replaced file could not come back.
            withContext(NonCancellable) {
                val undo = place.replacing?.let { tookOver(landed) }
                state.landed(item.position, itemDone = true, records = listOfNotNull(undo))
            }
        } else {
            moves.finishFile(item, landed)
        }
    }

    /** What Undo needs to know of a copy at [landed] that took a replaced file's name. */
    private suspend fun tookOver(landed: FsPath): JobRecord? =
        (target.stat(landed) as? FsResult.Ok)?.value?.let {
            JobRecord(RecordType.UndoStep, landed.parent().child(it.name, it.ref), left = it.asConflictSide())
        }

    private suspend fun moveWhole(
        moves: MoveWalk,
        item: WalkItem,
    ) {
        moves.move(item)?.let { children(item, it) }
    }

    /**
     * Reads a folder whole, hides the app's own entries, and visits the rest in walk order. A folder
     * that fails part way is recorded and not walked, so a later resume never skips entries this run
     * did not see.
     */
    private suspend fun children(
        folder: WalkItem,
        destination: FsPath,
    ) {
        entered += folder.position.root
        val entries = mutableListOf<Entry>()
        var error: FsError? = null
        folder.provider.list(folder.source).collect { batch ->
            when (batch) {
                is FsResult.Ok -> entries += batch.value
                is FsResult.Err -> error = batch.error
            }
        }
        error?.let {
            state.pauseIfGone(it)
            return record(listOf(failure(folder.source, it)))
        }
        entries.removeAll { InternalEntries.isInternal(it.name) }
        moves?.movedUnsaved(folder, entries)?.let { entries += it }
        entries.sortWith { a, b -> compareCodePoints(a.name, b.name) }
        for (child in entries) {
            val at = folder.position.child(child.name)
            if (at.finishedBy(state.resumeAfter)) continue
            val item =
                WalkItem(folder.provider, folder.source.child(child.name, child.ref), child.name, destination, at)
            if (moves?.isWhole(item) == true) moveWhole(moves, item) else visit(item, child)
        }
    }

    /**
     * Creates [name] in [parent]. With [merge] it reuses a folder already there (architecture §4), else
     * that is `AlreadyExists`, for the walk to look at the name again.
     */
    private suspend fun folder(
        parent: FsPath,
        name: String,
        merge: Boolean = true,
    ): FsResult<DestinationFolder> {
        val path = parent.child(name)
        return when (val made = target.createDirectory(path)) {
            is FsResult.Ok -> {
                FsResult.Ok(DestinationFolder(parent.child(made.value.name, made.value.ref), isNew = true))
            }

            is FsResult.Err -> {
                val there = if (merge && made.error == FsError.AlreadyExists) target.stat(path) else made
                when {
                    there is FsResult.Err -> {
                        there
                    }

                    (there as FsResult.Ok<Entry>).value.kind != Entry.Kind.Folder -> {
                        made
                    }

                    else -> {
                        FsResult.Ok(
                            DestinationFolder(parent.child(there.value.name, there.value.ref), isNew = false),
                        )
                    }
                }
            }
        }
    }

    /** A folder the walk copies into; [isNew] when this run made it. */
    private class DestinationFolder(
        val path: FsPath,
        val isNew: Boolean,
    )
}

/** This item as its conflicts see it. */
internal fun WalkItem.incoming(entry: Entry) = Incoming(source, name, entry.asConflictSide(), parent)
