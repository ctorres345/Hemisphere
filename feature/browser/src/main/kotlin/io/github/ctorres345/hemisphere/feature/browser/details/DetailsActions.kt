package io.github.ctorres345.hemisphere.feature.browser.details

import io.github.ctorres345.hemisphere.core.domain.details.ChecksumProgress
import io.github.ctorres345.hemisphere.core.domain.details.GetFileFactsUseCase
import io.github.ctorres345.hemisphere.core.domain.details.MeasureItemsUseCase
import io.github.ctorres345.hemisphere.core.domain.details.ReadChecksumsUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/**
 * The part of `BrowserViewModel` that fills the details sheet. All of it stops when the sheet closes, also when it
 * closes by itself because its folder went.
 */
internal class DetailsActions(
    private val scope: CoroutineScope,
    private val measureItems: MeasureItemsUseCase,
    private val getFileFacts: GetFileFactsUseCase,
    private val readChecksums: ReadChecksumsUseCase,
    private val state: () -> Details?,
    private val emit: (DetailsResult) -> Unit,
) {
    private var filling: Job? = null
    private var reading: Job? = null

    fun open(details: Details) {
        stop()
        emit(DetailsResult.Opened(details))
        val file = details.file
        filling =
            scope.launch {
                if (file == null) {
                    measureItems(details.items).whileShown(details).collect { emit(DetailsResult.Counted(it)) }
                } else {
                    val facts = getFileFacts(file)
                    if (details.isShown()) emit(DetailsResult.FactsRead(facts))
                }
            }
    }

    fun onIntent(intent: DetailsIntent) {
        when (intent) {
            DetailsIntent.ReadChecksums -> {
                read()
            }

            DetailsIntent.StopReading -> {
                reading?.cancel()
                // A read that ended just before the press keeps its result.
                if (state()?.checksums is ChecksumProgress.Reading) emit(DetailsResult.ChecksumsRead(null))
            }

            is DetailsIntent.Compare -> {
                emit(DetailsResult.ComparedWith(intent.expected))
            }

            DetailsIntent.Close -> {
                stop()
                emit(DetailsResult.Closed)
            }
        }
    }

    private fun read() {
        val details = state() ?: return
        val file = details.file
        if (file == null || details.checksums is ChecksumProgress.Reading) return
        reading?.cancel()
        emit(DetailsResult.ChecksumsRead(ChecksumProgress.Reading(read = 0, total = file.entry.size)))
        reading =
            scope.launch {
                readChecksums(file.path).whileShown(details).collect { emit(DetailsResult.ChecksumsRead(it)) }
            }
    }

    private fun stop() {
        filling?.cancel()
        reading?.cancel()
    }

    private fun <T> Flow<T>.whileShown(details: Details): Flow<T> = takeWhile { details.isShown() }

    /** Whether the open sheet is the one that [this] was, whatever it learned since. */
    private fun Details.isShown() = state()?.items === items
}
