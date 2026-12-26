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

class GetTextDraftUseCaseTest {
    private val drafts = FakeTextDraftRepository()
    private val path = FsPath.root(VolumeId("sd")).child("a.txt")
    private val draft = TextDraft("text", TextFormat(), FileVersion("1"))

    @Test
    fun `the draft of a file, or null without one`() =
        runTest {
            val getDraft = GetTextDraftUseCase(drafts)
            assertEquals(null, getDraft(path))
            drafts.drafts[path] = draft
            assertEquals(draft, getDraft(path))
        }
}
