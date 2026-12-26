package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.data.text.TextDraftRepository
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.TextDraft
import javax.inject.Inject

/** Keeps the unsaved text of the file at a path on the device, so that it is still there if Android closes the app. */
class SaveTextDraftUseCase
    @Inject
    constructor(
        private val drafts: TextDraftRepository,
    ) {
        /** False when it could not be written. */
        suspend operator fun invoke(
            path: FsPath,
            draft: TextDraft,
        ): Boolean = drafts.save(path, draft)
    }
