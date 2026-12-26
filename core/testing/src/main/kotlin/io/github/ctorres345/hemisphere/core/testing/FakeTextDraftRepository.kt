package io.github.ctorres345.hemisphere.core.testing

import io.github.ctorres345.hemisphere.core.data.text.TextDraftRepository
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.TextDraft
import kotlinx.coroutines.CompletableDeferred

/** Drafts in memory. [fails] makes every save fail, as on a full device. */
class FakeTextDraftRepository(
    var fails: Boolean = false,
) : TextDraftRepository {
    val drafts = HashMap<FsPath, TextDraft>()

    /** How often a draft was to be saved. */
    var saves = 0

    /** Each save waits for it. */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun get(path: FsPath): TextDraft? = drafts[path]

    override suspend fun save(
        path: FsPath,
        draft: TextDraft,
    ): Boolean {
        gate?.await()
        saves++
        if (!fails) drafts[path] = draft
        return !fails
    }

    override suspend fun delete(path: FsPath) {
        drafts -= path
    }
}
