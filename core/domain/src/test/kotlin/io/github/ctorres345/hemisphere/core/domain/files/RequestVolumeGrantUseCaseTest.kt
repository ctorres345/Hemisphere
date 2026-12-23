package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.GrantRequest
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeGrantRequests
import org.junit.Assert.assertEquals
import org.junit.Test

class RequestVolumeGrantUseCaseTest {
    private val requests = FakeGrantRequests()
    private val request = RequestVolumeGrantUseCase(requests)

    @Test
    fun `a card asks for its own root`() {
        request(Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard))

        assertEquals(listOf(GrantRequest.VolumeRoot(VolumeId("1234-ABCD"))), requests.sent)
    }

    @Test
    fun `a folder granted by hand is picked again`() {
        request(Volume(VolumeId("content://tree/x"), "ROMs", Volume.Kind.GrantedFolder))

        assertEquals(listOf(GrantRequest.PickFolder), requests.sent)
    }
}
