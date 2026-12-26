package io.github.ctorres345.hemisphere.feature.browser

import io.github.ctorres345.hemisphere.core.domain.jobs.HasActiveJobsUseCase
import io.github.ctorres345.hemisphere.feature.browser.edit.textToEdit
import io.github.ctorres345.hemisphere.feature.browser.open.OpenFileResult
import io.github.ctorres345.hemisphere.feature.browser.open.fileToOpen
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.share.ShareResult
import io.github.ctorres345.hemisphere.feature.browser.share.filesToShare

/** The file [intent] opens in another app or in the text editor, or the files it shares; null when it does neither. */
internal fun TabState.handedOverBy(
    pane: PaneId,
    intent: PaneIntent,
    hasActiveJobs: HasActiveJobsUseCase,
): BrowserResult? =
    fileToOpen(pane, intent)?.let { BrowserResult.OpenFile(OpenFileResult.Asked(it, hasActiveJobs())) }
        ?: filesToShare(pane, intent)?.let { BrowserResult.Share(ShareResult.Asked(it)) }
        ?: textToEdit(intent)?.let(BrowserResult::EditText)
