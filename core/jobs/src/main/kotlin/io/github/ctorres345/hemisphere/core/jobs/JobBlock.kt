package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus

/** Whether this job is paused until the card it uses is back. */
val JobState.needsCard: Boolean
    get() = status == JobStatus.Paused && (needsVolumeConfirmation || error == VOLUME_GONE)

/**
 * What made this job fail, or null when that is not one of the known errors. The queue saves the error as text
 * that ends with it ("Nothing could be copied: AccessDenied").
 */
val JobState.failure: FsError?
    get() =
        if (status ==
            JobStatus.Failed
        ) {
            KNOWN_FAILURES.firstOrNull { error?.endsWith(describe(it)) == true }
        } else {
            null
        }

private val KNOWN_FAILURES =
    listOf(
        FsError.NotFound,
        FsError.AccessDenied,
        FsError.NoSpace,
        FsError.AlreadyExists,
        FsError.ReadOnly,
        FsError.VolumeUnavailable,
        FsError.FileTooLarge,
    )

/** Whether this job is paused because its destination is full. */
val JobState.needsSpace: Boolean
    get() = status == JobStatus.Paused && error == describe(FsError.NoSpace)
