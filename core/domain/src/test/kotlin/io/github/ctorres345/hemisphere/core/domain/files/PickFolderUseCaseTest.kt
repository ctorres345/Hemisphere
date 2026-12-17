package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.GrantRequest
import io.github.ctorres345.hemisphere.core.testing.FakeGrantRequests
import org.junit.Assert.assertEquals
import org.junit.Test

class PickFolderUseCaseTest {
    @Test
    fun `Pick a folder asks for the tree picker`() {
        val requests = FakeGrantRequests()

        PickFolderUseCase(requests)()

        assertEquals(listOf(GrantRequest.PickFolder), requests.sent)
    }
}
