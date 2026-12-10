package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ObserveVolumesUseCaseTest {
    private val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)

    @Test
    fun `emits the volumes again when a card is added and removed`() =
        runTest {
            val repository = FakeVolumeRepository()
            val observe = ObserveVolumesUseCase(repository)

            suspend fun ids() = observe().first().map { it.id }

            assertEquals(listOf(FakeVolumeRepository.TEST_VOLUME), ids())

            repository.mount(card, InMemoryProvider())
            assertEquals(listOf(FakeVolumeRepository.TEST_VOLUME, card.id), ids())

            repository.unmount(card.id)
            assertEquals(listOf(FakeVolumeRepository.TEST_VOLUME), ids())
        }
}
