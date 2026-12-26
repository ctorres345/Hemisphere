package io.github.ctorres345.hemisphere.feature.browser.open

import android.webkit.MimeTypeMap
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction.OpenWith
import io.github.ctorres345.hemisphere.feature.browser.selection.rowOf
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting
import java.util.Locale

/**
 * A file shown in [pane] with [folder] open, to open in an app that handles [mimeType]. With [choose] the user picks
 * the app now, whatever app they use for this type otherwise.
 */
data class FileToOpen(
    val pane: PaneId,
    val folder: FsPath,
    val path: FsPath,
    val mimeType: String,
    val choose: Boolean = false,
)

/**
 * [file] waiting for the screen to start another app. A new [id] for each tap, so the same file opens again.
 * [hasActiveJobs] is whether jobs were under way at the tap.
 */
data class FileOpening(
    val id: Int,
    val file: FileToOpen,
    val hasActiveJobs: Boolean = false,
)

/** Why no other app started for a [FileOpening]. */
sealed interface OpenProblem {
    /** No app on the device opens this kind of file. */
    data object NoApp : OpenProblem

    /** The file could not be handed to another app. */
    data class Failed(
        val error: FsError,
    ) : OpenProblem
}

/** What can change `BrowserUiState.opening`. Wrapped in `BrowserResult.OpenFile`. */
sealed interface OpenFileResult {
    /** The user tapped [file], or chose Open with or Open as: the screen is to open it. */
    data class Asked(
        val file: FileToOpen,
        val hasActiveJobs: Boolean = false,
    ) : OpenFileResult

    /** The opening [id] ended: another app started, or [problem] says why not. */
    data class Ended(
        val id: Int,
        val problem: OpenProblem?,
    ) : OpenFileResult
}

/**
 * The file [intent] opens, one of the rows shown: a tap, Open with or Open as. Null for another intent, or a tap to
 * drop. While selecting, a tap selects instead. A tapped file of unknown type always lets the user choose: a default
 * for any type would get every file Android does not know.
 */
internal fun TabState.fileToOpen(
    pane: PaneId,
    intent: PaneIntent,
): FileToOpen? {
    val type = if (intent is PaneIntent.OpenAs) intent.type.mimeType else null
    val file =
        when (intent) {
            is PaneIntent.OpenEntry -> if (selecting) null else rowOf(intent.entry, intent.from)
            is PaneIntent.Act -> intent.entry?.takeIf { intent.action == OpenWith }?.let { rowOf(it, intent.from) }
            is PaneIntent.OpenAs -> rowOf(intent.entry, intent.from)
            else -> null
        }
    if (file?.entry?.kind != Entry.Kind.File) return null
    val opensAs = type ?: mimeTypeOf(file.entry.name)
    val choose = intent !is PaneIntent.OpenEntry || opensAs == ANY_TYPE
    return FileToOpen(pane, folder, file.path, opensAs, choose)
}

/** Whether this is a file whose type Android does not know from its name. */
internal val Entry.hasUnknownType: Boolean get() = kind == Entry.Kind.File && mimeTypeOf(name) == ANY_TYPE

/**
 * The type Android knows for the extension of [name], or any type: then every app that opens files is offered. Android
 * has a type for plain data too (`.bin`), which says nothing about the file, so that is any type as well.
 */
internal fun mimeTypeOf(name: String): String {
    val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
    return if (type == null || type == PLAIN_DATA) ANY_TYPE else type
}

internal const val ANY_TYPE = "*/*"

private const val PLAIN_DATA = "application/octet-stream"
