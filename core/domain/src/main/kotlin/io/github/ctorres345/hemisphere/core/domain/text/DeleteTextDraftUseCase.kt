package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.data.text.TextDraftRepository
import io.github.ctorres345.hemisphere.core.model.FsPath
import javax.inject.Inject

/** Forgets the unsaved text of the file at a path. */
class DeleteTextDraftUseCase
    @Inject
    constructor(
        private val drafts: TextDraftRepository,
    ) {
        suspend operator fun invoke(path: FsPath) = drafts.delete(path)
    }
