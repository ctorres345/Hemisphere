package io.github.ctorres345.hemisphere.feature.jobs

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus

/** "Copying 3 items to ROMs"; once all of it is done, "Copied 3 items to ROMs". */
internal fun JobState.title(context: Context): String {
    if (roots.isEmpty()) return context.getString(R.string.queue_unknown)
    return when (val words = if (status == JobStatus.Done && !hasFailures) kind.doneWords() else kind.liveWords()) {
        is TitleWords.Plain -> {
            context.getString(words.text)
        }

        is TitleWords.Named -> {
            context.getString(
                words.text,
                roots
                    .first()
                    .name
                    .orEmpty()
                    .isolated(),
            )
        }

        is TitleWords.Counted -> {
            words.text(context, roots.size, destination?.name)
        }
    }
}

private fun TitleWords.Counted.text(
    context: Context,
    count: Int,
    folder: String?,
): String =
    if (toFolder != null && folder != null) {
        context.resources.getQuantityString(toFolder, count, count, folder.isolated())
    } else {
        context.resources.getQuantityString(plain, count, count)
    }

private sealed interface TitleWords {
    /** How many items, and with [toFolder] where they go. */
    data class Counted(
        @param:PluralsRes val plain: Int,
        @param:PluralsRes val toFolder: Int? = null,
    ) : TitleWords

    /** The name of the one entry. */
    data class Named(
        @param:StringRes val text: Int,
    ) : TitleWords

    /** Neither: the job's roots do not say what it works on. */
    data class Plain(
        @param:StringRes val text: Int,
    ) : TitleWords
}

private fun JobKind.liveWords(): TitleWords =
    when (this) {
        JobKind.Copy -> TitleWords.Counted(R.plurals.queue_copy, R.plurals.queue_copy_to)
        JobKind.Move -> TitleWords.Counted(R.plurals.queue_move, R.plurals.queue_move_to)
        JobKind.Trash -> TitleWords.Counted(R.plurals.queue_trash)
        JobKind.Delete -> TitleWords.Counted(R.plurals.queue_delete)
        JobKind.Restore -> TitleWords.Counted(R.plurals.queue_restore)
        JobKind.DeleteFromTrash -> TitleWords.Plain(R.string.queue_delete_trash)
        JobKind.Extract -> TitleWords.Named(R.string.queue_extract)
        JobKind.Compress -> TitleWords.Counted(R.plurals.queue_compress)
        JobKind.Receive -> TitleWords.Counted(R.plurals.queue_receive, R.plurals.queue_receive_to)
        JobKind.Rename -> TitleWords.Named(R.string.queue_rename)
        JobKind.CreateFolder -> TitleWords.Named(R.string.queue_create)
        JobKind.CreateFile -> TitleWords.Named(R.string.queue_create_file)
        JobKind.Undo, JobKind.UndoNewFolder, JobKind.UndoNewFile -> TitleWords.Plain(R.string.queue_undo)
    }

private fun JobKind.doneWords(): TitleWords =
    when (this) {
        JobKind.Copy -> TitleWords.Counted(R.plurals.queue_copy_done, R.plurals.queue_copy_done_to)
        JobKind.Move -> TitleWords.Counted(R.plurals.queue_move_done, R.plurals.queue_move_done_to)
        JobKind.Trash -> TitleWords.Counted(R.plurals.queue_trash_done)
        JobKind.Delete -> TitleWords.Counted(R.plurals.queue_delete_done)
        JobKind.Restore -> TitleWords.Counted(R.plurals.queue_restore_done)
        JobKind.DeleteFromTrash -> TitleWords.Plain(R.string.queue_delete_trash_done)
        JobKind.Extract -> TitleWords.Named(R.string.queue_extract_done)
        JobKind.Compress -> TitleWords.Counted(R.plurals.queue_compress_done)
        JobKind.Receive -> TitleWords.Counted(R.plurals.queue_receive_done, R.plurals.queue_receive_done_to)
        JobKind.Rename -> TitleWords.Named(R.string.queue_rename_done)
        JobKind.CreateFolder -> TitleWords.Named(R.string.queue_create_done)
        JobKind.CreateFile -> TitleWords.Named(R.string.queue_create_file_done)
        JobKind.Undo, JobKind.UndoNewFolder, JobKind.UndoNewFile -> TitleWords.Plain(R.string.queue_undo_done)
    }
