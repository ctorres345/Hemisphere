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
    val text =
        when (shown.kind) {
            is BrowserMessage.Kind.Plain -> stringResource(shown.kind.textRes())
            is BrowserMessage.Kind.NotOpened -> shown.kind.problem.text()
            is BrowserMessage.Kind.NotShared -> shown.kind.problem.text()
            is BrowserMessage.Kind.Clipboard -> shown.kind.notice.text()
            is BrowserMessage.Kind.Delete -> shown.kind.notice.text()
            is BrowserMessage.Kind.Bookmark -> shown.kind.notice.text()
            is BrowserMessage.Kind.Extract -> shown.kind.notice.text()
            is BrowserMessage.Kind.Compressing -> stringResource(R.string.compress_started, folderName(shown.kind.name))
            is BrowserMessage.Kind.Receive -> shown.kind.notice.text()
        }
    val currentOnIntent by rememberUpdatedState(onIntent)
    val action = (shown.kind as? BrowserMessage.Kind.Delete)?.notice?.action { currentOnIntent(it) }
    val context = LocalContext.current
    LaunchedEffect(shown.id) {
        snackbars.showOnce(context, text, action) {
            currentOnIntent(BrowserIntent.MessageShown(shown.id))
        }
    }
}

@StringRes
private fun BrowserMessage.Kind.Plain.textRes(): Int =
    when (this) {
        BrowserMessage.Kind.FolderIsPrivate -> R.string.browser_locked_message
        BrowserMessage.Kind.VolumeRemoved -> R.string.places_volume_removed
        BrowserMessage.Kind.ResultsRemoved -> R.string.search_results_removed
        BrowserMessage.Kind.PathCopied -> R.string.breadcrumb_path_copied
        BrowserMessage.Kind.NameIsHidden -> R.string.name_hidden_message
    }
