package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.TextDraft
import io.github.ctorres345.hemisphere.core.model.TextFormat
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeTextDraftRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SaveTextDraftUseCaseTest {
    private val drafts = FakeTextDraftRepository()
    private val path = FsPath.root(VolumeId("sd")).child("a.txt")
    private val draft = TextDraft("text", TextFormat(), FileVersion("1"))

    @Test
    fun `a draft is kept for its file, and a failure is told`() =
        runTest {
            val saveDraft = SaveTextDraftUseCase(drafts)
            assertEquals(true, saveDraft(path, draft))
            assertEquals(mapOf(path to draft), drafts.drafts)
            drafts.fails = true
            assertEquals(false, saveDraft(path, draft))
        }
}
