package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.conflict.Placement
import io.github.ctorres345.hemisphere.core.jobs.pauseForVolume
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.asConflictSide
import java.io.IOException

/** The file [FileCopy] is copying; [earlier] is the unfinished run it continues. */
internal class CopyItem(
    walked: WalkItem,
    val place: Placement.Write,
    val earlier: JobCursor?,
    val progress: CopyProgress,
) {
    val provider = walked.provider
    val source = walked.source
    val parent = walked.parent
    val position = walked.position

    val final = parent.child(place.name)

    /**
     * Whether the item's place is saved right before its rename into place: for a move, and for a name
     * Keep both gave, which a resume would otherwise take for another entry's and copy again.
     */
    val savesBeforeRename = progress.savesBeforeRename || place.name != walked.name

    suspend fun takeBack(bytes: Long) = progress.bytes(-bytes, source)
}

/**
 * A source throws it when only a new start can make the file right, for [reason]: the temp file does not hold what
 * comes before the offset it is read from, or what it is made of changed.
 */
internal class StartOverException(
    reason: String,
) : IOException(reason)

/** How one try at a file ended. */
internal sealed interface CopyAttempt {
    data object Restart : CopyAttempt
}

/** How the copy of one file ended. */
internal sealed interface CopyOutcome : CopyAttempt {
    data object Landed : CopyOutcome

    data class Failed(
        val error: FsError,
    ) : CopyOutcome

    /**
     * Another entry has the name. [written] is the saved place of the finished temp file, to go on from
     * once there is another name; `null` when no temp file is left.
     */
    data class NameTaken(
        val written: JobCursor?,
    ) : CopyOutcome
}

/** The temp file of a try. [bytesInSavedProgress] of its bytes are in the progress an earlier run saved. */
internal class TempFile(
    val path: FsPath,
    val length: Long,
    val counter: Long,
    val bytesInSavedProgress: Long = 0,
)

/**
 * The last steps of a file's copy (architecture §4 "Verify", "Replace"): checks the closed temp file,
 * removes the file a Replace answer gives up ([oldFiles]), and renames the temp file into its place. Also
 * tells whether what has the final name is this job's own copy.
 */
