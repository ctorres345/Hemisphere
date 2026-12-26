package io.github.ctorres345.hemisphere.feature.browser.password

import io.github.ctorres345.hemisphere.core.domain.files.UnlockArchiveUseCase
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The part of `BrowserViewModel` that runs the password dialog. [onUnlocked] goes on with what it was asked for. */
internal class PasswordActions(
    private val scope: CoroutineScope,
    private val unlockArchive: UnlockArchiveUseCase,
    private val prompt: () -> PasswordPrompt?,
    private val emit: (PasswordResult) -> Unit,
    private val onUnlocked: (PasswordPrompt) -> Unit,
) {
    private var checking: Job? = null

    fun ask(question: PasswordPrompt?) {
        if (question != null) emit(PasswordResult.Asked(question))
    }

    fun onIntent(intent: PasswordIntent) {
        when (intent) {
            is PasswordIntent.Submit -> {
                submit(intent.password)
            }

            PasswordIntent.Dismiss -> {
                checking?.cancel()
                emit(PasswordResult.Dismissed)
            }
        }
    }

    private fun submit(password: ArchivePassword) {
        val asked = prompt()?.takeIf { !it.isChecking } ?: return
        emit(PasswordResult.Submitted)
        checking?.cancel()
        checking =
            scope.launch {
                val opened = unlockArchive(asked.archive, password)
                // Its card was pulled meanwhile, say, and the dialog closed with that.
                if (prompt()?.archive != asked.archive) return@launch
                when (opened) {
                    is FsResult.Err -> {
                        emit(PasswordResult.Refused(opened.error))
                    }

                    is FsResult.Ok -> {
                        emit(PasswordResult.Unlocked)
                        onUnlocked(asked)
                    }
                }
            }
    }
}
