package io.github.ctorres345.hemisphere.feature.jobs

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.JobKind

@get:StringRes
internal val ConflictChoice.buttonText: Int
    get() =
        when (this) {
            ConflictChoice.Skip -> R.string.conflict_skip
            ConflictChoice.Replace -> R.string.conflict_replace
            ConflictChoice.KeepBoth -> R.string.conflict_keep_both
        }

/** What the job does with this answer, under its name on the button. */
@Composable
internal fun ConflictQuestion.resultOf(choice: ConflictChoice): String {
    val details = conflict.details
    return when (choice) {
        ConflictChoice.KeepBoth -> details.keepBothText(job.kind)
        ConflictChoice.Replace -> details.replaceText()
        ConflictChoice.Skip -> stringResource(job.kind.skipText(details.incoming.kind))
    }
}

@Composable
private fun ConflictDetails.keepBothText(kind: JobKind): String {
    val added = keepBothName?.let { addedTo(target.name.orEmpty(), it) }
    return when {
        keepBothName == null -> stringResource(R.string.conflict_keep_both_no_name)
        added == null -> stringResource(R.string.conflict_keep_both_named, keepBothName.orEmpty().isolated())
        else -> stringResource(kind.keepBothText, added)
    }
}

@get:StringRes
private val JobKind.keepBothText: Int
    get() =
        when (this) {
            JobKind.Move -> R.string.conflict_keep_both_move
            JobKind.Restore -> R.string.conflict_keep_both_restore
            JobKind.Rename -> R.string.conflict_keep_both_rename
            JobKind.Extract -> R.string.conflict_keep_both_extract
            JobKind.Compress -> R.string.conflict_keep_both_compress
            JobKind.Receive -> R.string.conflict_keep_both_receive
            else -> R.string.conflict_keep_both_copy
        }

/** The "(2)" that makes [new] out of [name]; null when more than that changed, as in a name that was cut short. */
internal fun addedTo(
    name: String,
    new: String,
): String? {
    val start = name.commonPrefixWith(new)
    val end = name.removePrefix(start)
    if (!new.endsWith(end) || start.length + end.length > new.length) return null
    return new
        .substring(start.length, new.length - end.length)
        .trim()
        .takeIf(NUMBER_ADDED::matches)
}

private val NUMBER_ADDED = Regex("""\(\d+\)""")

@Composable
private fun ConflictDetails.replaceText(): String =
    if (permanent) {
        withFolder(R.string.conflict_replace_permanent, R.string.conflict_replace_permanent_in)
    } else {
        withFolder(R.string.conflict_replace_trash, R.string.conflict_replace_trash_in)
    }

@StringRes
private fun JobKind.skipText(incoming: Entry.Kind): Int {
    val isFolder = incoming == Entry.Kind.Folder
    return when (this) {
        JobKind.Move -> if (isFolder) R.string.conflict_skip_move_folder else R.string.conflict_skip_move_file
        JobKind.Restore -> if (isFolder) R.string.conflict_skip_restore_folder else R.string.conflict_skip_restore_file
        JobKind.Extract -> if (isFolder) R.string.conflict_skip_extract_folder else R.string.conflict_skip_extract_file
        JobKind.Rename -> R.string.conflict_skip_rename
        JobKind.Compress -> R.string.conflict_skip_compress
        JobKind.Receive -> R.string.conflict_skip_receive
        else -> if (isFolder) R.string.conflict_skip_copy_folder else R.string.conflict_skip_copy_file
    }
}
