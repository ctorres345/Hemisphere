package io.github.ctorres345.hemisphere.feature.browser.password

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.PasswordDialog
import io.github.ctorres345.hemisphere.core.designsystem.PasswordQuestion
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.messageRes

/** Shows the password dialog while there is a [prompt]. */
@Composable
internal fun PasswordDialogHost(
    prompt: PasswordPrompt?,
    onIntent: (BrowserIntent) -> Unit,
) {
    if (prompt == null) return
    val problem = prompt.refusal?.takeIf { it != FsError.PasswordNeeded }
    // What is typed for one archive never shows for another.
    key(prompt.archive) {
        PasswordDialog(
            question =
                PasswordQuestion(
                    archive = prompt.archive.name.orEmpty(),
                    isChecking = prompt.isChecking,
                    isWrong = prompt.refusal == FsError.PasswordNeeded,
                    problem = problem?.let { stringResource(it.messageRes()) },
                ),
            onSubmit = { onIntent(BrowserIntent.Password(PasswordIntent.Submit(ArchivePassword(it)))) },
            onDismiss = { onIntent(BrowserIntent.Password(PasswordIntent.Dismiss)) },
        )
    }
}
