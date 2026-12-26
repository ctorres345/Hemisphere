package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.data.text.FileWriteResult
import io.github.ctorres345.hemisphere.core.data.text.TextFileRepository
import io.github.ctorres345.hemisphere.core.data.text.copyNameFor
import io.github.ctorres345.hemisphere.core.fs.DefaultDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.TextFormat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Saves a text as a new file beside the one at a path, under the first free name as Keep both gives it. */
class SaveTextCopyUseCase
    @Inject
    constructor(
        private val files: TextFileRepository,
        private val volumes: VolumeRepository,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        suspend operator fun invoke(
            path: FsPath,
            text: String,
            format: TextFormat,
        ): SaveTextResult {
            val bytes = withContext(dispatcher) { text.encodeText(format) } ?: return SaveTextResult.CannotEncode
            return create(path, bytes, refused = emptySet())
        }

        /** Another app can take the name that was free a moment ago: then the next one is tried. */
        private tailrec suspend fun create(
            path: FsPath,
            bytes: ByteArray,
            refused: Set<String>,
        ): SaveTextResult {
            val free = volumes.copyNameFor(path, refused)
            if (free is FsResult.Err) return SaveTextResult.Failed(free.error)
            val name = (free as FsResult.Ok).value
            val copy = path.parent().child(name)
            val result = files.create(copy, bytes)
            val isTaken = result == FileWriteResult.Failed(FsError.AlreadyExists)
            return if (isTaken) create(path, bytes, refused + name) else result.asSaveResult(copy)
        }
    }
