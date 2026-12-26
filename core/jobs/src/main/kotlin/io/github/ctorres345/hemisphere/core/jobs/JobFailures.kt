package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult

/** A short text for a record's detail or a failed job's message; never a path (ADR 0008). */
internal fun describe(error: FsError): String =
    when (error) {
        is FsError.Io -> "I/O error"
        else -> error.toString()
    }

/** Fails the running job with [this] error, described for the user. */
internal fun FsError.fail(): Nothing = throw JobFailedException(describe(this))

/** The value, or the job fails with the error. */
internal fun <T> FsResult<T>.orFail(): T =
    when (this) {
        is FsResult.Ok -> value
        is FsResult.Err -> error.fail()
    }

/** The value, or an `IOException` with the error, for code that a stream is read by. */
internal fun <T> FsResult<T>.orThrow(): T =
    when (this) {
        is FsResult.Ok -> value
        is FsResult.Err -> throw FsErrorException(error)
    }

/** A failed item's record: [source] and [error], described. */
internal fun failure(
    source: FsPath,
    error: FsError,
) = JobRecord(RecordType.Failure, source, describe(error))
