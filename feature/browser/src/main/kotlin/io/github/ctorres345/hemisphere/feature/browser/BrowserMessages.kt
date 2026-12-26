package io.github.ctorres345.hemisphere.feature.browser

import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.showOnce
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.text
import io.github.ctorres345.hemisphere.feature.browser.clipboard.folderName
import io.github.ctorres345.hemisphere.feature.browser.clipboard.text
import io.github.ctorres345.hemisphere.feature.browser.delete.action
import io.github.ctorres345.hemisphere.feature.browser.delete.text
import io.github.ctorres345.hemisphere.feature.browser.extract.text
import io.github.ctorres345.hemisphere.feature.browser.open.text
import io.github.ctorres345.hemisphere.feature.browser.receive.text
import io.github.ctorres345.hemisphere.feature.browser.share.text

/** Shows [message] in the snackbar, in place of the one showing, and tells the ViewModel when it is done. */
@Composable
internal fun ShowMessage(
    message: BrowserMessage?,
    snackbars: SnackbarHostState,
    onIntent: (BrowserIntent) -> Unit,
) {
    val shown = message ?: return
    val text = shown.kind.text()
    val currentOnIntent by rememberUpdatedState(onIntent)
    val action = (shown.kind as? BrowserMessage.Kind.Delete)?.notice?.action { currentOnIntent(it) }
    val context = LocalContext.current
    LaunchedEffect(shown.id) {
        snackbars.showOnce(context, text, action) {
            currentOnIntent(BrowserIntent.MessageShown(shown.id))
        }
    }
}

@Composable
private fun BrowserMessage.Kind.text(): String =
    when (this) {
        is BrowserMessage.Kind.Plain -> stringResource(textRes())
        is BrowserMessage.Kind.NotOpened -> problem.text()
        is BrowserMessage.Kind.NotShared -> problem.text()
        is BrowserMessage.Kind.Clipboard -> notice.text()
        is BrowserMessage.Kind.Delete -> notice.text()
        is BrowserMessage.Kind.Bookmark -> notice.text()
        is BrowserMessage.Kind.Extract -> notice.text()
        is BrowserMessage.Kind.Compressing -> stringResource(R.string.compress_started, folderName(name))
        is BrowserMessage.Kind.Receive -> notice.text()
    }

@StringRes
private fun BrowserMessage.Kind.Plain.textRes(): Int =
    when (this) {
        BrowserMessage.Kind.FolderIsPrivate -> R.string.browser_locked_message
        BrowserMessage.Kind.VolumeRemoved -> R.string.places_volume_removed
        BrowserMessage.Kind.ArchiveGone -> R.string.browser_archive_gone
        BrowserMessage.Kind.Unpacking -> R.string.open_unpacking
        BrowserMessage.Kind.ResultsRemoved -> R.string.search_results_removed
        BrowserMessage.Kind.PathCopied -> R.string.breadcrumb_path_copied
        BrowserMessage.Kind.TooManyTabs -> R.string.tab_too_many
        BrowserMessage.Kind.NameIsHidden -> R.string.name_hidden_message
    }
