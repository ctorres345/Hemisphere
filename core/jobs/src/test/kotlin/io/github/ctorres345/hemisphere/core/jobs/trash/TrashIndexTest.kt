package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrashIndexTest {
    private var kit = TrashTestKit()

    @After
    fun tearDown() = kit.close()

    @Test
    fun `clearing the index and rescanning rebuilds the same rows`() = rebuildsTheSameRows()

    @Test
    fun `on an id-addressed volume that folds case the rescan rebuilds the same rows`() {
        kit.close()
        kit = TrashTestKit(caseInsensitive = true, idAddressed = true)
        rebuildsTheSameRows()
    }

    private fun rebuildsTheSameRows() =
        runBlocking<Unit> {
            val docs = kit.root.child("Docs")
            kit.folder(docs)
            kit.file(docs.child("a b.txt"))
            kit.file(kit.root.child("Ñ.jpg"))
            assertEquals(
                JobStatus.Done,
                kit.run(JobRequest(JobKind.Trash, listOf(docs.child("a b.txt"), kit.root.child("Ñ.jpg")))),
            )
            val index = kit.jobs.database.trash()
            val before =
                index
                    .onVolume(
                        kit.root.volume.value,
                    ).map { listOf(it.trashName, it.originalPath, it.deletedAt) }

            index.clear()
            kit.scan.onMount(kit.root.volume)

            assertEquals(2, before.size)
            assertEquals(
                before,
                index.onVolume(kit.root.volume.value).map { listOf(it.trashName, it.originalPath, it.deletedAt) },
            )
        }
}
