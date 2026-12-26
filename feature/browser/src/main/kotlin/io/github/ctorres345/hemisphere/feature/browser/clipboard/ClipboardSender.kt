package io.github.ctorres345.hemisphere.feature.browser.clipboard

import android.database.SQLException
import io.github.ctorres345.hemisphere.core.domain.files.CopyEntriesResult
import io.github.ctorres345.hemisphere.core.domain.files.CopyEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.GetFolderLockUseCase
import io.github.ctorres345.hemisphere.core.domain.files.MoveEntriesResult
import io.github.ctorres345.hemisphere.core.domain.files.MoveEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveFolderUseCase
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Queues the job that copies or moves a [Clipboard], and says what came of it. */
internal class ClipboardSender(
    private val copyEntries: CopyEntriesUseCase,
    private val moveEntries: MoveEntriesUseCase,
    private val observeFolder: ObserveFolderUseCase,
    private val getFolderLock: GetFolderLockUseCase,
) {
    /** Sends rows just chosen in [pane] into [into]. */
    suspend fun send(
        chosen: Clipboard,
        into: FsPath,
        pane: PaneId,
    ): ClipboardResult = unlessPrivate(chosen, into) { queue(chosen, chosen.entries, into, pane) }

    /** Sends what waited on the tray: the source folder is read again, as entries can be deleted meanwhile. */
    suspend fun paste(
        clipboard: Clipboard,
        into: FsPath,
    ): ClipboardResult =
        unlessPrivate(clipboard, into) {
            val listing = observeFolder(clipboard.from, withHidden = true).first { it.complete }
            when (val error = listing.error) {
                null -> queue(clipboard, clipboard.leftIn(listing.entries), into, pane = null)
                FsError.NotFound -> ClipboardResult.Refused(clipboard, ClipboardRefusal.Gone)
                else -> ClipboardResult.Refused(clipboard, ClipboardRefusal.Unreadable(error))
            }
        }

    private suspend fun unlessPrivate(
        clipboard: Clipboard,
        into: FsPath,
        send: suspend () -> ClipboardResult,
    ): ClipboardResult =
        if (getFolderLock(into).locked) ClipboardResult.Refused(clipboard, ClipboardRefusal.Private) else send()

    private suspend fun queue(
        chosen: Clipboard,
        left: List<Entry>,
        into: FsPath,
        pane: PaneId?,
    ): ClipboardResult {
        val refusal = enqueue(chosen.action, left.map(chosen::pathOf), into)
        return if (refusal == null) {
            ClipboardResult.Queued(chosen, into, left.size, chosen.entries.size - left.size, pane)
        } else {
            ClipboardResult.Refused(chosen, refusal)
        }
    }

    /** Why nothing was queued, or null. Not cancellable: a job half queued must not be lost as the screen goes. */
    private suspend fun enqueue(
        action: ClipboardAction,
        sources: List<FsPath>,
        into: FsPath,
    ): ClipboardRefusal? =
        withContext(NonCancellable) {
            try {
                when (action) {
                    ClipboardAction.Copy -> copyEntries(sources, into).refusal()
                    ClipboardAction.Move -> moveEntries(sources, into).refusal()
                }
            } catch (ignored: SQLException) {
                ClipboardRefusal.NotSaved
            }
        }
}

private fun Clipboard.leftIn(listed: List<Entry>): List<Entry> {
    val names = entries.mapTo(HashSet()) { it.name }
    val sameName = listed.filter { it.name in names }
    val keys = entries.mapTo(HashSet()) { pathOf(it).key }
    return sameName.filter { pathOf(it).key in keys }
}

private fun CopyEntriesResult.refusal(): ClipboardRefusal? =
    when (this) {
        is CopyEntriesResult.Queued -> null
        CopyEntriesResult.InUse -> ClipboardRefusal.InUse
        CopyEntriesResult.DestinationInsideSource -> ClipboardRefusal.IntoItself
        CopyEntriesResult.NothingSelected -> ClipboardRefusal.Gone
    }

private fun MoveEntriesResult.refusal(): ClipboardRefusal? =
    when (this) {
        is MoveEntriesResult.Queued -> null
        MoveEntriesResult.InUse -> ClipboardRefusal.InUse
        MoveEntriesResult.DestinationInsideSource -> ClipboardRefusal.IntoItself
        MoveEntriesResult.AlreadyThere -> ClipboardRefusal.AlreadyThere
        MoveEntriesResult.NothingSelected -> ClipboardRefusal.Gone
    }
