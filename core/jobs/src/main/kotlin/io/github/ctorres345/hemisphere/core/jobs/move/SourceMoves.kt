package io.github.ctorres345.hemisphere.core.jobs.move

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.copy.MoveSteps
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult

/**
 * A move's steps on the source (architecture §4 "Fast paths", "Move across volumes"). [target] is
 * the destination volume's provider. A source file is deleted only after the walk saw its copy
 * renamed into place, and a fresh `stat` of both shows two files of one size.
 */
internal class SourceMoves(
    private val target: FileSystemProvider,
) : MoveSteps {
    override fun movesWhole(
        provider: FileSystemProvider,
        root: FsPath,
        to: FsPath,
    ): Boolean = root.volume == to.volume && provider.capabilities.move

    override suspend fun check(
        provider: FileSystemProvider,
        source: FsPath,
        landed: FsPath,
        due: JobCursor?,
    ): String? {
        val copy = (target.stat(landed) as? FsResult.Ok)?.value
        val found = provider.stat(source)
        val original = (found as? FsResult.Ok)?.value
        return when {
            copy?.kind != Entry.Kind.File || copy.size == null -> COPY_UNREADABLE

            // Gone already: the copy is the file now, and its Undo step is what is left to save.
            found == FsResult.Err(FsError.NotFound) -> null

            original?.kind != Entry.Kind.File -> SOURCE_UNREADABLE

            due != null && !original.unchangedSince(due) -> SOURCE_CHANGED

            copy.size == original.size -> null

            due == null -> dropCopy(landed)

            else -> WRONG_SIZE_KEPT
        }
    }

    /** The size and time [due] saved; a field it did not save is not compared. */
    private fun Entry.unchangedSince(due: JobCursor): Boolean {
        val time = modified?.toEpochMilli()
        return (due.sourceSize == null || due.sourceSize == size) &&
            (due.sourceModified == null || due.sourceModified == time)
    }

    /** A copy of the wrong size is this job's own (its place was saved before the rename): deleted. */
    private suspend fun dropCopy(landed: FsPath): String =
        if (target.delete(landed) is FsResult.Ok) WRONG_SIZE else WRONG_SIZE_KEPT

    override suspend fun deleteSource(
        provider: FileSystemProvider,
        source: FsPath,
    ): JobRecord? =
        when (val deleted = provider.delete(source)) {
            is FsResult.Ok -> null
            is FsResult.Err -> deleted.error.takeIf { it != FsError.NotFound }?.let { kept(source, it) }
        }

    private fun kept(
        source: FsPath,
        error: FsError,
    ) = JobRecord(RecordType.SourceKept, source, "Copied, source kept: ${describe(error)}")

    private companion object {
        const val COPY_UNREADABLE = "The copy could not be checked; the source was kept"
        const val SOURCE_UNREADABLE = "The source could not be checked; it was kept"
        const val WRONG_SIZE = "The copy had another size than the source: it was deleted and the source kept"
        const val SOURCE_CHANGED = "The source changed after it was copied; both were kept"
        const val WRONG_SIZE_KEPT = "The copy has another size than the source; both were kept"
    }
}
