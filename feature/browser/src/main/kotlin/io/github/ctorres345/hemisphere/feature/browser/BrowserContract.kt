package io.github.ctorres345.hemisphere.feature.browser

import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.feature.browser.layout.BrowserWindow
import io.github.ctorres345.hemisphere.feature.browser.layout.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState

/**
 * Everything the Browser screen shows (architecture §6.1): the shell and both panes. Single shows the
 * active pane only; Dual shows both, side by side.
 *
 * [volumes] are the mounted volumes: the breadcrumbs name a folder's volume from them.
 *
 * [message] is the one-off message to show in the snackbar, cleared by [BrowserIntent.MessageShown].
 * [lastMessageId] only grows, so a message never has the id of one already shown.
 */
data class BrowserUiState(
    val shell: ShellState = ShellState(),
    val panes: Map<PaneId, PaneState> = emptyMap(),
    val volumes: List<Volume> = emptyList(),
    val message: BrowserMessage? = null,
    val lastMessageId: Int = 0,
) {
    /** The pane that takes input and system back. */
    val activePane: PaneState? get() = panes[shell.activePane]

    /** The panes on screen, left to right: both in Dual, the active one in Single. */
    val shownPanes: List<PaneId>
        get() = if (shell.layout == PaneLayout.Dual) PaneId.entries else listOf(shell.activePane)
}

/** Screen-wide state: which pane is active and the layout shown. The clipboard tray comes later. */
data class ShellState(
    val activePane: PaneId = PaneId.Left,
    val layout: PaneLayout = PaneLayout.Single,
)

/** A one-off message. A new [id] each time, so a repeated one shows again for its full time. */
data class BrowserMessage(
    val id: Int,
    val kind: Kind,
) {
    enum class Kind {
        /** The user tried to select a folder Android keeps private. */
        FolderIsPrivate,

        /** The user copied a folder's path. */
        PathCopied,
    }
}

/** Everything the user can do on the Browser screen. */
sealed interface BrowserIntent {
    /** An intent for one pane. */
    data class Pane(
        val pane: PaneId,
        val intent: PaneIntent,
    ) : BrowserIntent

    /** The screen measured its window: on start, on rotation and on resize. */
    data class WindowChanged(
        val window: BrowserWindow,
    ) : BrowserIntent

    /** The user tapped [pane]; in Dual it becomes the active pane. */
    data class Activate(
        val pane: PaneId,
    ) : BrowserIntent

    /** The toolbar toggle: pin the other layout for this orientation. */
    data object ToggleLayout : BrowserIntent

    /** The screen came back to the foreground; a folder its provider cannot watch is read again. */
    data object Resumed : BrowserIntent

    /** The screen put a folder's path on the system clipboard, and the system does not say so itself. */
    data object PathCopied : BrowserIntent

    /** The snackbar finished showing the message [id]. */
    data class MessageShown(
        val id: Int,
    ) : BrowserIntent
}

/** Everything that can change [BrowserUiState]. */
sealed interface BrowserResult {
    /** A result for one pane, reduced by `reducePane`. */
    data class Pane(
        val pane: PaneId,
        val result: PaneResult,
    ) : BrowserResult

    /** The layout shown changed. Both panes keep their state; Single shows the active one. */
    data class LayoutChanged(
        val layout: PaneLayout,
    ) : BrowserResult

    /** A volume was mounted, unmounted or granted. */
    data class VolumesChanged(
        val volumes: List<Volume>,
    ) : BrowserResult

    /** A folder's path was copied: the user is told. */
    data object PathCopied : BrowserResult

    /** The message [id] was shown. */
    data class MessageCleared(
        val id: Int,
    ) : BrowserResult

    /** [pane] is now the active pane. */
    data class Activated(
        val pane: PaneId,
    ) : BrowserResult
}
