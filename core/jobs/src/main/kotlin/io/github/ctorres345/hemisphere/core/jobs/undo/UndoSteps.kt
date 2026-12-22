package io.github.ctorres345.hemisphere.core.jobs.undo

import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.db.UndoDao
import io.github.ctorres345.hemisphere.core.jobs.db.UndoStepEntity
import io.github.ctorres345.hemisphere.core.jobs.db.pathOrNull
import io.github.ctorres345.hemisphere.core.jobs.db.side
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.model.FsPath

/** What undoes one record of a finished job. Paths are by name ([byName]). */
internal sealed interface UndoStep {
    /** The entry the step changes; `null` when it changes none. */
    val place: FsPath?

    /**
     * Moves the entry at [from], [left] so by the job, back [to] its old place. With [isMaybeCopy] the job
     * could not delete its source: when that is still there, the copy at [from] goes to Trash instead.
     */
    data class PutBack(
        val from: FsPath,
        val to: FsPath,
        val left: ConflictSide?,
        val isMaybeCopy: Boolean,
    ) : UndoStep {
        override val place: FsPath get() = from
    }

    /** Sends the copy at [path] that took a replaced file's name to Trash, so that file can come back. */
    data class SetAside(
        val path: FsPath,
        val left: ConflictSide?,
    ) : UndoStep {
        override val place: FsPath get() = path
    }

    /** Brings Trash entry [trashId] back to [path]. [isNameFreed]: the step before this one empties that name. */
    data class Restore(
        val path: FsPath,
        val trashId: String,
        val isNameFreed: Boolean,
    ) : UndoStep {
        override val place: FsPath get() = path
    }

    /** Removes a folder the job made, if it is empty now. */
    data class RemoveFolder(
        val path: FsPath,
    ) : UndoStep {
        override val place: FsPath get() = path
    }

    /** Makes a source folder again that the job removed. */
    data class RemakeFolder(
        val path: FsPath,
    ) : UndoStep {
        override val place: FsPath get() = path
    }

    /** The record only says something about its neighbour, or cannot be undone (a file deleted for good). */
    data object None : UndoStep {
        override val place: FsPath? get() = null
    }
}

/** The steps of undo [undoId], the job's last change first, read in pages: a big move has one per file. */
internal class UndoSteps(
    private val dao: UndoDao,
    private val undoId: Long,
) {
    private var page: List<UndoStepEntity> = emptyList()
    private var pageStart = 0

    suspend fun count(): Int = dao.stepCount(undoId)

    suspend fun at(index: Int): UndoStep {
        val row = row(index) ?: return UndoStep.None
        return undoing(row, before = row(index - 1), after = row(index + 1))
    }

    private suspend fun row(index: Int): UndoStepEntity? {
        if (index < 0) return null
        if (index !in pageStart until pageStart + page.size) {
            pageStart = (index - 1).coerceAtLeast(0)
            page = dao.steps(undoId, PAGE, pageStart)
        }
        return page.getOrNull(index - pageStart)
    }

    private companion object {
        const val PAGE = 500
    }
}

/** What undoes [row], given its neighbours in undo order: [before] was recorded right after it. */
private fun undoing(
    row: UndoStepEntity,
    before: UndoStepEntity?,
    after: UndoStepEntity?,
): UndoStep {
    val path = pathOrNull(row.path)?.byName() ?: return UndoStep.None
    return when (row.type) {
        RecordType.UndoStep.name -> {
            undoingChange(row, path, before, after)
        }

        RecordType.Replace.name -> {
            val isNameFreed = before?.type == RecordType.UndoStep.name && before.isAt(path)
            row.detail?.let { UndoStep.Restore(path, it, isNameFreed) } ?: UndoStep.None
        }

        RecordType.FolderMade.name -> {
            UndoStep.RemoveFolder(path)
        }

        RecordType.SourceFolderRemoved.name -> {
            UndoStep.RemakeFolder(path)
        }

        else -> {
            UndoStep.None
        }
    }
}

private fun undoingChange(
    row: UndoStepEntity,
    path: FsPath,
    before: UndoStepEntity?,
    after: UndoStepEntity?,
): UndoStep {
    val detail = row.detail
    val source = detail?.let(::pathOrNull)?.byName()
    return when {
        source != null -> {
            val isKept = before?.type == RecordType.SourceKept.name && before.isAt(source)
            UndoStep.PutBack(path, source, row.left(), isMaybeCopy = isKept)
        }

        detail != null -> {
            UndoStep.Restore(path, detail, isNameFreed = false)
        }

        // Only a file in Trash can come back, so only then the copy has to go.
        after?.type == RecordType.Replace.name && after.detail != null && after.isAt(path) -> {
            UndoStep.SetAside(path, row.left())
        }

        else -> {
            UndoStep.None
        }
    }
}

private fun UndoStepEntity.isAt(place: FsPath): Boolean = pathOrNull(path)?.byName() == place

/** The entry as the job left it, if it could look. */
internal fun UndoStepEntity.left(): ConflictSide? = side(entryKind, entrySize, entryModified)
