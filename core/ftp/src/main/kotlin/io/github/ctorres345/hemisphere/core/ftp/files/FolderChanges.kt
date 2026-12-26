package io.github.ctorres345.hemisphere.core.ftp.files

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.andThen
import java.time.Instant

/** Why a change was not made. */
internal sealed interface Refusal {
    /** "Allow changes" is off. */
    data object ReadOnly : Refusal

    /** A job, or another client, is using it. */
    data object InUse : Refusal

    /** The client went away or gave up before the end. */
    data object Cut : Refusal

    data class Failed(
        val error: FsError,
    ) : Refusal
}

/**
 * The changes a client makes to [folder]. Each one is refused while [allowsChanges] is false, and while a job or
 * another client uses the same files ([JobQueue.withClaim]). None goes through the queue: the client waits for the
 * answer. So there is no Undo, and what a client deletes does not go to Trash (ADR 0010).
 */
internal class FolderChanges(
    private val folder: SharedFolder,
    private val queue: JobQueue,
    private val allowsChanges: () -> Boolean,
) {
    val areAllowed: Boolean get() = allowsChanges()

    suspend fun createFolder(names: List<String>): Refusal? =
        create(names) { provider, path -> provider.createDirectory(path) }

    /** Has [block] make a new entry called [names], as [change] says. */
    suspend fun create(
        names: List<String>,
        block: suspend (FileSystemProvider, FsPath) -> FsResult<*>,
    ): Refusal? = change(folder.placeFor(names), block = block)

    /** Deletes a file, or a folder with nothing in it. */
    suspend fun delete(names: List<String>): Refusal? {
        if (names.isEmpty()) return Refusal.Failed(FsError.InvalidName)
        return change(pathOf(names)) { provider, path ->
            // Asked again now that nothing else changes it: a folder must never be deleted as if it were a file.
            when (val found = folder.find(names)) {
                is FsResult.Err -> found
                is FsResult.Ok -> if (found.value.isFolder) provider.deleteIfEmpty(path) else provider.delete(path)
            }
        }
    }

    /** Renames or moves inside the shared folder. A name that is taken is refused. */
    suspend fun move(
        from: List<String>,
        to: List<String>,
    ): Refusal? {
        if (from.isEmpty()) return Refusal.Failed(FsError.InvalidName)
        return when (val source = pathOf(from)) {
            is FsResult.Err -> {
                Refusal.Failed(source.error)
            }

            is FsResult.Ok -> {
                change(folder.placeFor(to), source.value) { provider, target ->
                    val staysInFolder = from.dropLast(1) == to.dropLast(1)
                    if (staysInFolder) provider.rename(source.value, to.last()) else provider.move(source.value, target)
                }
            }
        }
    }

    suspend fun setModified(
        names: List<String>,
        modified: Instant,
    ): Refusal? = change(pathOf(names)) { provider, path -> provider.setTimes(path, modified) }

    private suspend fun pathOf(names: List<String>): FsResult<FsPath> =
        folder.find(names).andThen { FsResult.Ok(it.path) }

    /**
     * Runs [block] with the folder's provider and [place], while they and [other] are this change's own. Returns why
     * nothing was done, or null once it is.
     */
    private suspend fun change(
        place: FsResult<FsPath>,
        other: FsPath? = null,
        block: suspend (FileSystemProvider, FsPath) -> FsResult<*>,
    ): Refusal? {
        if (!areAllowed) return Refusal.ReadOnly
        return when (place) {
            is FsResult.Err -> {
                Refusal.Failed(place.error)
            }

            is FsResult.Ok -> {
                val done: FsResult<*>? =
                    queue.withClaim(listOfNotNull(place.value, other)) {
                        folder.provider().andThen { block(it, place.value) }
                    }
                when (done) {
                    null -> Refusal.InUse
                    is FsResult.Err -> Refusal.Failed(done.error)
                    is FsResult.Ok -> null
                }
            }
        }
    }

    /**
     * A backend with no atomic call for it (SAF) keeps the folder: a list and then a delete would also delete what
     * another app puts there in between.
     */
    private suspend fun FileSystemProvider.deleteIfEmpty(path: FsPath): FsResult<*> =
        deleteEmptyFolder(path).andThen { if (it) FsResult.Ok(Unit) else NOT_EMPTY }

    private companion object {
        val NOT_EMPTY = FsResult.Err(FsError.AlreadyExists)
    }
}
