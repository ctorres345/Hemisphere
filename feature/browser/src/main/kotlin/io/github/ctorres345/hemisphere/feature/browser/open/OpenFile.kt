package io.github.ctorres345.hemisphere.feature.browser.open

import android.webkit.MimeTypeMap
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting
import java.util.Locale

/** A file the user tapped in [folder], open in [pane], to open in an app that handles [mimeType]. */
data class FileToOpen(
    val pane: PaneId,
    val folder: FsPath,
    val path: FsPath,
    val mimeType: String,
)

/** [file] waiting for the screen to start another app. A new [id] for each tap, so the same file opens again. */
data class FileOpening(
    val id: Int,
    val file: FileToOpen,
)

/** Why no other app started for a [FileOpening]. */
sealed interface OpenProblem {
    /** No app on the device opens this kind of file. */
    data object NoApp : OpenProblem

    /** An app to install: Android refuses that, without a word, to an app that did not ask for the permission. */
    data object CannotInstall : OpenProblem

    /** The file could not be handed to another app. */
    data class Failed(
        val error: FsError,
    ) : OpenProblem
}

/** What can change `BrowserUiState.opening`. Wrapped in `BrowserResult.OpenFile`. */
sealed interface OpenFileResult {
    /** The user tapped [file]: the screen is to open it. */
    data class Asked(
        val file: FileToOpen,
    ) : OpenFileResult

    /** The opening [id] ended: another app started, or [problem] says why not. */
    data class Ended(
        val id: Int,
        val problem: OpenProblem?,
    ) : OpenFileResult
}

/**
 * The file [intent] opens, a row of the open folder's listing; null when it is not a tap on one. While
 * selecting, a tap selects instead.
 */
internal fun TabState.fileToOpen(
    pane: PaneId,
    intent: PaneIntent,
): FileToOpen? {
    val file = (intent as? PaneIntent.OpenEntry)?.takeIf { it.from == folder }?.entry
    if (selecting || file?.kind != Entry.Kind.File) return null
    return FileToOpen(pane, folder, folder.child(file.name, file.ref), mimeTypeOf(file.name))
}

/** The type Android knows for the extension of [name], or any type: then every app that opens files is offered. */
private fun mimeTypeOf(name: String): String {
    val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: ANY_TYPE
}

private const val ANY_TYPE = "*/*"

/** The type of an Android app's file. */
internal const val APK_TYPE = "application/vnd.android.package-archive"
