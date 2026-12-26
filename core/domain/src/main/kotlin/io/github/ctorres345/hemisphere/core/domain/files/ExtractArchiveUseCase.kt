package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import javax.inject.Inject

/**
 * Queues the extraction of an archive into a folder of its name (architecture §4 "Extract"), so that its files
 * never mix with those beside it. Whether the archive can be read is for the job to find out.
 */
class ExtractArchiveUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
    ) {
        /** Extracts [archive] into a new folder of [destination]. A folder already there is merged into. */
        suspend operator fun invoke(
            archive: FsPath,
            destination: FsPath,
        ): ExtractArchiveResult {
            val name = archive.name.orEmpty()
            val folder =
                ArchiveType.of(name)?.let { ArchiveType.folderName(name) } ?: return ExtractArchiveResult.NotAnArchive
            val request = JobRequest(JobKind.Extract, listOf(archive), destination, newName = folder)
            return when (val result = jobs.enqueue(request)) {
                is EnqueueResult.Accepted -> ExtractArchiveResult.Queued(result.id)
                EnqueueResult.InUse -> ExtractArchiveResult.InUse
            }
        }
    }

/** What [ExtractArchiveUseCase] did. */
sealed interface ExtractArchiveResult {
    data class Queued(
        val id: JobId,
    ) : ExtractArchiveResult

    /** A job that is not finished uses the archive or writes to the same folder ("In use by a job"). */
    data object InUse : ExtractArchiveResult

    /** Its name is not one of an [ArchiveType]. */
    data object NotAnArchive : ExtractArchiveResult
}
