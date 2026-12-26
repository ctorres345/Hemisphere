package io.github.ctorres345.hemisphere.feature.browser.rename

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.feature.browser.compress.zipNameOf
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId

/**
 * The open dialog for a rename or a new folder, file or zip in [pane]. It names [entry] of [folder], or a new entry
 * there, of the kind [creates], when [entry] is null. The pane has [openFolder] open, which is another one than
 * [folder] for a search result. With [packs] the new entry is a zip of them. [refusal] is why the last try was
 * refused; it goes away as the user types.
 */
data class NameDialog(
    val pane: PaneId,
    val folder: FsPath,
    val entry: Entry?,
    val name: String = entry?.name.orEmpty(),
    val submitting: Boolean = false,
    val refusal: NameProblem? = null,
    val creates: Entry.Kind = Entry.Kind.Folder,
    val openFolder: FsPath = folder,
    val packs: List<LocatedEntry> = emptyList(),
) {
    /** The name to use: what was typed, with the end that a zip gets. */
    internal val finalName: String get() = if (packs.isEmpty()) name else zipNameOf(name)
}

/** What the user can do in the dialog. Wrapped in `BrowserIntent.Naming`. */
sealed interface NameIntent {
    data class Edit(
        val name: String,
    ) : NameIntent

    data object Confirm : NameIntent

    data object Dismiss : NameIntent
}

/** What can change the dialog. Wrapped in `BrowserResult.Naming`. */
sealed interface NameResult {
    data class Opened(
        val dialog: NameDialog,
    ) : NameResult

    data class Edited(
        val name: String,
    ) : NameResult

    data object Submitted : NameResult

    /** Nothing was queued: the dialog stays and shows [problem]. */
    data class Refused(
        val problem: NameProblem,
    ) : NameResult

    /** The job is queued: the dialog closes and the list goes to [name], the one queued, once it is there. */
    data class Queued(
        val name: String,
    ) : NameResult

    data object Closed : NameResult
}
