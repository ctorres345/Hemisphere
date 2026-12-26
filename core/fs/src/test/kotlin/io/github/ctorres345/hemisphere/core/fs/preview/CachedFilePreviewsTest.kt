package io.github.ctorres345.hemisphere.core.fs.preview

import android.graphics.Bitmap
import android.graphics.Color
import io.github.ctorres345.hemisphere.core.fs.LocalProvider
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class CachedFilePreviewsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val card = VolumeId("card")
    private val root = FsPath.root(card)
    private val volumes = FakeVolumeRepository()
    private val made = mutableListOf<String>()
    private var broken = false
    private val cache: File by lazy { temporary.root.resolve("cache") }

    @Before
    fun mountCard() {
        val files = temporary.newFolder("card")
        listOf("a.jpg", "b.mp4", "c.apk", "d.txt").forEach { files.resolve(it).writeText("x") }
        volumes.mount(
            Volume(card, "Card", Volume.Kind.SdCard),
            LocalProvider(mapOf(card to files), Dispatchers.Unconfined),
        )
    }

    private var now = 0L

    private fun previews(
        dispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        maxBytes: Long = 1_000_000,
    ) = CachedFilePreviews(
        volumes = volumes,
        maker = { source, type, sizePx ->
            made += "$type"
            if (broken) {
                null
            } else {
                Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            }
        },
        disk = PreviewDiskCache(cache, maxBytes),
        ioDispatcher = dispatcher,
        memoryBytes = 1_000_000,
        now = { now },
    )

    private fun row(
        name: String,
        size: Long? = 1,
        modified: Instant? = Instant.ofEpochSecond(1),
    ) = LocatedEntry(root, Entry(name, Entry.Kind.File, size = size, modified = modified))

    @Test
    fun `pictures, videos and apps have a preview, other files none`() =
        runTest {
            val previews = previews()

            listOf("a.jpg", "b.mp4", "c.apk").forEach { assertNotNull(it, previews.load(row(it), SIZE)) }
            assertNull(previews.load(row("d.txt"), SIZE))
            assertNull(previews.load(row("gone.jpg"), SIZE))
            assertNull(previews.load(row("a.jpg", size = 0), SIZE))

            assertEquals(listOf("Image", "Video", "Apk"), made)
        }

    @Test
    fun `a preview is made once, and is ready at once after that`() =
        runTest {
            val previews = previews()
            assertNull(previews.ready(row("a.jpg"), SIZE))

            val first = previews.load(row("a.jpg"), SIZE)

            assertEquals(first, previews.load(row("a.jpg"), SIZE))
            assertEquals(first, previews.ready(row("a.jpg"), SIZE))
            assertEquals(1, made.size)
        }

    @Test
    fun `a file that gives none is not read again until it changes`() =
        runTest {
            val previews = previews()
            broken = true
            assertNull(previews.load(row("a.jpg"), SIZE))
            assertNull(previews.load(row("a.jpg"), SIZE))
            assertEquals(1, made.size)

            broken = false
            assertNotNull(previews.load(row("a.jpg", size = 2), SIZE))
        }

    @Test
    fun `a file that gave none is read again after a while, as its card may only have been busy`() =
        runTest {
            val previews = previews()
            broken = true
            previews.load(row("a.jpg"), SIZE)
            broken = false

            now += 29_000
            assertNull(previews.load(row("a.jpg"), SIZE))
            now += 1_000
            assertNotNull(previews.load(row("a.jpg"), SIZE))
        }

    @Test
    fun `it is made again when the size or the date of the file changes`() =
        runTest {
            val previews = previews()
            previews.load(row("a.jpg"), SIZE)

            assertNull(previews.ready(row("a.jpg", size = 2), SIZE))
            previews.load(row("a.jpg", size = 2), SIZE)
            previews.load(row("a.jpg", size = 2, modified = Instant.ofEpochSecond(2)), SIZE)

            assertEquals(3, made.size)
        }

    @Test
    fun `the next start finds it on the disk`() =
        runTest {
            previews().load(row("a.jpg"), SIZE)

            val preview = previews().load(row("a.jpg"), SIZE)

            assertEquals(SIZE, preview!!.width)
            assertTrue(Color.red(preview.getPixel(SIZE / 2, SIZE / 2)) > 200)
            assertEquals(1, made.size)
        }

    @Test
    fun `one that is damaged on the disk is made again`() =
        runTest {
            previews().load(row("a.jpg"), SIZE)
            cache.listFiles()!!.single().writeText("damaged")

            assertNotNull(previews().load(row("a.jpg"), SIZE))

            assertEquals(2, made.size)
        }

    @Test
    fun `the disk keeps no more than its limit, and the last ones used`() =
        runTest {
            val old = List(4) { row("a.jpg", size = 1L + it) }
            old.forEachIndexed { index, row ->
                val before = cache.listFiles().orEmpty().toSet()
                previews().load(row, SIZE)
                (cache.listFiles()!!.toSet() - before).single().setLastModified(1_000L * (index + 1))
            }
            val each = cache.listFiles()!!.first().length()
            previews().load(old[0], SIZE)

            previews(maxBytes = each * 4).load(row("a.jpg", size = 9), SIZE)

            assertEquals(3, cache.listFiles()!!.size)
            made.clear()
            previews().load(old[0], SIZE)
            assertEquals(emptyList<String>(), made)
            previews().load(old[1], SIZE)
            assertEquals(1, made.size)
        }

    @Test
    fun `a row that is gone before its turn is never read`() =
        runTest {
            val storage = HeldDispatcher()
            val previews = previews(storage)
            val rows = List(5) { launch { previews.load(row("a.jpg", size = 1L + it), SIZE) } }
            testScheduler.runCurrent()
            assertEquals(2, storage.held.size)

            rows.drop(2).forEach { it.cancel() }
            while (storage.held.isNotEmpty()) {
                storage.held.removeFirst().run()
                testScheduler.runCurrent()
            }

            assertEquals(2, made.size)
        }

    /** Holds what it is given until the test runs it. */
    private class HeldDispatcher : CoroutineDispatcher() {
        val held = ArrayDeque<Runnable>()

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            held += block
        }
    }

    private companion object {
        const val SIZE = 32
    }
}
