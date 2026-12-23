package io.github.ctorres345.hemisphere.feature.browser.delete

import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.SnackbarAction
import io.github.ctorres345.hemisphere.core.domain.files.NoTrashReason
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.rename.writeMessageRes

/** The snackbar's text for this notice. */
@Composable
internal fun DeleteNotice.text(): String =
    when (this) {
        is DeleteNotice.Trashed -> pluralStringResource(R.plurals.delete_trashed, count, count)
        is DeleteNotice.DeletedForever -> pluralStringResource(R.plurals.delete_deleting, count, count)
        is DeleteNotice.Refused -> stringResource(reason.messageRes())
        DeleteNotice.UndoQueued -> stringResource(R.string.delete_undoing)
    }

/** Undo, on the message after a delete to Trash, and on one about an Undo that can be tried again. */
@Composable
internal fun DeleteNotice.action(onIntent: (BrowserIntent) -> Unit): SnackbarAction? {
    val job =
        when (this) {
            is DeleteNotice.Trashed -> job
            is DeleteNotice.Refused -> undo
            is DeleteNotice.DeletedForever, DeleteNotice.UndoQueued -> null
        } ?: return null
    return SnackbarAction(
        stringResource(R.string.delete_undo),
    ) { onIntent(BrowserIntent.Delete(DeleteIntent.Undo(job))) }
}

@StringRes
private fun DeleteRefusal.messageRes(): Int =
    when (this) {
        DeleteRefusal.Private -> R.string.browser_locked_message
        DeleteRefusal.InUse -> R.string.name_error_in_use
        DeleteRefusal.NotSaved -> R.string.name_error_generic
        DeleteRefusal.TooLate -> R.string.delete_undo_too_late
        is DeleteRefusal.Unwritable -> error.writeMessageRes()
    }

/** What the danger dialog says: why there is no Trash, how many items go, their known size, and that it is for good. */
@Composable
internal fun DeleteDialog.text(): String {
    val delete = deleteText(what.entries)
    val reason =
        when (noTrash) {
            null -> return delete
            NoTrashReason.GrantedFolder -> R.string.delete_no_trash_folder
            NoTrashReason.Storage -> R.string.delete_no_trash
        }
    return stringResource(R.string.delete_text_no_trash, stringResource(reason), delete)
}

@Composable
private fun deleteText(entries: List<Entry>): String {
    val files = entries.filter { it.kind == Entry.Kind.File }
    val sizes = files.mapNotNull { it.size }
    val text =
        when {
            files.isEmpty() || sizes.size < files.size -> R.plurals.delete_text
            files.size == entries.size -> R.plurals.delete_text_size
            else -> R.plurals.delete_text_part
        }
    val size = Formatter.formatShortFileSize(LocalContext.current, sizes.sum())
    return pluralStringResource(text, entries.size, entries.size, size)
}
