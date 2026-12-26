package io.github.ctorres345.hemisphere.feature.browser.rename

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/** Why a name cannot be used, or why the last try was refused. */
sealed interface NameProblem {
    data object Empty : NameProblem

    /** The volume refuses [character] in a name. */
    data class IllegalCharacter(
        val character: Char,
    ) : NameProblem

    data object TooLong : NameProblem

    /** The volume would drop a dot or a space at the end. */
    data object BadEnding : NameProblem

    /** Any other name the volume or the app refuses, such as `..` or the Trash folder's own name. */
    data object NotAllowed : NameProblem

    /** Another entry of the folder has the name. */
    data object Taken : NameProblem

    /** A job that is not finished uses the entry or the name. */
    data object InUse : NameProblem

    /** The app could not save the job, as when the device's storage is full. Nothing was queued. */
    data object NotSaved : NameProblem

    /** The volume could not be read or changed. */
    data class Failed(
        val error: FsError,
    ) : NameProblem
}

/** What is wrong with the name in the open dialog, checked as the user types; null when it can be tried. */
fun BrowserUiState.nameProblem(): NameProblem? {
    val dialog = naming ?: return null
    return limitsAt(dialog.folder).problemWith(dialog.finalName) ?: NameProblem.Taken.takeIf { isUsedByAnotherRow(dialog) }
}

/** The limits of the volume of [folder]. */
internal fun BrowserUiState.limitsAt(folder: FsPath): VolumeLimits =
    volumes.firstOrNull { it.id == folder.volume }?.limits ?: VolumeLimits.NONE

private fun VolumeLimits.problemWith(name: String): NameProblem? {
    val illegal = name.firstOrNull { it in VolumeLimits.ALWAYS_FORBIDDEN || it in forbiddenNameChars }
    return when {
        name.isBlank() -> NameProblem.Empty
        illegal != null -> if (illegal.isISOControl()) NameProblem.NotAllowed else NameProblem.IllegalCharacter(illegal)
        !fitsLength(name) -> NameProblem.TooLong
        rejectsTrailingDotOrSpace && (name.endsWith('.') || name.endsWith(' ')) -> NameProblem.BadEnding
        else -> NameProblem.NotAllowed.takeIf { check(name) != null }
    }
}

private fun BrowserUiState.isUsedByAnotherRow(dialog: NameDialog): Boolean {
    val name = dialog.finalName
    val wanted = dialog.folder.nameKey(name)
    val tab = panes.getValue(dialog.pane).tab
    return tab.entriesOf(dialog.folder).any {
        val renamed = it.name == dialog.entry?.name && it.ref == dialog.entry.ref
        !renamed && it.name.length == name.length && dialog.folder.nameKey(it.name) == wanted
    }
}

/** What is known of [dir]: all it holds when it is the open folder, else what the search found in it. */
private fun TabState.entriesOf(dir: FsPath): List<Entry> =
    if (dir == folder) listing.entries else rows.filter { it.folder == dir }.map { it.entry }

/** The key of an entry called [name], to compare with others of this same folder. */
internal fun FsPath.nameKey(name: String): EntryKey = EntryKey.of(volume, listOf(name), caseInsensitive)

/** What the dialog says about an error from a use case. */
internal fun FsError.asNameProblem(): NameProblem =
    when (this) {
        FsError.InvalidName -> NameProblem.NotAllowed
        FsError.AlreadyExists -> NameProblem.Taken
        else -> NameProblem.Failed(this)
    }
