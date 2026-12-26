package io.github.ctorres345.hemisphere

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.test.core.app.ApplicationProvider
import io.github.ctorres345.hemisphere.core.designsystem.Accent
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereColors
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.hypot

/** Draws the launcher icon's layers as Android does and checks what a launcher's mask and tint would do to them. */
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherIconTest {
    private val compose = createComposeRule()

    // The app's manifest does not merge test dependencies: see LiveThemeTest.
    private val testActivity =
        object : ExternalResource() {
            override fun before() {
                val context = ApplicationProvider.getApplicationContext<Context>()
                shadowOf(context.packageManager)
                    .addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
            }
        }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(testActivity).around(compose)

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
    fun `the drawing's weight is in the middle`() {
        mapOf("foreground" to icon.foreground, "monochrome" to monochrome).forEach { (name, layer) ->
            val (x, y) = layer.draw().weightCenter()
            assertEquals("$name, left to right", CANVAS_DP / 2.0, x, CENTER_TOLERANCE_DP)
            assertEquals("$name, top to bottom", CANVAS_DP / 2.0, y, CENTER_TOLERANCE_DP)
        }
    }

    @Test
    fun `the themed icon keeps the sun apart from the two lists`() {
        val layer = monochrome.draw()
        assertEquals("sun", 255, layer.alphaAt(x = 54, y = 40))
        assertEquals("left list", 153, layer.alphaAt(x = 40, y = 60))
        assertEquals("right list", 153, layer.alphaAt(x = 68, y = 60))
        assertEquals("gap between the sun and the lists", 0, layer.alphaAt(x = 40, y = 54))
        assertEquals("gap between the lists", 0, layer.alphaAt(x = 54, y = 60))
    }

    @Test
    fun `the color layers use the dark theme's colors`() {
        lateinit var colors: HemisphereColors
        compose.setContent { HemisphereTheme(style = ThemeStyle.Dark) { colors = HemisphereTheme.colors } }
        compose.waitForIdle()
        val sun =
            colors.accents
                .getValue(Accent.Orange)
                .fill
                .toArgb()
        val list =
            colors.accents
                .getValue(Accent.Blue)
                .fill
                .toArgb()

        val foreground = icon.foreground.draw()
        assertColor("sun", sun, foreground, x = 54, y = 40)
        assertColor("left list", list, foreground, x = 40, y = 60)
        assertColor("right list", list, foreground, x = 68, y = 60)
        assertEquals("gap between the sun and the lists", 0, foreground.alphaAt(x = 40, y = 54))
        assertEquals("gap between the lists", 0, foreground.alphaAt(x = 54, y = 60))

        assertColor("background", colors.surfaceOverlay.toArgb(), icon.background.draw(), x = 54, y = 54)
    }

    private fun assertColor(
        part: String,
        expected: Int,
        layer: Bitmap,
        x: Int,
        y: Int,
    ) = assertEquals(part, Integer.toHexString(expected), Integer.toHexString(layer[x * SCALE, y * SCALE]))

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

    /** The average place of every drawn pixel, in dp. Opacity does not count: this is about the shape. */
    private fun Bitmap.weightCenter(): Pair<Double, Double> {
        var sumX = 0.0
        var sumY = 0.0
        var count = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (Color.alpha(this[x, y]) == 0) continue
                sumX += x + 0.5
                sumY += y + 0.5
                count++
            }
        }
        return sumX / count / SCALE to sumY / count / SCALE
    }

    private companion object {
        const val CANVAS_DP = 108
        const val SCALE = 4
        const val CENTER_TOLERANCE_DP = 0.5

        /** Half of the 66dp circle that every launcher mask leaves whole. */
        const val SAFE_RADIUS_DP = 33.0
    }
}
