package io.github.ctorres345.hemisphere.core.domain.details

import io.github.ctorres345.hemisphere.core.fs.FileFactsReader
import io.github.ctorres345.hemisphere.core.model.FileFacts
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import javax.inject.Inject

/** What only the inside of a picture, a video or an app tells about it; null for any other file, or a broken one. */
class GetFileFactsUseCase
    @Inject
    constructor(
        private val reader: FileFactsReader,
    ) {
        suspend operator fun invoke(file: LocatedEntry): FileFacts? = reader.read(file)
    }
