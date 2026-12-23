package io.github.ctorres345.hemisphere.feature.trash

import android.text.format.Formatter
import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.model.TrashItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** "3 selected · 1.2 GB", or "3 selected" when a size is not known. */
@Composable
internal fun selectionTitle(summary: TrashSummary): String =
    if (summary.complete) {
        counted(R.plurals.trash_selected_size, summary)
    } else {
        pluralStringResource(R.plurals.trash_selected, summary.count, summary.count)
    }

/** What the danger dialog says: how many items go, their size as far as it is known, and that it is for good. */
@Composable
internal fun deleteText(summary: TrashSummary): String =
    when {
        summary.complete -> counted(R.plurals.trash_delete_text_size, summary)
        summary.bytes > 0 -> counted(R.plurals.trash_delete_text_part, summary)
        else -> pluralStringResource(R.plurals.trash_delete_text, summary.count, summary.count)
    }

@Composable
private fun counted(
    @PluralsRes text: Int,
    summary: TrashSummary,
): String = pluralStringResource(text, summary.count, summary.count, sizeText(summary.bytes))

@Composable
internal fun sizeText(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/** The folder the item was in, "Download › ROMs", or [volume]'s name at its root; null when nobody knows. */
@Composable
internal fun TrashItem.originalFolder(volume: String): String? {
    val folders = origin?.parent()?.segments ?: return null
    return if (folders.isEmpty()) volume else folders.joinToString(stringResource(R.string.trash_path_separator))
}

/** The day, in the user's language and time zone. */
@Composable
internal fun dateText(instant: Instant): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(instant, locale) {
        DateTimeFormatter
            .ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(locale)
            .withZone(ZoneId.systemDefault())
            .format(instant)
    }
}
