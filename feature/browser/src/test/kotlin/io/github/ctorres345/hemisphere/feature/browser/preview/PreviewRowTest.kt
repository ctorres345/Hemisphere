package io.github.ctorres345.hemisphere.feature.browser.preview

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.DpRect
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.platform.FilePreviews
import io.github.ctorres345.hemisphere.feature.browser.EntryList
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** When a row asks for the preview of its file, and what it shows meanwhile. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class PreviewRowTest {
    @get:Rule
    val compose = createComposeRule()

    /** Gives the previews it is told to [finish], all of them red, and notes who asked and who left. */
    private class ManualPreviews : FilePreviews {
        val asked = mutableListOf<Entry>()
        val left = mutableListOf<Entry>()
        private val finished = CompletableDeferred<Unit>()

        fun finish() {
            finished.complete(Unit)
        }

        override fun ready(
            file: LocatedEntry,
            sizePx: Int,
        ): Bitmap? = null

        override suspend fun load(
            file: LocatedEntry,
            sizePx: Int,
        ): Bitmap {
            asked += file.entry
            try {
                finished.await()
            } finally {
                if (!finished.isCompleted) left += file.entry
            }
            return Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        }
    }

    private val previews = ManualPreviews()
    private var entries by mutableStateOf(emptyList<Entry>())

    private fun show(shown: List<Entry>) {
        entries = shown
        compose.setContent {
            HemisphereTheme {
                CompositionLocalProvider(LocalFilePreviews provides previews) {
                    val listing = Listing(entries, complete = true)
                    EntryList(
                        TabState(backStack = listOf(FsPath.root(VolumeId("v"))), listing = listing),
                        onIntent = {},
                    )
                }
            }
        }
        settle()
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(SETTLED_MS)
        compose.waitForIdle()
    }

    private fun nameBounds(name: String): DpRect =
        compose.onNodeWithText(name, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun showsRed(name: String): Boolean {
        val pixels = compose.onNode(hasText(name) and hasClickAction()).captureToImage().asAndroidBitmap()
        return (0 until pixels.width).any { pixels.getPixel(it, pixels.height / 2) == Color.RED }
    }

    @Test
    fun `the type's icon shows first, and the preview takes its place without moving the row`() {
        show(listOf(photo(1)))
        assertFalse(showsRed("photo 1.jpg"))
        val before = nameBounds("photo 1.jpg")

        previews.finish()
        compose.waitForIdle()

        assertTrue(showsRed("photo 1.jpg"))
        assertEquals(before, nameBounds("photo 1.jpg"))
    }

    @Test
    fun `only the rows on screen ask, and scrolling away stops them`() {
        show(List(1_000) { photo(it) })
        val first = previews.asked.toList()
        assertTrue("${first.size} asked", first.size in 5..40)
        assertEquals(photo(0), first.first())

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(500)
        settle()

        assertTrue("${previews.left.size} of ${first.size} left", previews.left.containsAll(first))
        assertTrue("${previews.asked.size} asked", previews.asked.size <= 2 * first.size + 10)
        assertTrue(photo(500) in previews.asked)
    }

    @Test
    fun `rows that only fly by ask for nothing`() {
        show(List(1_000) { photo(it) })
        compose.mainClock.autoAdvance = false
        val before = previews.asked.size

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(300)
        compose.mainClock.advanceTimeByFrame()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(600)
        compose.mainClock.advanceTimeBy(SETTLED_MS)

        assertFalse(previews.asked.drop(before).any { it == photo(300) })
        assertTrue(photo(600) in previews.asked)
    }

    @Test
    fun `a file that changed asks again`() {
        show(listOf(photo(1)))
        previews.finish()
        compose.waitForIdle()

        entries = listOf(photo(1).copy(size = 2))
        compose.waitForIdle()
        settle()

        assertEquals(listOf(1L, 2L), previews.asked.map { it.size })
        assertTrue(showsRed("photo 1.jpg"))
    }

    private fun photo(number: Int) = Entry("photo $number.jpg", Entry.Kind.File, size = 1)

    private companion object {
        const val SETTLED_MS = 200L
    }
}
