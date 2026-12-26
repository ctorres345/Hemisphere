package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobState

/**
 * The folders whose entries [jobs] may have changed: those a job [touches], and those it merged something into. A
 * copied or moved folder merges into one of the same name at the destination, at any depth, and an extracted archive
 * into the folder that is named after it.
 *
 * Its keys are made once, as a thousand paths of a job can meet ten thousand folders.
 */
internal class ChangedFolders(
    jobs: List<JobState>,
) {
    private val restoredOn =
        jobs.filter { it.kind == JobKind.Restore }.flatMap { it.roots }.mapTo(
            HashSet(),
        ) { it.volume }
    private val itself = HashSet<EntryKey>()
    private val withAllBelow = HashSet<EntryKey>()

    init {
        val (restores, others) = jobs.partition { it.kind == JobKind.Restore }
        restores.flatMap { it.roots }.mapTo(restoredOn) { it.volume }
        others.forEach(::add)
    }

    private fun add(job: JobState) {
        val target = job.destination
        if (target != null) itself += target.nameKey()
        for (root in job.roots) {
            itself += root.parent().nameKey()
            withAllBelow += root.nameKey()
            val name = root.name?.let { if (job.kind == JobKind.Extract) ArchiveType.folderName(it) else it }
            if (name != null && target != null) withAllBelow += target.child(name).nameKey()
        }
    }

    operator fun contains(dir: FsPath): Boolean =
        dir.volume in restoredOn || dir.nameKey() in itself ||
            (dir.segments.size downTo 0).any { depth ->
                EntryKey.of(dir.volume, dir.segments.take(depth), dir.caseInsensitive) in withAllBelow
            }
}
