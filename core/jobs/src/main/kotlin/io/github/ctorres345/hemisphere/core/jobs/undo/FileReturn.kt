package io.github.ctorres345.hemisphere.core.jobs.undo

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.conflict.Placement
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyOutcome
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyProgress
import io.github.ctorres345.hemisphere.core.jobs.copy.CopySizes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopySpace
import io.github.ctorres345.hemisphere.core.jobs.copy.FileCopy
import io.github.ctorres345.hemisphere.core.jobs.copy.FilePlacing
import io.github.ctorres345.hemisphere.core.jobs.copy.WalkItem
import io.github.ctorres345.hemisphere.core.jobs.copy.WalkPosition
import io.github.ctorres345.hemisphere.core.jobs.copy.deleteTemp
import io.github.ctorres345.hemisphere.core.jobs.copy.pauseForSpace
import io.github.ctorres345.hemisphere.core.jobs.move.SourceMoves
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Takes one file back to another volume, as a move across volumes does: copied through a temp file, checked,
 * and only then deleted where it was. A stopped copy goes on from its saved place.
 */
internal class FileReturn(
    private val job: JobContext,
    private val volumes: VolumeRepository,
    private val copying: Copying,
) {
    private val copies = mutableMapOf<VolumeId, FileCopy>()

    /** Moves [from] back to [to], each with its provider; [stopped] is the place of a copy an earlier run began. */
    suspend fun copyBack(
        from: Pair<FileSystemProvider, FsPath>,
        to: Pair<FileSystemProvider, FsPath>,
        at: WalkPosition,
        stopped: JobCursor?,
        progress: CopyProgress,
    ): UndoProblem? {
        val (source, path) = from
        val (target, place) = to
        val file =
            when (val entry = source.stat(path)) {
                is FsResult.Ok -> entry.value
                is FsResult.Err -> return UndoProblem(entry.error)
            }
        val name = place.name.orEmpty()
        val item = WalkItem(source, path, name, place.parent(), at)
        return when (val outcome = copyTo(target, place).copy(item, file, Placement.Write(name), stopped, progress)) {
            CopyOutcome.Landed -> {
                deleteCopied(source, path, SourceMoves(target), place)
            }

            is CopyOutcome.Failed -> {
                if (outcome.error == FsError.NoSpace) {
                    progress.checkpoint(progress.cursor.copy(currentItem = at.encode()))
                    pauseForSpace()
                }
                UndoProblem(outcome.error)
            }

            is CopyOutcome.NameTaken -> {
                outcome.written?.let { written ->
                    written.tempPath?.let { target.deleteTemp(it) }
                    progress.bytes(-written.bytesDone, path)
                }
                UndoProblem(UndoProblem.TAKEN)
            }
        }
    }

    /** A stop waits for this, so the file never stays in both places. */
    private suspend fun deleteCopied(
        source: FileSystemProvider,
        path: FsPath,
        moves: SourceMoves,
        place: FsPath,
    ): UndoProblem? =
        withContext(NonCancellable) {
            val problem = moves.check(source, path, place, due = null) ?: moves.deleteSource(source, path)?.detail
            problem?.let { UndoProblem(it, FsError.Io(it)) }
        }

    private fun copyTo(
        target: FileSystemProvider,
        place: FsPath,
    ): FileCopy =
        copies.getOrPut(place.volume) {
            val limits = volumes.limitsFor(place.volume).orFail()
            val space = CopySpace(target, place.volume, limits, resumeAfter = null, freedRoots = emptySet())
            val placing = FilePlacing(target, copying.oldFiles, copying.jobVolumes)
            FileCopy(job, placing, space, copying.ioDispatcher, copying.sizes)
        }

    /** What the copies of one run share. */
    class Copying(
        val oldFiles: OldFiles,
        val jobVolumes: JobVolumes,
        val ioDispatcher: CoroutineDispatcher,
        val sizes: CopySizes,
    )
}
