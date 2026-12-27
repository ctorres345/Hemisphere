package io.github.ctorres345.hemisphere.feature.browser.details

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.domain.details.ChecksumKind
import io.github.ctorres345.hemisphere.core.domain.details.ChecksumProgress
import io.github.ctorres345.hemisphere.core.domain.details.ItemsTotal
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FileType
import io.github.ctorres345.hemisphere.core.model.fileType
import io.github.ctorres345.hemisphere.core.model.stemLength
import io.github.ctorres345.hemisphere.feature.browser.R
import java.time.Duration
import java.time.Instant

private const val DATE_AND_TIME =
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or
        DateUtils.FORMAT_SHOW_TIME

/** "1,234,567,890 bytes"; null for a size that [sizeText] already gives in bytes. */
@Composable
internal fun exactSizeText(bytes: Long): String? {
    if (bytes <= SHOWN_IN_BYTES) return null
    // Only the choice of plural is made from an Int.
    val quantity = bytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    return pluralStringResource(R.plurals.details_size_value, quantity, bytes)
}

/** Up to this size Android writes "900 B", and "0.90 kB" above it. */
private const val SHOWN_IN_BYTES = 900L

@Composable
internal fun sizeText(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/** Null for a date that no file has, such as one a broken archive names: Android cannot show every [Instant]. */
@Composable
internal fun Instant.dateAndTimeText(): String? =
    if (this in SHOWN_DATES) DateUtils.formatDateTime(LocalContext.current, toEpochMilli(), DATE_AND_TIME) else null

private val SHOWN_DATES = Instant.parse("0001-01-01T00:00:00Z")..Instant.parse("9999-12-31T00:00:00Z")

/** "12:05", or "1:12:05" */
internal fun Duration.text(): String = DateUtils.formatElapsedTime(seconds)

/** "12 files, 3 folders", and whether the count goes on. */
@Composable
internal fun ItemsTotal.containsText(): String {
    val filesText = pluralStringResource(R.plurals.details_files, files, files)
    val foldersText = pluralStringResource(R.plurals.details_folders, folders, folders)
    val withFolders = stringResource(R.string.details_files_and_folders, filesText, foldersText)
    val both = if (folders == 0) filesText else withFolders
    return if (complete) both else stringResource(R.string.details_so_far, both)
}

/** "Picture (JPG)" */
@Composable
internal fun Entry.typeText(): String {
    val type = stringResource(fileType.label())
    val ending = name.drop(stemLength(name, kind) + 1)
    return if (ending.isEmpty()) type else stringResource(R.string.details_type_value, type, ending.uppercase())
}

@StringRes
private fun FileType.label(): Int =
    when (this) {
        FileType.Folder -> R.string.details_type_folder
        FileType.Image -> R.string.details_type_image
        FileType.Video -> R.string.details_type_video
        FileType.Audio -> R.string.details_type_audio
        FileType.Archive -> R.string.details_type_archive
        FileType.Apk -> R.string.details_type_apk
        FileType.Rom -> R.string.details_type_rom
        FileType.Document -> R.string.details_type_document
        FileType.Code -> R.string.details_type_code
        FileType.Other -> R.string.details_type_other
    }

@StringRes
internal fun ChecksumKind.label(): Int =
    when (this) {
        ChecksumKind.Crc32 -> R.string.checksum_crc32
        ChecksumKind.Md5 -> R.string.checksum_md5
        ChecksumKind.Sha1 -> R.string.checksum_sha1
        ChecksumKind.Sha256 -> R.string.checksum_sha256
    }

/** "1.2 GB of 30 GB read" */
@Composable
internal fun ChecksumProgress.Reading.text(): String {
    val done = sizeText(read)
    return total?.let { stringResource(R.string.checksum_reading, done, sizeText(it)) }
        ?: stringResource(R.string.checksum_reading_unknown, done)
}
