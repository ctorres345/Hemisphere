package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.ReceivedFiles
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject

/**
 * The names and sizes of the files at the URIs that another app sent, without those that are never read
 * ([ReceivedFiles]). A name is as it will be saved, but for what only one volume refuses or a clash changes. A file
 * that the other app does not let us read stays, nameless: its job then says why it fails.
 */
class DescribeReceivedFilesUseCase
    @Inject
    constructor(
        private val received: ReceivedFiles,
    ) {
        suspend operator fun invoke(uris: List<String>): List<ReceivedFile> =
            coroutineScope {
                val turns = Semaphore(AT_ONCE)
                uris
                    .distinct()
                    .map { async { turns.withPermit { describe(it) } } }
                    .awaitAll()
                    .filterNotNull()
            }

        /** `null` for one that is never read. */
        private suspend fun describe(uri: String): ReceivedFile? {
            val found = received.describe(uri)
            if (found == FsResult.Err(FsError.Unsupported)) return null
            val file = if (found is FsResult.Ok) found.value else ReceivedFile(uri, name = "")
            return file.copy(name = savedName(file.name, VolumeLimits.NONE))
        }

        private companion object {
            /** Each question goes to another app, which may be slow; hundreds of files can come at once. */
            const val AT_ONCE = 8
        }
    }
