package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.Listing
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Between looks for a folder on a volume that has just come back. */
private val RETURN_PAUSES = listOf(500.milliseconds, 1.seconds, 2.seconds)

/** The folder's entries as read so far, unsorted. */
internal fun readFolder(
    provider: FileSystemProvider,
    dir: FsPath,
): Flow<Listing> =
    flow {
        var entries = emptyList<Entry>()
        var failed = false
        // The provider ends its flow after an error, so nothing arrives once `failed` is set.
        provider.list(dir).collect { batch ->
            when (batch) {
                is FsResult.Ok -> {
                    entries = entries + batch.value.filterNot { InternalEntries.isInternal(it.name) }
                    emit(Listing(entries, complete = false))
                }

                is FsResult.Err -> {
                    failed = true
                    emit(Listing(entries, complete = true, error = batch.error))
                }
            }
        }
        if (!failed) emit(Listing(entries, complete = true))
    }

/**
 * As [readFolder], for a volume that has just come back. Android reports a card a moment before its storage
 * provider can find anything on it, so a folder that is not found is looked for again after each of
 * [RETURN_PAUSES].
 */
internal fun readJustBack(
    provider: FileSystemProvider,
    dir: FsPath,
): Flow<Listing> =
    flow {
        for (pause in RETURN_PAUSES) {
            var found = true
            readFolder(provider, dir).collect { listing ->
                found = listing.error != FsError.NotFound || listing.entries.isNotEmpty()
                if (found) emit(listing)
            }
            if (found) return@flow
            delay(pause)
        }
        emitAll(readFolder(provider, dir))
    }
