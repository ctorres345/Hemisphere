package io.github.ctorres345.hemisphere.feature.browser.password

import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.archive
import io.github.ctorres345.hemisphere.feature.browser.BrowserResult
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.extract.Extraction
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/**
 * The dialog for an archive's password, open while there is a [prompt]. It opens by itself for a locked archive that
 * is looked into, but not for the one the user [declined] to unlock, until they open an archive again.
 */
data class PasswordState(
    val prompt: PasswordPrompt? = null,
    val declined: FsPath? = null,
)

/**
 * The question for the password of [archive], asked in [pane] while it shows [openFolder]: to extract it, or to look
 * into it when there is no [extraction]. [isChecking] is set while the last password is tried, and [refusal] is why it
 * did not open the archive: `PasswordNeeded` when it is wrong. The password itself is never in the state.
 */
data class PasswordPrompt(
    val pane: PaneId,
    val openFolder: FsPath,
    val archive: FsPath,
    val extraction: Extraction? = null,
    val isChecking: Boolean = false,
    val refusal: FsError? = null,
)

/** What the user did in the password dialog. */
sealed interface PasswordIntent {
    data class Submit(
        val password: ArchivePassword,
    ) : PasswordIntent

    data object Dismiss : PasswordIntent
}

/** What can change [PasswordState]. Wrapped in `BrowserResult.Password`. */
sealed interface PasswordResult {
    data class Asked(
        val prompt: PasswordPrompt,
    ) : PasswordResult

    data object Submitted : PasswordResult

    /** The archive is still locked. */
    data class Refused(
        val reason: FsError,
    ) : PasswordResult

    /** The archive is open. */
    data object Unlocked : PasswordResult

    data object Dismissed : PasswordResult
}

/** Pure: no I/O, no coroutines, no clock. */
internal fun reducePassword(
    state: PasswordState,
    result: PasswordResult,
): PasswordState =
    when (result) {
        is PasswordResult.Asked -> {
            state.copy(prompt = result.prompt)
        }

        PasswordResult.Submitted -> {
            state.copy(prompt = state.prompt?.copy(isChecking = true, refusal = null))
        }

        is PasswordResult.Refused -> {
            state.copy(prompt = state.prompt?.copy(isChecking = false, refusal = result.reason))
        }

        PasswordResult.Unlocked -> {
            PasswordState()
        }

        PasswordResult.Dismissed -> {
            PasswordState(declined = state.prompt?.takeIf { it.extraction == null }?.archive)
        }
    }

/** The question for the archive whose inside this tab of [pane] shows, or null when it is in none. */
internal fun TabState.passwordPromptIn(pane: PaneId): PasswordPrompt? =
    folder.archive?.let { PasswordPrompt(pane, openFolder = folder, archive = it) }

/** The panes on screen that look into [archive]. */
internal fun BrowserUiState.shownPanesInside(archive: FsPath): List<PaneId> =
    shownPanes.filter { pane -> panes[pane]?.run { tab.folder.archive } == archive }

/** Closes a dialog whose pane left the folder it was asked in, and opens one when [result] meets a locked archive. */
internal fun BrowserUiState.withPasswordAsked(result: BrowserResult): BrowserUiState {
    val kept = passwords.copy(prompt = passwords.prompt?.takeIf { isIn(it.pane, it.openFolder) })
    val change = (result as? BrowserResult.Pane)?.result
    val next =
        when {
            change is PaneResult.Opened -> kept.copy(declined = null)
            change is PaneResult.ListingChanged && kept.prompt == null -> kept.copy(prompt = lockedIn(result.pane))
            else -> kept
        }
    return if (next == passwords) this else copy(passwords = next)
}

private fun BrowserUiState.lockedIn(pane: PaneId): PasswordPrompt? {
    val tab = panes[pane]?.tab?.takeIf { it.listing.error == FsError.PasswordNeeded && pane in shownPanes }
    val isFree = naming == null && deleting == null
    return tab?.passwordPromptIn(pane)?.takeIf { isFree && it.archive != passwords.declined }
}
