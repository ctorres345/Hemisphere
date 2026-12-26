package io.github.ctorres345.hemisphere.core.jobs.undo

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.asConflictSide

/** Why a change cannot be undone, as [text] for the user; never a path (ADR 0008). */
internal data class UndoProblem(
    val text: String,
    val error: FsError? = null,
) {
    constructor(error: FsError) : this(describe(error), error)

    companion object {
        const val CHANGED = "A file was changed or moved since, so it was left as it is"
        const val TAKEN = "Something else has the old name now, so nothing was replaced"
        const val NOT_IN_TRASH = "A deleted file is not in Trash any more"
        const val COPY_KEPT = "The original was never removed, and its copy could not be sent to Trash"
        const val NOT_EMPTY = "The new folder is not empty, so it was kept"
        const val FILE_NOT_EMPTY = "The new file is not empty, so it was kept"
        const val FOLDER_KEPT = "The new folder could not be removed here, so it was kept"
    }
}

/**
 * Why the entry at [path] is not the one a job [left] there, or `null` when it is. A folder is the same
 * whatever is in it now: it goes back with it. Without [left] only that something is there counts, and without
 * its time only kind and size.
 */
internal suspend fun FileSystemProvider.problemAt(
    path: FsPath,
    left: ConflictSide?,
): UndoProblem? =
    when (val found = stat(path)) {
        is FsResult.Ok -> {
            val now = found.value.asConflictSide()
            val expected = if (left?.modified == null) left?.copy(modified = now.modified) else left
            val isSame =
                expected == null || expected.matches(now) ||
                    (expected.kind == now.kind && now.kind == Entry.Kind.Folder)
            if (isSame) null else UndoProblem(UndoProblem.CHANGED)
        }

        is FsResult.Err -> {
            val isGone = found.error == FsError.NotFound
            UndoProblem(if (isGone) UndoProblem.CHANGED else describe(found.error), found.error)
        }
    }

/** Why nothing can go to [path], or `null` when that name is free. */
internal suspend fun FileSystemProvider.problemTaking(path: FsPath): UndoProblem? =
    when (val found = stat(path)) {
        is FsResult.Ok -> UndoProblem(UndoProblem.TAKEN)
        is FsResult.Err -> if (found.error == FsError.NotFound) null else UndoProblem(found.error)
    }

/** Why there can be no folder at [path], or `null` when it is there or its name is free. */
internal suspend fun FileSystemProvider.problemHoldingFolder(path: FsPath): UndoProblem? =
    when (val found = stat(path)) {
        is FsResult.Ok -> if (found.value.kind == Entry.Kind.Folder) null else UndoProblem(UndoProblem.TAKEN)
        is FsResult.Err -> if (found.error == FsError.NotFound) null else UndoProblem(found.error)
    }

/**
 * Makes the folder [path] with its missing parents; why it cannot, or `null` when the folder is there. A link in
 * its place is refused: it could lead anywhere.
 */
internal suspend fun FileSystemProvider.problemMaking(path: FsPath): UndoProblem? {
    val error = makeFolders(path)
    return if (error == null) null else UndoProblem(error)
}

private suspend fun FileSystemProvider.makeFolders(path: FsPath): FsError? =
    when (val found = stat(path)) {
        is FsResult.Ok -> {
            when {
                isLink(path) -> FsError.Unsupported
                found.value.kind != Entry.Kind.Folder -> FsError.AlreadyExists
                else -> null
            }
        }

        is FsResult.Err -> {
            if (found.error != FsError.NotFound || path.segments.isEmpty()) {
                found.error
            } else {
                makeFolders(path.parent()) ?: (createDirectory(path) as? FsResult.Err)?.error
            }
        }
    }
