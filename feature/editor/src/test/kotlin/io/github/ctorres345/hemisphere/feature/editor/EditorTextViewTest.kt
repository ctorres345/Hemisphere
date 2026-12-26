package io.github.ctorres345.hemisphere.feature.editor

import android.os.Looper
import android.view.View.MeasureSpec
import androidx.activity.ComponentActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class EditorTextViewTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val view = EditorTextView(activity.get()).also(activity.get()::setContentView)

    private fun height(px: Int) {
        view.measure(
            MeasureSpec.makeMeasureSpec(WIDTH, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, WIDTH, px)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun cursorShows(): Boolean {
        val layout = view.layout
        val line = layout.getLineForOffset(view.selectionEnd)
        val shown = view.scrollY..view.scrollY + view.height
        return layout.getLineTop(line) in shown && layout.getLineBottom(line) in shown
    }

    @Test
    fun `the cursor stays in view when the keyboard takes half of the height`() {
        view.show("line\n".repeat(100))
        height(HEIGHT)
        view.setSelection(view.layout.getLineStart(view.layout.getLineForVertical(HEIGHT) - 2))
        assertTrue(cursorShows())

        height(HEIGHT / 2)

        assertTrue(cursorShows())
    }

    private companion object {
        const val WIDTH = 900
        const val HEIGHT = 500
    }
}
