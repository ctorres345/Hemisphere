package io.github.ctorres345.hemisphere.feature.browser.grid

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.ViewMode
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.EntryList
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a tile of the grid says and does, against the row of the same entry. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class GridTileTest : BrowserViewModelFixture() {
    @get:Rule
    val compose = createComposeRule()

    private val long = "A very long name of a holiday video that nobody would ever type by hand (part 2).mp4"
    private val entries = listOf(folder("Android"), folder("Music"), file("a.txt", size = 2_000), file(long, size = 5))
    private val intents = mutableListOf<PaneIntent>()

    private fun tab(
        view: ViewMode,
        entries: List<Entry> = this.entries,
    ) = TabState(
        backStack = listOf(home),
        listing = Listing(entries, complete = true, view = view),
        lock = FolderLock(lockedChildren = setOf("android")),
        counts = mapOf(home.child("Music").key to 24),
    )

    private fun show(tab: TabState) =
        compose.setContent { HemisphereTheme { EntryList(tab, onIntent = { intents += it }) } }

    private fun tile(name: String) = compose.onNode(hasText(name) and hasClickAction())

    /** All that TalkBack reads of the entry called [name], in order. */
    private fun read(name: String) =
        tile(name).fetchSemanticsNode().config.run {
            getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        }

    @Test
    fun `TalkBack reads a tile as it reads the row`() {
        val views = listOf(ViewMode.List, ViewMode.Grid)
        val shown = mutableStateOf(views.first())
        compose.setContent { HemisphereTheme { EntryList(tab(shown.value), onIntent = {}) } }

        val (row, tile) =
            views.map { view ->
                shown.value = view
                compose.waitForIdle()
                entries.map { read(it.name) }
            }

        assertEquals(row, tile)
        assertEquals(listOf("folder, private", "Android"), tile.first())
        assertEquals(listOf(long, "5 B"), tile.last())
    }

    @Test
    fun `a tap opens and a long press selects, in a private folder's tile too`() {
        show(tab(ViewMode.Grid))

        tile("a.txt").performClick()
        tile("Music").performTouchInput { longClick() }
        tile("Android").performClick()

        val asked = intents.filterNot { it is PaneIntent.FoldersShown }
        assertEquals("a.txt", (asked[0] as PaneIntent.OpenEntry).entry.name)
        assertEquals("Music", (asked[1] as PaneIntent.LongPress).entry.name)
        assertEquals("Android", (asked[2] as PaneIntent.OpenEntry).entry.name)
    }

    @Test
    fun `while selecting a tile says whether it is selected`() {
        val key = home.child("a.txt").key
        show(tab(ViewMode.Grid).copy(selection = setOf(key), selectionAnchor = key))

        tile("a.txt").assertIsSelected()
        tile("Music").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
    }

    @Test
    fun `tiles side by side are as high as each other and do not overlap`() {
        show(tab(ViewMode.Grid, entries.drop(1)))

        val bounds = listOf("Music", "a.txt", long).map { tile(it).getUnclippedBoundsInRoot() }

        assertEquals(1, bounds.map { it.top }.distinct().size)
        // The columns can differ by a pixel, and a tile is as high as it is wide.
        assertTrue(bounds.maxOf { it.bottom } - bounds.minOf { it.bottom } <= HemisphereSizes.border)
        bounds.zipWithNext { left, right -> assertTrue(left.right <= right.left) }
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-420dpi")
    fun `a name is cut for the width it has, also where the space around it is not whole pixels`() {
        var width = 0
        compose.setContent {
            HemisphereTheme {
                val window = LocalWindowInfo.current.containerSize.width
                width = with(LocalDensity.current) { nameWidthIn(window / columnsFor(window.toDp())) }
                EntryList(tab(ViewMode.Grid), onIntent = {})
            }
        }

        val inside = with(compose.density) { HemisphereSpacing.s.roundToPx() * 2 }
        assertTrue(width <= tile(long).fetchSemanticsNode().size.width - inside)
    }

    @Test
    fun `there are 3 to 6 columns by width, and 2 in a narrow pane`() {
        val tile = HemisphereSizes.gridTile

        assertEquals(listOf(2, 2, 2, 3, 6, 6), listOf(1f, 2f, 2.9f, 3f, 6.5f, 12f).map { columnsFor(tile * it) })
    }

    @Test
    fun `a long name loses its middle, so its ending stays, and no emoji is cut in two`() {
        assertEquals("short.txt", cutMiddle("short.txt") { true })
        assertEquals("abc\u2026.txt", cutMiddle("abcdefghij.txt") { it.length <= 8 })
        assertEquals("a\u2026b", cutMiddle("a\uD83D\uDE00\uD83D\uDE00b") { it.length <= 4 })
        assertEquals("\u2026", cutMiddle("abc") { false })
    }
}
