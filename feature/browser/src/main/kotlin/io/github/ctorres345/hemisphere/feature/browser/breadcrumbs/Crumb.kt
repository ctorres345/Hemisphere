package io.github.ctorres345.hemisphere.feature.browser.breadcrumbs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.archive
import io.github.ctorres345.hemisphere.core.model.up
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/**
 * One breadcrumb: [folder] and the [label] it shows, null for a volume whose name is not known.
 * [enabled] is false when the app has no grant to open the folder; the crumb still shows.
 */
internal data class Crumb(
    val folder: FsPath,
    val label: String?,
    val enabled: Boolean,
)

/**
 * The breadcrumbs of [folder]: its [volume] first, then each folder down to [folder] itself. An archive
 * among them is one more folder. [volume] is
 * null when it is not listed: not mounted, not known yet, or internal storage without the storage
 * permission. Only then does [accessDenied], the open folder's own refusal, disable the crumbs; on a listed
 * volume the folders above a refused one can still be opened.
 */
internal fun crumbsOf(
    folder: FsPath,
    volume: Volume?,
    accessDenied: Boolean = false,
): List<Crumb> {
    val enabled = volume?.access?.browsable ?: !accessDenied
    return generateSequence(folder) { above -> above.up().takeIf { it != above } }
        .map { Crumb(it, label = it.name ?: it.archive?.name ?: volume?.label, enabled = enabled) }
        .toList()
        .asReversed()
}

/**
 * What a tap on a breadcrumb opens: null when this tab has left the folder the crumb was shown in, or
 * when the crumb is the open folder's own.
 */
internal fun TabState.openedByCrumb(tap: PaneIntent.OpenCrumb): PaneResult.Opened? =
    if (tap.from == folder && tap.folder != folder) PaneResult.Opened(tap.folder, tap.leaving) else null
