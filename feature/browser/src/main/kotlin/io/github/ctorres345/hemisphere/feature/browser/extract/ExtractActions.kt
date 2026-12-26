package io.github.ctorres345.hemisphere.feature.browser.extract

import android.database.SQLException
import io.github.ctorres345.hemisphere.core.domain.files.ExtractArchiveResult
import io.github.ctorres345.hemisphere.core.domain.files.ExtractArchiveUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The part of `BrowserViewModel` that runs Extract. A second press while the first is still being queued does
 * nothing. Leaving the screen does not cancel the queueing, so that what the user asked for is not lost.
 */
internal class ExtractActions(
    private val scope: CoroutineScope,
    private val extractArchive: ExtractArchiveUseCase,
    private val emit: (ExtractResult) -> Unit,
) {
    private var queueing: Job? = null

    fun start(what: Extraction) {
        if (queueing?.isActive == true) return
        queueing = scope.launch { withContext(NonCancellable) { queue(what)?.let(emit) } }
    }

    private suspend fun queue(what: Extraction): ExtractResult? =
        try {
            when (extractArchive(what.path, what.folder)) {
                is ExtractArchiveResult.Queued -> ExtractResult.Queued(what)
                ExtractArchiveResult.InUse -> ExtractResult.Refused(ExtractRefusal.InUse)
                ExtractArchiveResult.Locked -> ExtractResult.Locked(what)
                ExtractArchiveResult.NotAnArchive -> null
            }
        } catch (ignored: SQLException) {
            ExtractResult.Refused(ExtractRefusal.NotSaved)
        }
}
