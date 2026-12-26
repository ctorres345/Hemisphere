package io.github.ctorres345.hemisphere.feature.browser.extract

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.clipboard.folderName
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.password.PasswordPrompt
import io.github.ctorres345.hemisphere.feature.browser.password.PasswordResult
import io.github.ctorres345.hemisphere.feature.browser.password.reducePassword
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.actionTarget
import io.github.ctorres345.hemisphere.feature.browser.selection.withoutSelected
import io.github.ctorres345.hemisphere.feature.browser.withMessage

/** The [archive] of [folder], shown in [pane], that the user wants to extract. */
data class Extraction(
    val pane: PaneId,
    val folder: FsPath,
    val archive: Entry,
) {
    internal val path: FsPath get() = folder.child(archive.name, archive.ref)
}

/** What Extract did. Wrapped in `BrowserResult.Extract`. */
sealed interface ExtractResult {
    data class Queued(
        val what: Extraction,
    ) : ExtractResult

    /** The archive needs its password first. */
    data class Locked(
        val what: Extraction,
    ) : ExtractResult

    /** Nothing was queued. */
    data class Refused(
        val reason: ExtractRefusal,
    ) : ExtractResult
}

/** Why nothing is extracted. */
enum class ExtractRefusal {
    /** A job that is not finished uses the archive or its folder. */
    InUse,

    /** The queue could not save the job, as when the device's own storage is full. */
    NotSaved,
}

/** What a message about Extract says. */
sealed interface ExtractNotice {
    /** The archive's files go into the new folder called [folder]. */
    data class Started(
        val folder: String,
    ) : ExtractNotice

    data class Refused(
        val reason: ExtractRefusal,
    ) : ExtractNotice
}

/** The archive [intent] extracts in this tab of [pane]; null for another intent, or a tap to drop ([actionTarget]). */
internal fun TabState.extractionFor(
    pane: PaneId,
    intent: PaneIntent,
): Extraction? {
    if (intent !is PaneIntent.Act || intent.action != SelectionAction.Extract) return null
    return actionTarget(intent)?.let { target ->
        target.items.singleOrNull()?.let { Extraction(pane, it.folder, it.entry) }
    }
}

/** Pure: no I/O, no coroutines, no clock. */
internal fun reduceExtract(
    state: BrowserUiState,
    result: ExtractResult,
): BrowserUiState =
    when (result) {
        is ExtractResult.Queued -> {
            val what = result.what
            val folder = ArchiveType.folderName(what.archive.name).orEmpty()
            state
                .withoutSelected(what.pane, listOf(LocatedEntry(what.folder, what.archive)))
                .withMessage(BrowserMessage.Kind.Extract(ExtractNotice.Started(folder)))
        }

        is ExtractResult.Locked -> {
            val what = result.what
            state.panes[what.pane]?.tab?.let { tab ->
                val prompt = PasswordPrompt(what.pane, tab.folder, what.path, what)
                state.copy(passwords = reducePassword(state.passwords, PasswordResult.Asked(prompt)))
            } ?: state
        }

        is ExtractResult.Refused -> {
            state.withMessage(BrowserMessage.Kind.Extract(ExtractNotice.Refused(result.reason)))
        }
    }

/** The snackbar's text for this notice. */
@Composable
internal fun ExtractNotice.text(): String =
    when (this) {
        is ExtractNotice.Started -> {
            stringResource(R.string.extract_started, folderName(folder))
        }

        is ExtractNotice.Refused -> {
            when (reason) {
                ExtractRefusal.InUse -> stringResource(R.string.name_error_in_use)
                ExtractRefusal.NotSaved -> stringResource(R.string.name_error_generic)
            }
        }
    }
