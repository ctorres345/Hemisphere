package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.data.text.StoredFile
import io.github.ctorres345.hemisphere.core.data.text.TextFileRepository
import io.github.ctorres345.hemisphere.core.fs.DefaultDispatcher
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Reads a text file whole, finds out its encoding and line endings, and says whether it can be changed. */
class OpenTextFileUseCase
    @Inject
    constructor(
        private val files: TextFileRepository,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        suspend operator fun invoke(path: FsPath): OpenTextResult =
            when (val read = files.read(path, MAX_READ_BYTES)) {
                is FsResult.Err -> OpenTextResult.Failed(read.error)
                is FsResult.Ok -> withContext(dispatcher) { open(read.value) }
            }

        private fun open(file: StoredFile): OpenTextResult {
            val decoded = file.bytes.decodeText() ?: return OpenTextResult.NotText
            val reason =
                when {
                    file.readOnly -> ReadOnlyReason.Storage
                    file.bytes.size > MAX_EDIT_BYTES -> ReadOnlyReason.TooLarge
                    decoded.text.hasLongLine() -> ReadOnlyReason.LongLines
                    else -> null
                }
            val rows = if (reason == null) null else TextRows.of(decoded.text)
            return OpenTextResult.Opened(TextFile(decoded.text, decoded.format, file.version, reason, rows))
        }

        /** A lone CR ends no line here, as Android's text layout goes on past it. */
        private fun String.hasLongLine(): Boolean = splitToSequence('\n').any { it.length > MAX_EDIT_LINE }
    }
