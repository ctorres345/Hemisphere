package io.github.ctorres345.hemisphere.core.domain.trash

import io.github.ctorres345.hemisphere.core.testing.FakeTrashRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ObserveTrashUseCaseTest {
    @Test
    fun `it shows the repository's items as they change`() =
        runTest {
            val trash = FakeTrashRepository()
            val observe = ObserveTrashUseCase(trash)
            assertEquals(emptyList<Any>(), observe().first())

            val item = trashItem("sd", "aaaaaaaaaaa1", knownOrigin = false)
            trash.items.value = listOf(item)

            assertEquals(listOf(item), observe().first())
        }
}
