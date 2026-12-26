package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.data.text.TextDraftRepository
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.TextDraft
import javax.inject.Inject

/** The text of the file at a path that the user changed and did not save, if any. */
class GetTextDraftUseCase
    @Inject
    constructor(
        private val drafts: TextDraftRepository,
    ) {
        suspend operator fun invoke(path: FsPath): TextDraft? = drafts.get(path)
    }
