package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.conflict.NameConflicts
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Walks a job's roots with the counting pass beside it, for copy and move. [chunkSize] is the buffer
 * of one read and write; every [checkpointBytes] of one file the sink is flushed and `bytesDone`
 * saved, so a killed job resumes close to where it was. [oldFiles] removes what a Replace answer gives up.
 */
internal class CountedCopy(
    private val volumes: VolumeRepository,
    private val oldFiles: OldFiles,
    private val ioDispatcher: CoroutineDispatcher,
    private val chunkSize: Int,
    private val checkpointBytes: Long,
) {
    /**
     * Copies (or with [move] moves) every root into [destination], served by [target]. The walk never
     * waits for the count, and a count still going when the walk is over is dropped. The caller ends
     * the returned walk. [source] serves the roots: their volume, unless something else holds what they do.
     */
    suspend fun run(
        job: JobContext,
        destination: FsPath,
        target: FileSystemProvider,
        move: MoveSteps? = null,
        source: suspend (FsPath) -> FsResult<FileSystemProvider> = { volumes.awaitProvider(it.volume) },
    ): CopyWalk {
        val roots = job.request.roots
        val limits = volumes.limitsFor(destination.volume).orFail()
        val resumeAfter = WalkPosition.decode(job.cursor.lastItem)
        val freedRoots = roots.indices.filter { move != null && roots[it].volume == destination.volume }.toSet()
        val space = CopySpace(target, destination.volume, limits, resumeAfter, freedRoots)
        val counter = SourceCounter(limits, resumeAfter, space::counted)
        val jobVolumes = JobVolumes(volumes, job.request)
        val placing = FilePlacing(target, oldFiles, jobVolumes)
        val files = FileCopy(job, placing, space, ioDispatcher, CopySizes(chunkSize, checkpointBytes))
        val state = WalkState(job, target, space, jobVolumes, moving = move != null)
        val conflicts = NameConflicts(job, target, limits, oldFiles)
        val moves = move?.let { MoveWalk(job, state, target, it, conflicts, oldFiles) }
        val walk = CopyWalk(state, target, files, space, conflicts, moves)
        coroutineScope {
            val counting =
                launch {
                    counter.roots(roots, destination, target, move, source)
                    space.countEnded()
                }
            roots.forEachIndexed { index, root ->
                walk.root(index, root, destination) { source(root) }
            }
            counting.cancel()
        }
        return walk
    }
}
