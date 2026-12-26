package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.receive.ReceivedSources
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import javax.inject.Inject

/** Keeps the right to read received files after the screen that received them is gone. */
fun interface ReceivedAccess {
    /** Call it once the job that reads [files] is queued, while the screen is still there. */
    fun keepFor(files: List<ReceivedFile>)
}

/**
 * Queues the job that saves files from another app in a folder (architecture §4 "Receive"), under names that are
 * safe there ([namedFor]). A name that is taken in the folder is for the job to ask about.
 */
class SaveReceivedFilesUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
        private val volumes: VolumeRepository,
        private val access: ReceivedAccess,
    ) {
        suspend operator fun invoke(
            files: List<ReceivedFile>,
            destination: FsPath,
        ): SaveReceivedFilesResult =
            when (val limits = volumes.limitsFor(destination.volume)) {
                is FsResult.Err -> {
                    SaveReceivedFilesResult.Failed(limits.error)
                }

                is FsResult.Ok -> {
                    val request = ReceivedSources.request(files.namedFor(destination, limits.value), destination)
                    when (request?.let { jobs.enqueue(it) }) {
                        null -> SaveReceivedFilesResult.TooMany
                        is EnqueueResult.Accepted -> SaveReceivedFilesResult.Queued.also { access.keepFor(files) }
                        EnqueueResult.InUse -> SaveReceivedFilesResult.InUse
                    }
                }
            }
    }

sealed interface SaveReceivedFilesResult {
    data object Queued : SaveReceivedFilesResult

    /** A job that is not finished changes the folder ("In use by a job"). */
    data object InUse : SaveReceivedFilesResult

    /** More files than one job can hold. */
    data object TooMany : SaveReceivedFilesResult

    /** Nothing was queued: the volume could not be read. */
    data class Failed(
        val error: FsError,
    ) : SaveReceivedFilesResult
}
