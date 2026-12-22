package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobProgress

/** How one Trash item of a job ended. */
internal sealed interface ItemEnd {
    data object Done : ItemEnd

    /** The user left [source] in Trash. */
    data class Skipped(
        val source: FsPath,
    ) : ItemEnd

    /** [path] is what failed and [error] why; [reason] is for the user. */
    data class Failed(
        val path: FsPath,
        val error: FsError,
        val reason: String = describe(error),
    ) : ItemEnd
}

/** One item of a run: its folder in Trash, its position in the job, and the progress before it. */
internal class TrashStep(
    val job: JobContext,
    index: Int,
    val place: FsPath,
    val progress: JobProgress,
) {
    /** The item's saved place with nothing started. */
    val start = JobCursor(lastItem = index.toString())
}

/**
 * Runs [one] for each of [places] from where the job stopped, and saves the place and the records after
 * each. An item that failed because its card is out pauses the job. The job fails with [nothingDone] when
 * its first run got nothing done.
 */
internal suspend fun JobContext.eachTrashItem(
    places: List<FsPath>,
    volumes: JobVolumes,
    nothingDone: String,
    one: suspend (TrashStep) -> ItemEnd,
) {
    val start = cursor.lastItem?.toIntOrNull() ?: 0
    var progress = savedProgress.copy(itemsTotal = places.size.toLong())
    val failures = mutableListOf<ItemEnd.Failed>()
    for (index in start until places.size) {
        progress(progress, places[index])
        val end = one(TrashStep(this, index, places[index], progress))
        if (end is ItemEnd.Failed) {
            volumes.pauseIfGone(end.error)
            failures += end
        }
        progress = progress.copy(itemsDone = progress.itemsDone + 1)
        val record =
            when (end) {
                ItemEnd.Done -> null
                is ItemEnd.Skipped -> JobRecord(RecordType.Skip, end.source)
                is ItemEnd.Failed -> JobRecord(RecordType.Failure, end.path, end.reason)
            }
        itemFinished(JobCursor(lastItem = (index + 1).toString()), progress, listOfNotNull(record))
    }
    if (start == 0 && failures.isNotEmpty() && failures.size == places.size) {
        throw JobFailedException("$nothingDone: ${failures.first().reason}")
    }
}
