package io.github.ctorres345.hemisphere.core.jobs.extract

import io.github.ctorres345.hemisphere.core.archive.Archive
import io.github.ctorres345.hemisphere.core.archive.ArchiveOpener
import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobPausedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.NEEDS_PASSWORD
import io.github.ctorres345.hemisphere.core.jobs.copy.WalkPosition
import io.github.ctorres345.hemisphere.core.jobs.copy.awaitProvider
import io.github.ctorres345.hemisphere.core.jobs.failure
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.andThen
import io.github.ctorres345.hemisphere.core.model.archive
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * What serves the [roots] of a copy: their volume, or for those inside an archive that archive, which is opened once
 * for the whole job and not for each file. [written] is as for [ArchiveProvider]. [job] is the whole job: an
 * archive can be read for as long as what opened it runs, and the count, which may ask first, ends before the walk.
 * [close] closes the opened ones.
 */
internal class SourceArchives(
    private val volumes: VolumeRepository,
    private val opener: ArchiveOpener,
    private val roots: List<FsPath>,
    private val job: Job,
    private val written: suspend () -> FsResult<Source>,
) : AutoCloseable {
    private val rootAt = roots.withIndex().associate { (index, root) -> root.segments to index }
    private val lock = Mutex()
    private val opened = mutableMapOf<VolumeId, FsResult<Archive>>()

    /** Asked for by the walk and the count at once. */
    suspend fun providerFor(root: FsPath): FsResult<FileSystemProvider> {
        val file = root.archive ?: return volumes.awaitProvider(root.volume)
        val archive =
            lock.withLock {
                opened.getOrPut(root.volume) {
                    volumes
                        .awaitProvider(file.volume)
                        .andThen { opener.open(it, file, InternalEntries::isReserved, reader = job) }
                }
            }
        archive.pauseForPassword()
        return archive.andThen {
            FsResult.Ok(
                ArchiveProvider(it, FsPath.root(root.volume), name = "", ::positionOf, written),
            )
        }
    }

    private fun positionOf(path: List<String>): WalkPosition? {
        // Asked for each file the archive holds, while the user can have chosen thousands of them.
        val depth = (1..path.size).firstOrNull { path.subList(0, it) in rootAt } ?: return null
        return WalkPosition(rootAt.getValue(path.subList(0, depth)), path.drop(depth - 1))
    }

    /** What was left out of the archives in the folders that were copied, as records of the job. */
    fun leftOut(): List<JobRecord> =
        opened.flatMap { (volume, archive) ->
            if (archive is FsResult.Ok) archive.value.leftOutIn(volume) else emptyList()
        }

    private fun Archive.leftOutIn(volume: VolumeId): List<JobRecord> {
        val chosen = roots.filter { it.volume == volume }.mapTo(HashSet()) { it.segments }
        return leftOutRecords(checkNotNull(volume.archive)) { text ->
            val names = text.split('/').filterNot { it.isEmpty() || it == "." }
            (0..names.size).any { names.subList(0, it) in chosen }
        }
    }

    override fun close() =
        opened.values.forEach { archive -> if (archive is FsResult.Ok) runCatching { archive.value.close() } }
}

/**
 * A failure for each entry that was left out of this archive, the file [archive], and that [isWanted]. The whole text
 * is one name: it is only told, and must never be a path that something could follow.
 */
internal fun Archive.leftOutRecords(
    archive: FsPath,
    isWanted: (String) -> Boolean = { true },
): List<JobRecord> =
    leftOut
        .asSequence()
        .filter(isWanted)
        .take(MAX_LEFT_OUT_RECORDS)
        .map { failure(archive.child(it), FsError.Unsafe) }
        .toList()

/** Pauses the job when this archive is locked, until the user gives the password. */
internal fun FsResult<Archive>.pauseForPassword() {
    if (this is FsResult.Err && error == FsError.PasswordNeeded) throw JobPausedException(NEEDS_PASSWORD)
}

/** One record each, but an archive made of nothing else must not fill the database. */
private const val MAX_LEFT_OUT_RECORDS = 1000
