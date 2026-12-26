package io.github.ctorres345.hemisphere.core.data.text

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.andThen

/**
 * Brings a [PendingSave] to an end, wherever it stopped, from what is on storage: the file is there under its name,
 * whole, and nothing of the app's own is left beside it. A save that ended well goes through it too, to clean up.
 */
internal class SaveSettler(
    private val volumes: VolumeRepository,
    private val journal: SaveJournal,
) {
    /**
     * False when something is left to do, as with a card that is out: then the save stays in the journal. A card pulled
     * during the clean-up makes every file look gone, so the storage has to answer before and after it.
     */
    suspend fun settle(save: PendingSave): Boolean {
        val provider = (volumes.providerFor(save.path.volume) as? FsResult.Ok)?.value ?: return false
        val isDone = provider.reaches(save.path) && provider.cleanUp(save) && provider.reaches(save.path)
        if (isDone) journal.remove(save)
        return isDone
    }

    /**
     * False when something could not be told or done. An original without its name gets it back, and only then does the
     * new text go: until then one of the two is always there.
     */
    private suspend fun FileSystemProvider.cleanUp(save: PendingSave): Boolean {
        val file = has(save.path)
        val temp = has(save.temp)
        val backup = has(save.backup)
        return when {
            file == null || temp == null || backup == null -> {
                false
            }

            !backup -> {
                !temp || remove(save.temp)
            }

            !file -> {
                rename(save.backup, save.path.name.orEmpty()) is FsResult.Ok && (!temp || remove(save.temp))
            }

            else -> {
                settleOriginal(save) && (!temp || remove(save.temp))
            }
        }
    }

    /** The original goes only when the new text has its name. Else, as when another app made that file, it stays. */
    private suspend fun FileSystemProvider.settleOriginal(save: PendingSave): Boolean =
        when (val now = versionOf(save.path)) {
            is FsResult.Ok -> if (now.value == save.wanted) remove(save.backup) else keepBeside(save)
            is FsResult.Err -> false
        }

    private suspend fun FileSystemProvider.keepBeside(save: PendingSave): Boolean =
        volumes.copyNameFor(save.path).andThen { rename(save.backup, it) } is FsResult.Ok

    /** Null when that cannot be told. */
    private suspend fun FileSystemProvider.has(path: FsPath): Boolean? =
        when (val found = stat(path)) {
            is FsResult.Ok -> true
            is FsResult.Err -> if (found.error == FsError.NotFound) false else null
        }

    private suspend fun FileSystemProvider.remove(path: FsPath): Boolean {
        val gone = delete(path)
        return gone is FsResult.Ok || gone == FsResult.Err(FsError.NotFound)
    }
}
