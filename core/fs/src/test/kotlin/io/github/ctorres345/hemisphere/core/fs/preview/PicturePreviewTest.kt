package io.github.ctorres345.hemisphere.core.fs.preview

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import io.github.ctorres345.hemisphere.core.fs.ShareSource
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.FileFacts
import io.github.ctorres345.hemisphere.core.model.FileType
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs

/** Real pictures through Android's own readers: the newer one, and the older one before Android 10. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28, 34])
class PicturePreviewTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val maker = AndroidPreviewMaker(RuntimeEnvironment.getApplication() as Application)

    /** Blue at its left end, red at its right one, and between them green over yellow. */
    private fun picture(
        width: Int = 600,
        height: Int = 200,
    ): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        fun part(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            part: Int,
        ) = canvas.drawRect(left * width, top * height, right * width, bottom * height, Paint().apply { color = part })
        part(0f, 0f, 1 / 3f, 1f, Color.BLUE)
        part(1 / 3f, 0f, 2 / 3f, 1 / 2f, Color.GREEN)
        part(1 / 3f, 1 / 2f, 2 / 3f, 1f, Color.YELLOW)
        part(2 / 3f, 0f, 1f, 1f, Color.RED)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
    }

    /** This JPEG with the [orientation] that a camera writes in it. */
    private fun ByteArray.takenAt(orientation: Int): ByteArray {
        val tiff =
            byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, 0, 1) +
                byteArrayOf(0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, 0, 0, 0, 0)
        val exif = "Exif".encodeToByteArray() + byteArrayOf(0, 0) + tiff
        val marker = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, (exif.size + 2).toByte())
        return copyOfRange(0, 2) + marker + exif + copyOfRange(2, size)
    }

    private fun factsOf(
        bytes: ByteArray,
        type: FileType = FileType.Image,
    ): FileFacts? {
        val file: File = folder.newFile().apply { writeBytes(bytes) }
        val context = RuntimeEnvironment.getApplication() as Application
        val reader = AndroidFileFactsReader(context, FakeVolumeRepository(InMemoryProvider()), Dispatchers.Unconfined)
        return reader.factsOf(ShareSource.LocalFile(file), type)
    }

    @Test
    fun `the size of a picture is that of the picture held upright`() {
        assertEquals(FileFacts.Picture(width = 600, height = 200), factsOf(picture()))
        assertEquals(FileFacts.Picture(width = 200, height = 600), factsOf(picture().takenAt(6)))
        assertEquals(FileFacts.Picture(width = 600, height = 200), factsOf(picture().takenAt(3)))
    }

    @Test
    fun `a broken file says nothing about itself`() {
        val broken = "not a picture".toByteArray()

        listOf(FileType.Image, FileType.Video, FileType.Apk).forEach { assertNull(factsOf(broken, it)) }
    }

    private fun preview(
        bytes: ByteArray,
        type: FileType = FileType.Image,
    ): Bitmap? {
        val file: File = folder.newFile().apply { writeBytes(bytes) }
        return maker.make(ShareSource.LocalFile(file), type, SIZE)
    }

    private fun assertColor(
        expected: Int,
        actual: Int,
    ) {
        val off = listOf(Color.red(expected) - Color.red(actual), Color.green(expected) - Color.green(actual))
        assertTrue(
            "%08x, not %08x".format(actual, expected),
            (off + (Color.blue(expected) - Color.blue(actual))).all {
                abs(it) <
                    40
            },
        )
    }

    @Test
    fun `a wide picture fills the square with its middle`() {
        val preview = preview(picture())!!

        assertEquals(SIZE to SIZE, preview.width to preview.height)
        assertColor(Color.GREEN, preview.getPixel(4, 8))
        assertColor(Color.GREEN, preview.getPixel(SIZE - 5, 8))
        assertColor(Color.YELLOW, preview.getPixel(SIZE / 2, SIZE - 8))
    }

    @Test
    fun `a photo taken with the camera turned is upright`() {
        // Turned a quarter to the right to be upright, so what was at the bottom is at the left.
        val right = preview(picture().takenAt(6))!!
        assertColor(Color.YELLOW, right.getPixel(8, SIZE / 2))
        assertColor(Color.GREEN, right.getPixel(SIZE - 8, SIZE / 2))

        val upsideDown = preview(picture().takenAt(3))!!
        assertColor(Color.YELLOW, upsideDown.getPixel(SIZE / 2, 8))

        val left = preview(picture().takenAt(8))!!
        assertColor(Color.GREEN, left.getPixel(8, SIZE / 2))
    }

    @Test
    fun `a picture smaller than the preview fills it too`() {
        assertEquals(SIZE, preview(picture(width = 12, height = 12))!!.width)
    }

    @Test
    fun `a broken picture has no preview`() {
        assertNull(preview("not a picture".encodeToByteArray()))
        assertNull(preview(ByteArray(0)))
        assertNull(preview(picture().copyOf(100)))
    }

    @Test
    fun `a file that is not there has none either`() {
        val gone = ShareSource.LocalFile(folder.root.resolve("gone.jpg"))

        listOf(FileType.Image, FileType.Video, FileType.Apk).forEach { assertNull(maker.make(gone, it, SIZE)) }
    }

    @Test
    fun `a picture that would take too much memory is not read`() {
        assertTrue(isReadable(8_000, 4_000))
        assertTrue(!isReadable(8_000, 4_001))
        assertTrue(!isReadable(10, 30_000))
        assertTrue(!isReadable(0, 100))
        assertNotNull(preview(picture(width = 300, height = 10)))
        assertNull(preview(picture(width = 400, height = 10)))
    }

    /** The start of a JPEG with these [parts], in hex, after a first one that has the marker of another in it. */
    private fun jpeg(vararg parts: String): ByteArray =
        (listOf("FFD8 FFE1 0006 FFC2 0000") + parts)
            .joinToString("")
            .replace(" ", "")
            .chunked(2) { it.toString().toInt(16).toByte() }
            .toByteArray()

    @Test
    fun `a photo may be bigger than another picture, unless all of it is read at once`() {
        val baseline = jpeg("FFC0 000B 08 2328 2EE0 03 000000", "FFDA 0002 03")

        fun reads(
            type: String,
            file: ByteArray = baseline,
        ) = isReadable(12_000, 9_000, type) { file.inputStream() }

        assertTrue(reads("image/jpeg"))
        // Markers may have more than one FF before them.
        assertTrue(!reads("image/jpeg", jpeg("FFFF C2 000B 08 2328 2EE0 03 000000", "FFDA 0002 03")))
        // One color after another.
        assertTrue(!reads("image/jpeg", jpeg("FFC0 000B 08 2328 2EE0 03 000000", "FFDA 0002 01")))
        assertTrue(!reads("image/jpeg", baseline.copyOf(9)))
        assertTrue(!reads("image/png"))
        assertTrue(!reads("image/heic"))
        assertTrue(!isReadable(20_000, 9_000, "image/jpeg") { baseline.inputStream() })
        assertTrue("8K", isReadable(7_680, 4_320, MAX_VIDEO_PIXELS))
        assertTrue("64 megapixels", isReadable(9_248, 6_936, "image/heic") { error("not read") })
    }

    @Test
    fun `a big photo is read at about the size of its preview`() {
        assertEquals(128, sampleSize(width = 12_000, height = 9_000, SIZE))
        assertEquals(1, sampleSize(width = 100, height = 90, SIZE))
        assertEquals(1, sampleSize(width = 12, height = 12, SIZE))
    }

    private companion object {
        const val SIZE = 64
    }
}
