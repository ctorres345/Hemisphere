package io.github.ctorres345.hemisphere.feature.browser.delete

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.DangerAction
import io.github.ctorres345.hemisphere.core.designsystem.DangerDialog
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.R

/** Shows the danger dialog while a delete for good waits for the user's yes. */
@Composable
internal fun DeleteDialogHost(
    dialog: DeleteDialog?,
    onIntent: (BrowserIntent) -> Unit,
) {
    if (dialog == null) return
    DangerDialog(
        title = stringResource(R.string.delete_title),
        text = dialog.text(),
        action =
            DangerAction(
                label = stringResource(R.string.action_delete_forever),
                icon = R.drawable.ic_delete,
                onClick = { onIntent(BrowserIntent.Delete(DeleteIntent.Confirm)) },
            ),
        onDismiss = { onIntent(BrowserIntent.Delete(DeleteIntent.Dismiss)) },
    )
}
