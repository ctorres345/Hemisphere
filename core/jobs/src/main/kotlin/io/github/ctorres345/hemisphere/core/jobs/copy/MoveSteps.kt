package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult

/**
 * What a move adds to the copy walk (architecture §4 "Fast paths", "Move across volumes"); a copy
 * has none. The walk keeps the order and the cursor; these steps touch the source.
 */
internal interface MoveSteps {
    /** Whether [root] goes to [to] in one provider `move` (same volume, `move` capability). */
    fun movesWhole(
        provider: FileSystemProvider,
        root: FsPath,
        to: FsPath,
    ): Boolean

    /**
     * Moves [root] to [to] in one provider `move`. A provider may move the entry and still answer with
     * an error (SAF, when it cannot read the moved document back), so after an error the root counts
     * as moved when it is surely gone and [to], free before the call, is there.
     */
    suspend fun moveWhole(
        provider: FileSystemProvider,
        root: FsPath,
        to: FsPath,
    ): FsResult<Entry>

    /**
     * Why the file at [landed] cannot stand in for [source], from a fresh `stat` of each (both files,
     * same size), or `null` when the source may go (or is already gone). Without [due] the copy just
     * landed in this run (no Undo step saved yet), so a copy of the wrong size is this job's own and
     * is deleted. With [due], the cursor an earlier run saved with the Undo step, the source must
     * still have the size and time saved there, and nothing is deleted.
     * Before it answers that a source that is still there may go, it has the copy's folder synced.
     */
    suspend fun check(
        provider: FileSystemProvider,
        source: FsPath,
        landed: FsPath,
        due: JobCursor?,
    ): String?

    /** Deletes the source file; a [JobRecord] of the kept source when that fails, else `null`. */
    suspend fun deleteSource(
        provider: FileSystemProvider,
        source: FsPath,
    ): JobRecord?
}
