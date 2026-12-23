package io.github.ctorres345.hemisphere.feature.browser.sort

import android.database.sqlite.SQLiteFullException
import io.github.ctorres345.hemisphere.core.data.user.FolderViewRepository
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.testing.FakeFolderViewRepository
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A sort that cannot be saved. Robolectric supplies Android's real database exceptions. */
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class SortWriteFailureTest : BrowserViewModelFixture() {
    override val folderViews: FolderViewRepository =
        object : FolderViewRepository by FakeFolderViewRepository() {
            override suspend fun setSort(
                folder: FsPath,
                sort: FolderSort,
            ) = throw SQLiteFullException("disk full")
        }

    @Test
    fun `a sort that cannot be saved keeps the order shown and does not crash`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a", size = 1), file("b", size = 2))
            val viewModel = viewModel()

            viewModel.send(PaneIntent.Sort(FolderSort(FolderSort.Field.Size, descending = true), from = home))

            assertEquals(FolderSort.DEFAULT, viewModel.tab.listing.sort)
            assertEquals(
                listOf("a", "b"),
                viewModel.tab.listing.entries
                    .map { it.name },
            )
        }
}
