package io.github.ctorres345.hemisphere.feature.jobs

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.JobKind

/** The name of the folder that has the conflict; null at the top of a volume. */
internal val ConflictDetails.folder: String?
    get() = target.parent().name?.isolated()

/** "Backups already has this file". A file that meets a folder, or the other way round, is not "this" one. */
@Composable
internal fun ConflictDetails.title(): String {
    val there = existing?.kind ?: return stringResource(R.string.conflict_title_unknown)
    val isFolder = there == Entry.Kind.Folder
    val (plain, inFolder) =
        if (there == incoming.kind) {
            if (isFolder) {
                R.string.conflict_title_folder to R.string.conflict_title_folder_in
            } else {
                R.string.conflict_title_file to R.string.conflict_title_file_in
            }
        } else if (isFolder) {
            R.string.conflict_title_other_folder to R.string.conflict_title_other_folder_in
        } else {
            R.string.conflict_title_other_file to R.string.conflict_title_other_file_in
        }
    return withFolder(plain, inFolder)
}

/** [inFolder] with the folder's name, or [plain] at the top of a volume. */
@Composable
internal fun ConflictDetails.withFolder(
    @StringRes plain: Int,
    @StringRes inFolder: Int,
): String = folder?.let { stringResource(inFolder, it) } ?: stringResource(plain)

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

/** One line of the conflict sheet's table. */
internal data class ConflictFact(
    @param:StringRes val label: Int,
    val existing: String,
    val incoming: String,
)

/**
 * What can tell the two entries apart. The name and the kind are only there when they differ: the sheet's title and
 * the line under it say them otherwise.
 */
internal fun ConflictDetails.facts(context: Context): List<ConflictFact> {
    val existing = existing
    val unknown = context.getString(R.string.conflict_not_known)

    fun fact(
        @StringRes label: Int,
        old: String?,
        new: String?,
    ) = if (old == null && new == null) null else ConflictFact(label, old ?: unknown, new ?: unknown)

    val namesDiffer = source.name != target.name
    val kindsDiffer = existing != null && existing.kind != incoming.kind
    return listOfNotNull(
        if (namesDiffer) fact(R.string.conflict_name, target.name?.isolated(), source.name?.isolated()) else null,
        if (kindsDiffer) fact(R.string.conflict_type, existing.type(context), incoming.type(context)) else null,
        fact(R.string.conflict_size, existing?.sizeText(context), incoming.sizeText(context)),
        fact(R.string.conflict_changed, existing?.dateText(context), incoming.dateText(context)),
    )
}

private fun ConflictSide.type(context: Context): String =
    context.getString(if (kind == Entry.Kind.Folder) R.string.conflict_folder else R.string.conflict_file)

private fun ConflictSide.sizeText(context: Context): String? =
    size?.takeIf { kind == Entry.Kind.File }?.let { Formatter.formatShortFileSize(context, it) }

private fun ConflictSide.dateText(context: Context): String? =
    modified?.let { DateUtils.formatDateTime(context, it.toEpochMilli(), DATE_AND_TIME) }

private const val DATE_AND_TIME =
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or
        DateUtils.FORMAT_SHOW_TIME