internal class FilePlacing(
    val target: FileSystemProvider,
    private val oldFiles: OldFiles,
    val volumes: JobVolumes,
) {
    /**
     * Whether [there] has [source]'s size and the time this job sets, so it is a copy this job made
     * (never true on a destination that cannot set times).
     */
    fun isCopyOf(
        there: Entry,
        source: Entry,
    ): Boolean =
        there.kind == Entry.Kind.File && there.size == source.size && target.capabilities.setTimes &&
            there.modified == source.modified

    /** The final file is there with [source]'s size. */
    suspend fun landed(
        item: CopyItem,
        source: Entry,
    ): Boolean = finalEntry(item)?.let { it.kind == Entry.Kind.File && it.size == source.size } == true

    /** Whether a run that died before saving so may have put the item in its place ([isCopyOf]). */
    suspend fun landedUnsaved(
        item: CopyItem,
        source: Entry,
    ): Boolean = item.progress.mayHaveLanded && finalEntry(item)?.let { isCopyOf(it, source) } == true

    /** What has the item's name now, unless it is known to have been there before this job. */
    suspend fun finalEntry(item: CopyItem): Entry? =
        (target.stat(item.final) as? FsResult.Ok)
            ?.value
            ?.takeUnless { item.place.notOurs?.matches(it.asConflictSide()) == true }

    /** Whether an entry this item does not replace has its name. */
    suspend fun nameIsTaken(item: CopyItem): Boolean =
        item.place.replacing == null && target.stat(item.final) is FsResult.Ok

    /**
     * Checks the closed temp file and the source, then renames into place and sets the time. The
     * caller runs it to the end even when the job is stopped, so a stop never strands the temp file
     * or records a file that already landed as failed. [saved] is the file's place with its temp file;
     * [CopyItem.savesBeforeRename] saves it right before the rename and drops it again when the rename
     * fails (a taken name keeps it, for the answer to go on from), so a resume never takes a file of
     * another job's making under the final name for its own.
     */
    suspend fun finish(
        item: CopyItem,
        source: Entry,
        saved: JobCursor,
        written: Long,
        temp: TempFile,
    ): CopyAttempt {
        val bytesInProgress = temp.bytesInSavedProgress + written - temp.length
        val checked = saved.copy(bytesDone = bytesInProgress)
        if (!isWhole(item, source, temp, written)) {
            if (volumes.areGone()) saveTempAndPauseForVolume(item, checked)
            item.takeBack(bytesInProgress)
            return restart(temp.path)
        }
        val (removal, cleared) =
            item.place.replacing?.let { oldFiles.replace(target, it, checked, item.progress::checkpoint) }
                ?: (OldFiles.Removal.NothingThere to checked)
        return when (removal) {
            OldFiles.Removal.Changed -> {
                nameTaken(item, checked)
            }

            is OldFiles.Removal.Failed -> {
                if (volumes.areGone(removal.error)) saveTempAndPauseForVolume(item, cleared)
                item.takeBack(bytesInProgress)
                discard(temp.path, removal.error)
            }

            else -> {
                if (item.savesBeforeRename) item.progress.checkpoint(cleared.copy(renameDue = true))
                renameIntoPlace(item, source, cleared)
            }
        }
    }

    private suspend fun isWhole(
        item: CopyItem,
        source: Entry,
        temp: TempFile,
        written: Long,
    ): Boolean {
        val tempSize = (target.stat(temp.path) as? FsResult.Ok)?.value?.size
        val now = (item.provider.stat(item.source) as? FsResult.Ok)?.value
        val sourceSame = now != null && now.size == source.size && now.millis() == source.millis()
        return sourceSame && tempSize == written && (source.size == null || written == source.size)
    }

    suspend fun saveTempAndPauseForVolume(
        item: CopyItem,
        place: JobCursor,
    ): Nothing {
        item.progress.checkpoint(place)
        pauseForVolume()
    }

    private suspend fun nameTaken(
        item: CopyItem,
        checked: JobCursor,
    ): CopyAttempt {
        val written = checked.copy(replacing = null, replaced = false)
        item.progress.checkpoint(written)
        return CopyOutcome.NameTaken(written)
    }

    private suspend fun renameIntoPlace(
        item: CopyItem,
        source: Entry,
        checked: JobCursor,
    ): CopyAttempt {
        val temp = checkNotNull(checked.tempPath)
        return when (val renamed = target.rename(temp, item.place.name)) {
            is FsResult.Err -> {
                if (volumes.areGone(renamed.error)) {
                    saveTempAndPauseForVolume(item, checked.copy(renameDue = item.savesBeforeRename))
                }
                val taken = renamed.error == FsError.AlreadyExists
                when {
                    taken && landedUnsaved(item, source) -> {
                        target.delete(temp)
                        CopyOutcome.Landed
                    }

                    taken -> {
                        nameTaken(item, checked)
                    }

                    else -> {
                        if (item.savesBeforeRename) item.progress.checkpoint(item.progress.cursor)
                        item.takeBack(checked.bytesDone)
                        discard(temp, renamed.error)
                    }
                }
            }

            is FsResult.Ok -> {
                val modified = source.modified
                if (modified != null && target.capabilities.setTimes) {
                    target.setTimes(item.parent.child(renamed.value.name, renamed.value.ref), modified)
                }
                CopyOutcome.Landed
            }
        }
    }

    suspend fun restart(temp: FsPath): CopyAttempt {
        target.delete(temp)
        return CopyAttempt.Restart
    }

    /** After [cause], which is [error], ended a try: the file starts over when its source asks for that. */
    suspend fun giveUp(
        temp: FsPath,
        cause: IOException,
        error: FsError,
    ): CopyAttempt = if (cause is StartOverException) restart(temp) else discard(temp, error)

    suspend fun discard(
        temp: FsPath,
        error: FsError,
    ): CopyAttempt {
        target.delete(temp)
        return CopyOutcome.Failed(error)
    }
}

internal fun Entry.millis(): Long? = modified?.toEpochMilli()
