package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.core.testing.FakeAccessChoiceRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class) // runCurrent
class ObserveLimitedBrowsingUseCaseTest {
    private val volumes = FakeVolumeRepository()
    private val choice = FakeAccessChoiceRepository()
    private val observe = ObserveLimitedBrowsingUseCase(volumes, choice)
    private val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)

    private fun mount(volume: Volume) = volumes.mount(volume, InMemoryProvider())

    @Test
    fun `a granted folder is the user's choice once it can be read`() =
        runTest {
            val folder = Volume(VolumeId("content://tree"), "Notes", Volume.Kind.GrantedFolder)
            mount(folder.copy(access = Volume.Access.NeedsGrant))
            assertEquals(LimitedBrowsing.Unavailable, observe().first())

            mount(folder.copy(pickedFolder = folder.root()))
            assertEquals(LimitedBrowsing.Chosen, observe().first())
        }

    @Test
    fun `a card that can be read with no permission is only offered until the user picks it`() =
        runTest {
            mount(card)
            assertEquals(LimitedBrowsing.Offered, observe().first())

            mount(card.copy(pickedFolder = card.root().child("ROMs")))
            assertEquals(LimitedBrowsing.Chosen, observe().first())
        }

    @Test
    fun `the choice to go on without access is remembered, and needs something to read`() =
        runTest {
            BrowseWithoutAccessUseCase(choice)()
            assertEquals(LimitedBrowsing.Unavailable, observe().first())

            mount(card.copy(access = Volume.Access.ReadOnly))
            assertEquals(LimitedBrowsing.Chosen, observe().first())
        }

    @Test
    fun `a card that is slow to answer at start is not taken for no card`() =
        runTest {
            val cardsKnown = volumes.startWithoutCards()
            val first = async { observe().first() }
            runCurrent()

            assertFalse(first.isCompleted)
            mount(card.copy(pickedFolder = card.root()))
            cardsKnown.complete(Unit)

            assertEquals(LimitedBrowsing.Chosen, first.await())
        }

    @Test
    fun `internal storage alone offers nothing`() =
        runTest {
            mount(Volume(VolumeId("primary"), "Internal", Volume.Kind.Internal))

            assertEquals(LimitedBrowsing.Unavailable, observe().first())
        }
}
