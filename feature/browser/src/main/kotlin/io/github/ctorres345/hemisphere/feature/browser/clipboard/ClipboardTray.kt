package io.github.ctorres345.hemisphere.feature.browser.clipboard

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.icon

/**
 * Single's clipboard tray (prototype `.tray`): what is on it, Paste here and Clear. [fromName] names the folder the
 * entries are in, null when it is not known, as after its card was removed, or when they are in several. With no
 * [onPaste] there is no Paste button: Android keeps the open folder private.
 */
@Composable
internal fun ClipboardTray(
    clipboard: Clipboard,
    fromName: String?,
    onPaste: (() -> Unit)?,
    onClear: () -> Unit,
) {
    val items =
        when (clipboard.action) {
            ClipboardAction.Copy -> R.plurals.clipboard_items_copy
            ClipboardAction.Move -> R.plurals.clipboard_items_move
        }
    Tray(
        text =
            TrayText(
                name = stringResource(R.string.clipboard_title),
                icon = clipboard.action.icon(),
                title = pluralStringResource(items, clipboard.items.size, clipboard.items.size),
                details = fromName?.let { sourceText(folderName(it), clipboard.fileBytes) },
                closeLabel = stringResource(R.string.clipboard_clear),
            ),
        action = onPaste?.let { TrayAction(stringResource(R.string.clipboard_paste), R.drawable.ic_paste, it) },
        onClose = onClear,
    )
}

@Composable
private fun sourceText(
    folder: String,
    bytes: Long?,
): String =
    if (bytes == null) {
        stringResource(R.string.clipboard_from, folder)
    } else {
        val size = Formatter.formatShortFileSize(LocalContext.current, bytes)
        stringResource(R.string.clipboard_from_size, folder, size)
    }

private fun ClipboardAction.icon(): Int =
    when (this) {
        ClipboardAction.Copy -> SelectionAction.Copy
        ClipboardAction.Move -> SelectionAction.Move
    }.icon()
