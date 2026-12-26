package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.data.text.FileWriteResult
import io.github.ctorres345.hemisphere.core.data.text.TextFileRepository
import io.github.ctorres345.hemisphere.core.fs.DefaultDispatcher
import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.TextFormat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Saves a text in the place of the file at a path, in the format it had. Nothing is written when the file no longer
 * holds the version it was opened with; without a version it takes the place of whatever is there.
 */
class SaveTextFileUseCase
    @Inject
    constructor(
        private val files: TextFileRepository,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        suspend operator fun invoke(
            path: FsPath,
            text: String,
            format: TextFormat,
            version: FileVersion?,
        ): SaveTextResult {
            val bytes = withContext(dispatcher) { text.encodeText(format) } ?: return SaveTextResult.CannotEncode
            return files.write(path, bytes, version).asSaveResult(path)
        }
    }

internal fun FileWriteResult.asSaveResult(path: FsPath): SaveTextResult =
    when (this) {
        is FileWriteResult.Written -> SaveTextResult.Saved(path, version)
        FileWriteResult.Changed -> SaveTextResult.Changed
        FileWriteResult.InUse -> SaveTextResult.InUse
        is FileWriteResult.Failed -> SaveTextResult.Failed(error)
    }
