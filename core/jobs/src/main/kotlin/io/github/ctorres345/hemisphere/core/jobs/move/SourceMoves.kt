package io.github.ctorres345.hemisphere.core.jobs.move

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.copy.MoveSteps
import io.github.ctorres345.hemisphere.core.jobs.copy.unchangedSince
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.jobs.trash.entries
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult

/**
 * A move's steps on the source (architecture §4 "Fast paths", "Move across volumes"). [target] is
 * the destination volume's provider. A source file is deleted only after the walk saw its copy
 * renamed into place, a fresh `stat` of both shows two files of one size, and the copy's folder was
 * synced ([FileSystemProvider.syncFolder]): the copy's name must reach its volume before the source's
 * removal reaches the other, or a power cut in between leaves the file under no name the user sees (HEM-96).
 * The sync is best effort: a folder that cannot be synced does not keep the source.
 */
internal class SourceMoves(
    private val target: FileSystemProvider,
) : MoveSteps {
    override fun movesWhole(
        provider: FileSystemProvider,
        root: FsPath,
        to: FsPath,
    ): Boolean = root.volume == to.volume && provider.capabilities.move

    override suspend fun moveWhole(
        provider: FileSystemProvider,
        root: FsPath,
        to: FsPath,
    ): FsResult<Entry> {
        val wasFree = target.stat(to) == FsResult.Err(FsError.NotFound)
        val moved = provider.move(root, to)
        val landed = if (moved is FsResult.Err && wasFree) target.stat(to) as? FsResult.Ok else null
        return landed?.takeIf { provider.surelyGone(root) } ?: moved
    }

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
            found == FsResult.Err(FsError.NotFound) && provider.surelyGone(source) -> null

            original?.kind != Entry.Kind.File -> SOURCE_UNREADABLE

            due != null && !original.unchangedSince(due) -> SOURCE_CHANGED

            copy.size == original.size -> null.also { target.syncFolder(landed.parent()) }

            due == null -> dropCopy(landed)

            else -> WRONG_SIZE_KEPT
        }
    }

    /** A copy of the wrong size is this job's own (its place was saved before the rename): deleted. */
    private suspend fun dropCopy(landed: FsPath): String =
        if (target.delete(landed) is FsResult.Ok) WRONG_SIZE else WRONG_SIZE_KEPT

    override suspend fun deleteSource(
        provider: FileSystemProvider,
        source: FsPath,
    ): JobRecord? =
        when (val deleted = provider.delete(source)) {
            is FsResult.Ok -> {
                null
            }

            is FsResult.Err -> {
                val gone = deleted.error == FsError.NotFound && provider.surelyGone(source)
                if (gone) null else kept(source, deleted.error)
            }
        }

    /**
     * Whether [path] is really gone: its folder can be listed and does not hold it. `NotFound` alone
     * is no proof, as a card that was pulled out, or a SAF query that failed, answers the same.
     */
    private suspend fun FileSystemProvider.surelyGone(path: FsPath): Boolean =
        entries(path.parent(), missingIsEmpty = false)
            ?.none { it.name.equals(path.name, ignoreCase = path.caseInsensitive) } == true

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
