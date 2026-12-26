package io.github.ctorres345.hemisphere.core.model

/** The result of a file-system call. Errors are values; no exception crosses `core:fs` (architecture §3). */
sealed interface FsResult<out T> {
    data class Ok<out T>(
        val value: T,
    ) : FsResult<T>

    data class Err(
        val error: FsError,
    ) : FsResult<Nothing>
}

/** Runs [next] on a success; an error passes through unchanged. */
inline fun <T, R> FsResult<T>.andThen(next: (T) -> FsResult<R>): FsResult<R> =
    when (this) {
        is FsResult.Err -> this
        is FsResult.Ok -> next(value)
    }

/** Why a file-system call failed. The UI turns each one into a message and, where it can, an action. */
sealed interface FsError {
    data object NotFound : FsError

    data object AccessDenied : FsError

    data object NoSpace : FsError

    data object AlreadyExists : FsError

    data object ReadOnly : FsError

    data object Unsupported : FsError

    data object VolumeUnavailable : FsError

    data object FileTooLarge : FsError

    data object InvalidName : FsError

    data object AuthRequired : FsError

    data object Offline : FsError

    data object Timeout : FsError

    /** What a file holds is not what it says: a cut or changed archive. */
    data object Damaged : FsError

    /** An archive's file is locked with a password, which was not given or is wrong. */
    data object PasswordNeeded : FsError

    /** An archive is locked with a password, and of a kind that is not opened with one. */
    data object PasswordNotSupported : FsError

    /** An archive, or an entry of it, that could do harm: a path that leads out of its folder, or a zip bomb. */
    data object Unsafe : FsError

    /** An archive that can only be unpacked with more memory than the app may use. */
    data object TooMuchMemory : FsError

    /** Internal storage has no room for the copy of an archive that unpacking it needs, wherever the files go. */
    data object InternalStorageFull : FsError

    /** The app that sent a file does not let this one read it, or not any more. */
    data object NotLent : FsError

    /** Any other I/O failure. [message] is for logs only, never shown to the user. */
    data class Io(
        val message: String?,
    ) : FsError
}
