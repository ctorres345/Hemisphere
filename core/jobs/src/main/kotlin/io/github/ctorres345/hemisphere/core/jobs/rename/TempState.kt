package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult

/** What a saved rename temp path holds now. */
internal sealed interface TempState {
    /** The temp is there, at [path] (with the ref the provider gave it). */
    data class Present(
        val path: FsPath,
    ) : TempState

    /** No entry in the temp's folder has that temp name any more: the rename finished, was undone, or never started. */
    data object Gone : TempState

    /** The volume could not tell ([error]); nothing may be decided from it. */
    data class Unknown(
        val error: FsError,
    ) : TempState
}

/**
 * Looks at [temp], a rename temp path read from a cursor. It is [TempState.Present] only while the
 * entry still has that exact temp name: on an id-addressed volume the ref follows the file, so
 * after a later rename the same ref names another entry, which is not this job's temp. When the
 * temp's folder is gone too (moved or deleted), the temp may live on elsewhere, so the answer is
 * [TempState.Unknown] and the record is kept.
 */
internal suspend fun FileSystemProvider.tempState(temp: FsPath): TempState {
    val expected = temp.name?.takeIf { it.startsWith(InternalEntries.RENAME_TEMP_PREFIX) } ?: return TempState.Gone
    return when (val found = stat(temp)) {
        is FsResult.Ok -> {
            if (found.value.name == expected) {
                TempState.Present(temp.parent().child(found.value.name, found.value.ref))
            } else {
                TempState.Gone
            }
        }

        is FsResult.Err -> {
            when {
                found.error != FsError.NotFound -> TempState.Unknown(found.error)
                stat(temp.parent()) is FsResult.Err -> TempState.Unknown(FsError.NotFound)
                else -> TempState.Gone
            }
        }
    }
}

/**
 * Renames [temp] to `Recovered <job>`, or `Recovered <job> (n)` while that is taken, so a rename temp
 * that cannot finish is never left hidden; `true` when it did.
 */
internal suspend fun FileSystemProvider.renameToRecovered(
    temp: FsPath,
    job: Long,
): Boolean {
    var renamed: FsResult<*> = FsResult.Err(FsError.AlreadyExists)
    var n = 1
    while (n <= MAX_SUFFIX && (renamed as? FsResult.Err)?.error == FsError.AlreadyExists) {
        renamed = rename(temp, if (n == 1) "$RECOVERED $job" else "$RECOVERED $job ($n)")
        n++
    }
    return renamed is FsResult.Ok
}

private const val RECOVERED = "Recovered"
private const val MAX_SUFFIX = 100
