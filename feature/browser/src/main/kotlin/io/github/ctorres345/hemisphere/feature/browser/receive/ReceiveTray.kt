package io.github.ctorres345.hemisphere.feature.browser.receive

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.clipboard.Tray
import io.github.ctorres345.hemisphere.feature.browser.clipboard.TrayAction
import io.github.ctorres345.hemisphere.feature.browser.clipboard.TrayText
import io.github.ctorres345.hemisphere.feature.browser.clipboard.folderName
import io.github.ctorres345.hemisphere.feature.browser.messageRes

/** Hands what the app was [sent] to the ViewModel, and tells the app how it ended. */
@Composable
internal fun ReceiveFiles(
    received: Received?,
    sent: SentFiles?,
    onIntent: (BrowserIntent) -> Unit,
) {
    val currentOnIntent by rememberUpdatedState(onIntent)
    val currentSent by rememberUpdatedState(sent)
    val uris = sent?.uris
    LaunchedEffect(uris) {
        if (uris != null) currentOnIntent(BrowserIntent.Receive(ReceiveIntent.Arrived(uris)))
    }
    val end = received?.end
    LaunchedEffect(end) {
        if (end != null) {
            currentOnIntent(BrowserIntent.Receive(ReceiveIntent.EndHandled))
            // Newer files may have come before the screen could tell: they still wait.
            currentSent?.takeIf { it.uris == received.uris }?.onEnd?.invoke(end)
        }
    }
}

/** Back at a root folder saves nothing. Inside a folder it goes up, as always. */
@Composable
internal fun BackCancelsReceive(
    enabled: Boolean,
    onIntent: (BrowserIntent) -> Unit,
) = BackHandler(enabled) { onIntent(BrowserIntent.Receive(ReceiveIntent.Cancel)) }

/**
 * The files that wait for a folder: how many, Save here and Cancel. With no [onSave] there is no Save button: Android
 * keeps the open folder private, or a search shows files of several folders.
 */
@Composable
internal fun ReceiveTray(
    received: Received,
    onSave: (() -> Unit)?,
    onCancel: () -> Unit,
) {
    val count = received.files?.size ?: received.uris.size
    Tray(
        text =
            TrayText(
                name = stringResource(R.string.receive_title),
                icon = R.drawable.ic_save,
                title = pluralStringResource(R.plurals.receive_items, count, count),
                details = received.details(),
                closeLabel = stringResource(R.string.receive_cancel),
            ),
        action = onSave?.let { TrayAction(stringResource(R.string.receive_save), R.drawable.ic_save, it) },
        onClose = onCancel,
    )
}

/** The name of a single file, and the size of all when every one is known. */
@Composable
private fun Received.details(): String? {
    val files = files ?: return null
    val name = files.singleOrNull()?.let { folderName(it.name) }
    val bytes = files.map { it.size ?: 0 }.takeIf { 0L !in it }?.sum()
    val size = bytes?.let { Formatter.formatShortFileSize(LocalContext.current, it) }
    return if (name != null && size != null) stringResource(R.string.receive_size_name, size, name) else name ?: size
}

/** The snackbar's text for this notice. */
@Composable
internal fun ReceiveNotice.text(): String =
    when (this) {
        is ReceiveNotice.Saving -> pluralStringResource(R.plurals.receive_saving, count, count, folderName(folder))
        ReceiveNotice.NothingToSave -> stringResource(R.string.receive_nothing)
        is ReceiveNotice.Refused -> stringResource(reason.messageRes())
    }

private fun ReceiveRefusal.messageRes(): Int =
    when (this) {
        ReceiveRefusal.Private -> R.string.browser_locked_message
        ReceiveRefusal.InUse -> R.string.name_error_in_use
        ReceiveRefusal.TooMany -> R.string.receive_too_many
        ReceiveRefusal.NotSaved -> R.string.name_error_generic
        is ReceiveRefusal.Unreadable -> error.messageRes()
    }
