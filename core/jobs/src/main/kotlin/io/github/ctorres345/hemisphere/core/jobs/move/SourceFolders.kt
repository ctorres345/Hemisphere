package io.github.ctorres345.hemisphere.core.jobs.move

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.copy.compareCodePoints
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.encode
import io.github.ctorres345.hemisphere.core.model.isSamePlaceAs

/**
 * Removes a move's source folders once its files are moved (architecture §4 "Move across volumes"):
 * one by one, deepest first, each only while it is empty ([FileSystemProvider.deleteEmptyFolder]),
 * never a recursive delete. A folder is removed only when its copy exists in the destination, so a
 * folder the walk never made stays. A removed folder is recorded with its copy; a folder that still holds
 * entries (a file that failed, was kept, or arrived during the move) stays and is recorded.
 *
 * It holds no cursor: a resumed move runs it again, and folders already removed are not found.
 * [save] writes records, as the walk does, [volumes] pauses the job when a card was pulled, and [keptName]
 * is the name a conflict answer gave a folder.
 */
internal class SourceFolders(
    private val target: FileSystemProvider,
    private val volumes: JobVolumes,
    private val save: suspend (List<JobRecord>) -> Unit,
    private val keptName: (FsPath) -> String?,
) {
    /**
     * Cleans [source], a move's root, whose copy is [copy] unless a conflict answer renamed it. A root
     * that is a file or is gone is left.
     */
    suspend fun clean(
        provider: FileSystemProvider,
        source: FsPath,
        copy: FsPath,
    ) {
        val entry = (provider.stat(source) as? FsResult.Ok)?.value ?: return
        if (entry.kind == Entry.Kind.Folder) folder(provider, source, copy)
    }

    private suspend fun folder(
        provider: FileSystemProvider,
        source: FsPath,
        unnamed: FsPath,
    ) {
        val copy = keptName(source)?.let { unnamed.parent().child(it) } ?: unnamed
        val children = (if (copy.isSamePlaceAs(source)) null else folders(provider, source)) ?: return
        for (child in children) folder(provider, source.child(child.name, child.ref), copy.child(child.name))
        if ((target.stat(copy) as? FsResult.Ok)?.value?.kind == Entry.Kind.Folder) remove(provider, source, copy)
    }

    private suspend fun remove(
        provider: FileSystemProvider,
        source: FsPath,
        copy: FsPath,
    ) {
        when (val removed = provider.deleteEmptyFolder(source)) {
            is FsResult.Ok -> {
                val record =
                    if (removed.value) {
                        JobRecord(RecordType.SourceFolderRemoved, source, copy.encode())
                    } else {
                        JobRecord(RecordType.SourceKept, source, NOT_EMPTY)
                    }
                save(listOf(record))
            }

            is FsResult.Err -> {
                volumes.pauseIfGone(removed.error)
                if (removed.error != FsError.NotFound) save(listOf(kept(source, removed.error)))
            }
        }
    }

    /** The folders directly in [source], in walk order; `null` when it cannot be read. */
    private suspend fun folders(
        provider: FileSystemProvider,
        source: FsPath,
    ): List<Entry>? {
        val found = mutableListOf<Entry>()
        var failed: FsError? = null
        provider.list(source).collect { batch ->
            when (batch) {
                is FsResult.Ok -> found += batch.value.filter { it.kind == Entry.Kind.Folder }
                is FsResult.Err -> failed = batch.error
            }
        }
        failed?.let { error ->
            volumes.pauseIfGone(error)
            if (error != FsError.NotFound) save(listOf(kept(source, error)))
            return null
        }
        return found.sortedWith { a, b -> compareCodePoints(a.name, b.name) }
    }

    private fun kept(
        source: FsPath,
        error: FsError,
    ) = JobRecord(RecordType.SourceKept, source, "Folder kept: ${describe(error)}")

    private companion object {
        const val NOT_EMPTY = "Folder kept: it still holds files"
    }
}
