package io.github.ctorres345.hemisphere.feature.browser.clipboard

import android.text.BidiFormatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.messageRes

/** The snackbar's text for this notice. */
@Composable
internal fun ClipboardNotice.text(): String =
    when (this) {
        is ClipboardNotice.Filled -> pluralStringResource(R.plurals.clipboard_filled, count, count)
        is ClipboardNotice.Queued -> queuedText()
        is ClipboardNotice.Refused -> stringResource(reason.messageRes(action))
    }

@Composable
private fun ClipboardNotice.Queued.queuedText(): String {
    val message =
        when (action) {
            ClipboardAction.Copy -> R.plurals.clipboard_copying
            ClipboardAction.Move -> R.plurals.clipboard_moving
        }
    val started = pluralStringResource(message, count, count, folderName(folder))
    if (skipped == 0) return started
    val left = pluralStringResource(R.plurals.clipboard_skipped, skipped, skipped)
    return stringResource(R.string.clipboard_started_skipped, started, left)
}

private fun ClipboardRefusal.messageRes(action: ClipboardAction): Int =
    when (this) {
        ClipboardRefusal.Private -> {
            R.string.browser_locked_message
        }

        ClipboardRefusal.IntoItself -> {
            when (action) {
                ClipboardAction.Copy -> R.string.clipboard_copy_into_itself
                ClipboardAction.Move -> R.string.clipboard_move_into_itself
            }
        }

        ClipboardRefusal.IntoArchive -> {
            R.string.clipboard_into_archive
        }

        ClipboardRefusal.AlreadyThere -> {
            R.string.clipboard_already_there
        }

        ClipboardRefusal.InUse -> {
            R.string.name_error_in_use
        }

        ClipboardRefusal.Gone -> {
            R.string.clipboard_gone
        }

        ClipboardRefusal.NotSaved -> {
            R.string.name_error_generic
        }

        is ClipboardRefusal.Unreadable -> {
            error.messageRes()
        }
    }

/** A folder's name inside a sentence, isolated so its direction does not turn the sentence around. */
@Composable
internal fun folderName(name: String?): String =
    BidiFormatter.getInstance().unicodeWrap(name ?: stringResource(R.string.browser_home))
