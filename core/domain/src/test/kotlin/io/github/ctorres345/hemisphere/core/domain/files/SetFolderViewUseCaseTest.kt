package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.ViewMode
import io.github.ctorres345.hemisphere.core.testing.FakeFolderViewRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SetFolderViewUseCaseTest {
    private val views = FakeFolderViewRepository()
    private val home = FsPath.root(FakeVolumeRepository.TEST_VOLUME)

    @Test
    fun `saves the view for that folder only`() =
        runTest {
            SetFolderViewUseCase(views)(home, ViewMode.Grid)

            assertEquals(ViewMode.Grid, views.observeView(home).first())
            assertEquals(null, views.observeView(home.child("Music")).first())
        }
}
