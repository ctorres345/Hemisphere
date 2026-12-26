package io.github.ctorres345.hemisphere.core.jobs.extract

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobProgress

/**
 * [job], keeping the path of the newest temp file: the one a copy goes on with, after a resume or after it asked about
 * a name that was taken while it wrote.
 */
internal class TempWatch(
    private val job: JobContext,
) : JobContext by job {
    var temp: FsPath? = job.cursor.tempPath
        private set

    /** What [target] has of that file. */
    suspend fun written(target: FileSystemProvider): FsResult<Source> =
        temp?.let { target.openRead(it) } ?: FsResult.Err(FsError.NotFound)

    override suspend fun checkpoint(
        cursor: JobCursor,
        progress: JobProgress,
        records: List<JobRecord>,
    ) {
        cursor.tempPath?.let { temp = it }
        job.checkpoint(cursor, progress, records)
    }
}
