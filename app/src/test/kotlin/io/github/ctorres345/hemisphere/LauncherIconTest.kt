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
    fun `the themed icon keeps the cat apart from the halves`() {
        val layer = monochrome.draw()
        assertEquals("cat", 255, layer.alphaAt(x = 62, y = 44))
        assertEquals("upper half", 127, layer.alphaAt(x = 54, y = 27))
        assertEquals("lower half", 127, layer.alphaAt(x = 54, y = 78))
        assertEquals("line between the halves", 0, layer.alphaAt(x = 81, y = 54))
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

        /** Half of the 66dp circle that every launcher mask leaves whole. */
        const val SAFE_RADIUS_DP = 33.0
    }
}
