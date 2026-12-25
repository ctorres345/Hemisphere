package io.github.ctorres345.hemisphere

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.hypot

/** Draws the launcher icon's layers as Android does and checks what a launcher's mask and tint would do to them. */
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherIconTest {
    private val icon =
        ApplicationProvider.getApplicationContext<Context>().getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
    private val monochrome = checkNotNull(icon.monochrome) { "The icon has no themed version." }

    @Test
    fun `no launcher mask cuts the drawing`() {
        mapOf("foreground" to icon.foreground, "monochrome" to monochrome).forEach { (name, layer) ->
            val radius = layer.draw().farthestPixelFromCenter()
            assertTrue("The $name layer is empty", radius > 0)
            assertTrue("The $name layer reaches ${radius}dp from the center", radius <= SAFE_RADIUS_DP)
        }
    }

    @Test
    fun `the themed icon keeps the sun apart from the two lists`() {
        val layer = monochrome.draw()
        assertEquals("sun", 255, layer.alphaAt(x = 54, y = 40))
        assertEquals("left list", 153, layer.alphaAt(x = 40, y = 60))
        assertEquals("right list", 153, layer.alphaAt(x = 68, y = 60))
        assertEquals("gap between the sun and the lists", 0, layer.alphaAt(x = 40, y = 55))
        assertEquals("gap between the lists", 0, layer.alphaAt(x = 54, y = 60))
    }

    @Test
    fun `the color layers show the sun, the two lists and the evening sky`() {
        val foreground = icon.foreground.draw()
        assertColor("top of the sun", 0xFFFED86D, foreground, x = 54, y = 26)
        assertColor("bottom of the sun", 0xFFF8A05C, foreground, x = 54, y = 50)
        assertColor("left list", 0xFF7FD6D0, foreground, x = 40, y = 60)
        assertColor("right list", 0xFF7FD6D0, foreground, x = 68, y = 60)
        assertEquals("gap between the sun and the lists", 0, foreground.alphaAt(x = 40, y = 55))
        assertEquals("gap between the lists", 0, foreground.alphaAt(x = 54, y = 60))

        val background = icon.background.draw()
        assertColor("start of the sky", 0xFF17475A, background, x = 28, y = 22)
        assertColor("end of the sky", 0xFF0A1C2B, background, x = 80, y = 88)
    }

    private fun assertColor(
        part: String,
        expected: Long,
        layer: Bitmap,
        x: Int,
        y: Int,
    ) {
        val actual = layer[x * SCALE, y * SCALE]
        val matches =
            listOf<(Int) -> Int>(Color::alpha, Color::red, Color::green, Color::blue)
                .all { channel -> abs(channel(actual) - channel(expected.toInt())) <= GRADIENT_ROUNDING }
        assertTrue("The $part is ${Integer.toHexString(actual)}, not ${expected.toString(radix = 16)}", matches)
    }

    private fun Drawable.draw(): Bitmap =
        createBitmap(CANVAS_DP * SCALE, CANVAS_DP * SCALE).also {
            setBounds(0, 0, it.width, it.height)
            draw(Canvas(it))
        }

    private fun Bitmap.alphaAt(
        x: Int,
        y: Int,
    ): Int = Color.alpha(this[x * SCALE, y * SCALE])

    private fun Bitmap.farthestPixelFromCenter(): Double {
        val center = width / 2.0
        var farthest = 0.0
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (Color.alpha(this[x, y]) == 0) continue
                farthest = maxOf(farthest, hypot(x + 0.5 - center, y + 0.5 - center))
            }
        }
        return farthest / SCALE
    }

    private companion object {
        const val CANVAS_DP = 108
        const val SCALE = 4
        const val GRADIENT_ROUNDING = 3

        /** Half of the 66dp circle that every launcher mask leaves whole. */
        const val SAFE_RADIUS_DP = 33.0
    }
}
