package io.github.ctorres345.hemisphere.feature.jobs

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.JobKind

/** The name of the folder that has the conflict; null at the top of a volume. */
internal val ConflictDetails.folder: String?
    get() = target.parent().name?.isolated()

@get:StringRes
internal val ConflictDetails.titleText: Int
    get() =
        when (existing?.kind) {
            Entry.Kind.File -> R.string.conflict_title_file
            Entry.Kind.Folder -> R.string.conflict_title_folder
            null -> R.string.conflict_title_unknown
        }

/** "Copying to ROMs". Only these seven kinds of job ask. */
@Composable
internal fun JobKind.action(folder: String?): String {
    val (plain, toFolder) =
        when (this) {
            JobKind.Move -> R.string.conflict_move to R.string.conflict_move_to
            JobKind.Restore -> R.string.conflict_restore to R.string.conflict_restore_to
            JobKind.Rename -> R.string.conflict_rename to R.string.conflict_rename_in
            JobKind.Extract -> R.string.conflict_extract to R.string.conflict_extract_to
            JobKind.Compress -> R.string.conflict_compress to R.string.conflict_compress_to
            JobKind.Receive -> R.string.conflict_receive to R.string.conflict_receive_to
            else -> R.string.conflict_copy to R.string.conflict_copy_to
        }
    return if (folder == null) stringResource(plain) else stringResource(toFolder, folder)
}

@get:StringRes
internal val JobKind.incomingText: Int
    get() =
        when (this) {
            JobKind.Move -> R.string.conflict_move_in
            JobKind.Restore -> R.string.conflict_restore
            JobKind.Rename -> R.string.conflict_rename
            JobKind.Extract -> R.string.conflict_extract
            JobKind.Compress -> R.string.conflict_compress
            JobKind.Receive -> R.string.conflict_receive
            else -> R.string.conflict_copy_in
        }

/** The size, or that it is a folder, then when it was changed. */
internal fun ConflictSide?.lines(context: Context): List<String> {
    if (this == null) return listOf(context.getString(R.string.conflict_no_details))
    val amount =
        when (kind) {
            Entry.Kind.Folder -> context.getString(R.string.conflict_folder)
            Entry.Kind.File -> size?.let { Formatter.formatShortFileSize(context, it) }
        }
    val date = modified?.let { DateUtils.formatDateTime(context, it.toEpochMilli(), DATE_AND_TIME) }
    return listOfNotNull(amount, date).ifEmpty { listOf(context.getString(R.string.conflict_no_details)) }
}

@get:StringRes
internal val Difference.text: Int
    get() =
        when (this) {
            Difference.Newer -> R.string.conflict_newer
            Difference.Older -> R.string.conflict_older
            Difference.Larger -> R.string.conflict_larger
        }

@get:StringRes
internal val ConflictChoice.buttonText: Int
    get() =
        when (this) {
            ConflictChoice.Skip -> R.string.conflict_skip
            ConflictChoice.Replace -> R.string.conflict_replace
            ConflictChoice.KeepBoth -> R.string.conflict_keep_both
        }

internal fun ConflictChoice.look(permanent: Boolean): ButtonLook =
    when (this) {
        ConflictChoice.Skip -> ButtonLook.Plain
        ConflictChoice.Replace -> if (permanent) ButtonLook.Danger else ButtonLook.Plain
        ConflictChoice.KeepBoth -> ButtonLook.Primary
    }

private const val DATE_AND_TIME =
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or
        DateUtils.FORMAT_SHOW_TIME
