package io.github.ctorres345.hemisphere.feature.browser.rename

import io.github.ctorres345.hemisphere.core.domain.files.CompressEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.CreateEntryResult
import io.github.ctorres345.hemisphere.core.domain.files.CreateEntryUseCase
import io.github.ctorres345.hemisphere.core.domain.files.RenameEntryResult
import io.github.ctorres345.hemisphere.core.domain.files.RenameEntryUseCase
import io.github.ctorres345.hemisphere.feature.browser.compress.toNameResult

/** Queues the job that a confirmed [NameDialog] asks for. */
internal class NameJobs(
    private val renameEntry: RenameEntryUseCase,
    private val createEntry: CreateEntryUseCase,
    private val compressEntries: CompressEntriesUseCase,
) {
    suspend fun queue(dialog: NameDialog): NameResult {
        val name = dialog.finalName
        val entry = dialog.entry
        return when {
            entry != null -> renameEntry(dialog.folder.child(entry.name, entry.ref), name).toNameResult(name)
            dialog.packs.isEmpty() -> createEntry(dialog.folder, name, dialog.creates).toNameResult(name)
            else -> compressEntries(dialog.packs.map { it.path }, dialog.folder, name).toNameResult(name)
        }
    }
}

private fun CreateEntryResult.toNameResult(name: String): NameResult =
    when (this) {
        is CreateEntryResult.Queued -> NameResult.Queued(name)
        CreateEntryResult.InUse -> NameResult.Refused(NameProblem.InUse)
        is CreateEntryResult.Failed -> NameResult.Refused(error.asNameProblem())
    }

private fun RenameEntryResult.toNameResult(name: String): NameResult =
    when (this) {
        is RenameEntryResult.Queued -> NameResult.Queued(name)
        RenameEntryResult.Unchanged -> NameResult.Closed
        RenameEntryResult.InUse -> NameResult.Refused(NameProblem.InUse)
        is RenameEntryResult.Failed -> NameResult.Refused(error.asNameProblem())
    }
