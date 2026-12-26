package io.github.ctorres345.hemisphere.feature.browser.selection

import io.github.ctorres345.hemisphere.core.model.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a row's menu offers. On Robolectric, as Android says which types it knows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RowActionsTest {
    @Test
    fun `extract is offered for every kind of archive there is a reader for`() {
        val names =
            listOf(
                "a.ZIP",
                "a.7z",
                "a.rar",
                "a.tar",
                "a.tar.gz",
                "a.tgz",
                "a.tar.bz2",
                "a.tar.xz",
                "a.gz",
                "a.bz2",
                "a.xz",
                "a.iso",
            )

        for (name in names) {
            assertTrue(name, SelectionAction.Extract in Entry(name, Entry.Kind.File).rowActions(found = false))
        }
        assertFalse(SelectionAction.Extract in Entry("a.chd", Entry.Kind.File).rowActions(found = false))
        assertFalse(SelectionAction.Extract in Entry("b.zip", Entry.Kind.Folder).rowActions(found = false))
    }

    @Test
    fun `a folder has none of the actions for files`() {
        val forFiles =
            setOf(
                SelectionAction.LookInside,
                SelectionAction.OpenWith,
                SelectionAction.OpenAs,
                SelectionAction.EditText,
                SelectionAction.Share,
                SelectionAction.Extract,
            )

        assertEquals(SelectionAction.entries - forFiles, Entry("Music", Entry.Kind.Folder).rowActions(found = true))
    }
}
