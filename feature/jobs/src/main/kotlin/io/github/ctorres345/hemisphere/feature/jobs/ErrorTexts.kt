package io.github.ctorres345.hemisphere.feature.jobs

import androidx.annotation.StringRes
import io.github.ctorres345.hemisphere.core.model.FsError

/** Why a job failed, in words; null is an error with no words of its own. */
@StringRes
internal fun FsError?.messageRes(): Int =
    when (this) {
        FsError.NotFound -> R.string.queue_error_not_found
        FsError.AccessDenied -> R.string.queue_error_access_denied
        FsError.NoSpace -> R.string.queue_error_no_space
        FsError.AlreadyExists -> R.string.queue_error_already_exists
        FsError.ReadOnly -> R.string.queue_error_read_only
        FsError.VolumeUnavailable -> R.string.queue_error_volume_unavailable
        FsError.FileTooLarge -> R.string.queue_error_file_too_large
        FsError.NotLent -> R.string.queue_error_not_lent
        else -> archiveMessageRes()
    }

@StringRes
private fun FsError?.archiveMessageRes(): Int =
    when (this) {
        FsError.Damaged -> R.string.queue_error_damaged
        FsError.PasswordNeeded -> R.string.queue_error_password_needed
        FsError.PasswordNotSupported -> R.string.queue_error_password_not_supported
        FsError.Unsafe -> R.string.queue_error_unsafe
        FsError.TooMuchMemory -> R.string.queue_error_too_much_memory
        FsError.InternalStorageFull -> R.string.queue_error_internal_storage_full
        FsError.Unsupported -> R.string.queue_error_unsupported
        else -> R.string.queue_error_generic
    }
