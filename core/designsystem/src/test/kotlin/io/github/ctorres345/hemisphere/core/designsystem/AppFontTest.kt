package io.github.ctorres345.hemisphere.core.designsystem

import android.graphics.Paint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppFontTest {
    private val paint =
        Paint().apply {
            typeface = RuntimeEnvironment.getApplication().resources.getFont(R.font.atkinson_hyperlegible_next)
            textSize = 100f
        }

    @Test
    fun `letters the font does not have come from the system's fonts`() {
        assertTrue(paint.hasGlyph("a"))
        assertTrue(paint.hasGlyph("Ж"))
    }

    @Test
    fun `numbers can be set at one width`() {
        paint.fontFeatureSettings = "tnum"

        assertEquals(paint.measureText("0000"), paint.measureText("1111"), 0f)
    }
}
