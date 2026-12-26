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
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.archive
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
    ): ClipboardResult = unlessRefused(chosen, into) { queue(chosen, chosen.items, into, pane) }

    /** Sends what waited on the tray: the source folders are read again, as entries can be deleted meanwhile. */
    suspend fun paste(
        clipboard: Clipboard,
        into: FsPath,
    ): ClipboardResult =
        unlessRefused(clipboard, into) {
            val left = mutableListOf<LocatedEntry>()
            var error: FsError? = null
            for ((folder, items) in clipboard.items.groupBy { it.folder }) {
                val listing = observeFolder(folder, withHidden = true).first { it.complete }
                left += items.leftIn(listing.entries)
                error = error ?: listing.error.takeUnless { it == FsError.NotFound }
            }
            if (error == null) {
                queue(clipboard, left, into, pane = null)
            } else {
                ClipboardResult.Refused(clipboard, ClipboardRefusal.Unreadable(error))
            }
        }

    private suspend fun unlessRefused(
        clipboard: Clipboard,
        into: FsPath,
        send: suspend () -> ClipboardResult,
    ): ClipboardResult =
        when {
            into.archive != null -> ClipboardResult.Refused(clipboard, ClipboardRefusal.IntoArchive)
            getFolderLock(into).locked -> ClipboardResult.Refused(clipboard, ClipboardRefusal.Private)
            else -> send()
        }

    private suspend fun queue(
        chosen: Clipboard,
        left: List<LocatedEntry>,
        into: FsPath,
        pane: PaneId?,
    ): ClipboardResult {
        val refusal = enqueue(chosen.action, left.map { it.path }, into)
        return if (refusal == null) {
            ClipboardResult.Queued(chosen, into, left.size, chosen.items.size - left.size, pane)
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

/** Those of these entries, all of one folder, that it still has: [listed] is what it holds now. */
private fun List<LocatedEntry>.leftIn(listed: List<Entry>): List<LocatedEntry> {
    val names = mapTo(HashSet()) { it.entry.name }
    val keys = mapTo(HashSet()) { it.path.key }
    return listed.filter { it.name in names }.map { LocatedEntry(first().folder, it) }.filter { it.path.key in keys }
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
