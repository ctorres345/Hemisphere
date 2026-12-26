package io.github.ctorres345.hemisphere.feature.browser.gamepad

import androidx.compose.foundation.lazy.grid.LazyGridState
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.locatedIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RowCursorTest {
    private val cursor = RowCursor()
    private val list = LazyGridState()
    private val folder = FsPath.root(VolumeId("primary"))

    private fun show(
        vararg keys: String,
        rowsAbove: Int = 0,
        complete: Boolean = true,
    ) {
        val rows = keys.map { Entry(it, Entry.Kind.File) }.locatedIn(folder)
        cursor.show(ShownRows(folder, rows, keys.asList(), rowsAbove, complete), list, focusGoesElsewhere = false)
    }

    private fun focus(key: String) {
        cursor.onFocusChanged(key, hasFocus = true) {}
        cursor.onTargetFocused(key)
    }

    @Test
    fun `an error row that comes above the same rows is counted`() {
        show("a", "b", rowsAbove = 0)
        show("a", "b", rowsAbove = 1)

        assertEquals(1, cursor.rows?.rowsAbove)
    }

    @Test
    fun `when several rows go at once the next one left takes the focus`() {
        show("a", "b", "c", "d", "e", "f")
        focus("c")
        show("d", "e", "f")
        assertEquals("d", cursor.target)
    }

    @Test
    fun `when all rows below go too the one before takes the focus`() {
        show("a", "b", "c", "d")
        focus("c")
        show("a", "b")
        assertEquals("b", cursor.target)
    }

    @Test
    fun `the focus stays on the first row while an opened folder is read`() {
        cursor.opening = folder
        show("m", complete = false)
        assertEquals("m", cursor.target)
        focus("m")

        show("a", "m", complete = false)
        assertEquals("a", cursor.target)
        focus("a")

        show("a", "m", complete = true)
        show("Alarms", "a", "m", complete = true)
        assertNull(cursor.target)
    }

    @Test
    fun `the focus stays where the user moved it while an opened folder is read`() {
        cursor.opening = folder
        show("m", "n", complete = false)
        focus("m")
        focus("n")

        show("a", "m", "n", complete = true)

        assertNull(cursor.target)
    }
}
