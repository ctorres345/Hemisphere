package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus

/** Whether this job is paused until the card it uses is back. */
val JobState.needsCard: Boolean
    get() = status == JobStatus.Paused && (needsVolumeConfirmation || error == VOLUME_GONE)

/**
 * What made this job fail, or the first item it could not do; null when that is not one of the known errors. The
 * queue saves the error as text that ends with it ("Nothing could be copied: AccessDenied"). `Unsupported` is about
 * the kind of file only in an extraction; elsewhere it is something the storage cannot do, such as Trash.
 */
val JobState.failure: FsError?
    get() =
        if (hasFailures) {
            KNOWN_FAILURES
                .firstOrNull { error?.endsWith(describe(it)) == true }
                .takeUnless { it == FsError.Unsupported && kind != JobKind.Extract }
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
        FsError.Damaged,
        FsError.PasswordNeeded,
        FsError.PasswordNotSupported,
        FsError.Unsafe,
        FsError.TooMuchMemory,
        FsError.InternalStorageFull,
        FsError.NotLent,
        FsError.Unsupported,
    )

/** The error of a job paused until the user gives the password of its archive, which was never saved. */
internal val NEEDS_PASSWORD: String = describe(FsError.PasswordNeeded)

/** Whether this job is paused until the user gives the password of its archive. */
val JobState.needsPassword: Boolean
    get() = status == JobStatus.Paused && error == NEEDS_PASSWORD

/** Whether this job is paused because its destination is full. */
val JobState.needsSpace: Boolean
    get() = status == JobStatus.Paused && error == describe(FsError.NoSpace)
