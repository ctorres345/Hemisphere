package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.StorageAccessState
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The app starts while the card is still busy with the writes of a stopped copy. */
class SlowCardStartTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val cardAnswers = CountDownLatch(1)

    /** Blocks its thread, as the system call on a busy card does. */
    private val slowProbe =
        object : VolumeProbe {
            override fun readable(root: File) = true

            override fun writable(root: File) = cardAnswers.await(1, TimeUnit.MINUTES)
        }
    private val scope = CoroutineScope(Dispatchers.IO)

    @After
    fun tearDown() {
        cardAnswers.countDown()
        scope.cancel()
    }

    @Test
    fun `internal storage is listed at once, and the card when it answers`() =
        runBlocking<Unit> {
            val repo = repository()
            val lists = Channel<List<VolumeId>>(Channel.UNLIMITED)
            scope.launch { repo.observeVolumes().collect { list -> lists.send(list.map { it.id }) } }
            val settled = scope.async { repo.observeSettledVolumes().first().map { it.id } }
            val own = listOf(PrimaryVolume, AppHomeVolume)

            assertEquals(own, withTimeout(WAIT_MS) { lists.receive() })
            assertFalse(settled.isCompleted)
            cardAnswers.countDown()

            assertEquals(own + CARD, withTimeout(WAIT_MS) { lists.receive() })
            assertEquals(own + CARD, withTimeout(WAIT_MS) { settled.await() })
        }

    private fun repository(): VolumeRepository {
        val access = TestStorageAccess(StorageAccessState.Granted)
        val card =
            MountedVolume(CARD.value, "SD card", Volume.Kind.SdCard, temp.newFolder("card"), "exfat", 32_000_000_000L)
        return DeviceVolumeRepository(
            base = appHomeVolumes(temp.newFolder("files"), temp.newFolder("storage"), access, Dispatchers.IO),
            device = DeviceStorage({ MutableStateFlow(listOf(card)) }, access, slowProbe, sdkInt = 34),
            volumeStore = TestVolumeStore(),
            ioDispatcher = Dispatchers.IO,
            scope = scope,
        )
    }

    private companion object {
        val CARD = VolumeId("1234-ABCD")
        const val WAIT_MS = 10_000L
    }
}
