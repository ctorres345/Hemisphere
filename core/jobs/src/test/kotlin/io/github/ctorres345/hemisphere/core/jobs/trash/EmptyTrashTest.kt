package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Empty Trash and delete-forever: only Trash items go, never anything else (HEM-51). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmptyTrashTest {
    private val kit = TrashTestKit()

    @After
    fun tearDown() = kit.close()

    private suspend fun items() = kit.repository.observe().first()

    @Test
    fun `emptying deletes every item the user saw, also one of unknown origin, and nothing newer`() =
        runBlocking<Unit> {
            kit.trashed("trashitem001", "Docs", "a.txt")
            kit.trashed("trashitem002", "x", "broken")
            kit.scan.onMount(kit.root.volume)
            val request = TrashRequests.empty(items())
            kit.trashed("trashitem003", "later.txt")
            kit.file(kit.root.child("a.txt"), "mine")

            assertEquals(JobStatus.Done, kit.run(request))

            kit.assertInTrash("trashitem003")
            assertEquals(emptyList<Any>(), items())
            assertEquals("mine", kit.text(kit.root.child("a.txt")))
        }

    @Test
    fun `deleting forever takes only the chosen items, and one already gone counts as deleted`() =
        runBlocking<Unit> {
            kit.trashed("trashitem001", "a.txt")
            kit.trashed("trashitem002", "b.txt")
            kit.trashed("trashitem003", "c.txt")
            kit.scan.onMount(kit.root.volume)
            val chosen = items().filter { it.name != "b.txt" }
            kit.memory.delete(kit.trash.idFolder("trashitem003"))

            assertEquals(JobStatus.Done, kit.run(TrashRequests.delete(chosen)))

            kit.assertInTrash("trashitem002")
            assertEquals(listOf("b.txt"), items().map { it.name })
            assertEquals(emptyList<Any>(), kit.lastJobRecords())
        }

    @Test
    fun `a path outside the Trash folder's items is refused and nothing is deleted`() =
        runBlocking<Unit> {
            kit.trashed("trashitem001", "a.txt")
            val lookalike = kit.root.child("files").child("trashitem001")
            kit.folder(lookalike.parent())
            kit.file(lookalike)
            val outside =
                listOf(
                    lookalike,
                    kit.root,
                    kit.trash.files,
                    kit.trash.info,
                    kit.trash.infoFile("trashitem001"),
                    kit.trash.idFolder("trashitem001").child("a.txt"),
                    kit.trash.files.child(".."),
                    kit.trash.files
                        .child("..")
                        .child("trashitem001"),
                )

            outside.forEach { path ->
                assertEquals("$path", JobStatus.Failed, kit.run(JobRequest(JobKind.DeleteFromTrash, listOf(path))))
            }

            assertEquals(emptyList<String>(), kit.provider.log.filter { it.startsWith("delete") })
            assertTrue(kit.exists(lookalike))
            assertTrue(kit.exists(kit.trash.idFolder("trashitem001").child("a.txt")))
        }

    @Test
    fun `nothing is deleted when the Trash folder or a folder of it is a link`() =
        runBlocking<Unit> {
            kit.trashed("trashitem001", "a.txt", deletedAt = TrashTestKit.NOW.minusDays(90))
            val request = JobRequest(JobKind.DeleteFromTrash, listOf(kit.trash.idFolder("trashitem001")))
            val retention =
                TrashRetention(kit.jobs.database, kit.support, kit.locks, { 30 }) { TrashTestKit.NOW }

            listOf(kit.trash.folder, kit.trash.files, kit.trash.info).forEach { link ->
                kit.provider.links.clear()
                kit.provider.links += link
                assertEquals("$link", JobStatus.Failed, kit.run(request))
                retention.onMount(kit.root.volume)
            }

            kit.assertInTrash("trashitem001")
        }

    @Test
    fun `cancelling after the files were deleted forgets the item, and one still there stays`() =
        runBlocking<Unit> {
            kit.trashed("trashitem001", "a.txt")
            kit.trashed("trashitem002", "b.txt")
            kit.scan.onMount(kit.root.volume)
            val request = TrashRequests.delete(items().sortedBy { it.name })
            kit.memory.delete(kit.trash.idFolder("trashitem001"))

            kit.deleteRunner.cancelled(request, JobCursor())
            kit.deleteRunner.cancelled(request, JobCursor(lastItem = "1"))

            kit.assertInTrash("trashitem002")
            assertEquals(listOf("b.txt"), items().map { it.name })
        }

    @Test
    fun `ids that are not ids are never turned into paths`() =
        runBlocking<Unit> {
            kit.trashed("trashitem001", "a.txt")
            val crafted =
                JobRequest(JobKind.DeleteFromTrash, listOf(kit.trash.folder), options = "..,../..,,a/b,TRASHITEM001")

            assertEquals(JobStatus.Done, kit.run(crafted))

            assertEquals(emptyList<String>(), kit.provider.log.filter { it.startsWith("delete") })
        }

    @Test
    fun `an item that cannot be deleted keeps its info file, and the others still go`() =
        runBlocking<Unit> {
            kit.trashed("trashitem001", "a.txt")
            kit.trashed("trashitem002", "b.txt")
            kit.scan.onMount(kit.root.volume)
            kit.memory.failNext(FsCall.Delete, FsError.AccessDenied)

            assertEquals(JobStatus.Done, kit.run(TrashRequests.empty(items().sortedBy { it.name })))

            kit.assertInTrash("trashitem001")
            assertEquals(listOf("a.txt"), items().map { it.name })
            assertEquals(listOf("Failure"), kit.lastJobRecords().map { it.type })
        }

    @Test
    fun `an item one job takes cannot be taken by another`() =
        runBlocking<Unit> {
            kit.trashed("trashitem001", "a.txt")
            kit.scan.onMount(kit.root.volume)
            kit.file(kit.root.child("a.txt"))
            kit.queue.enqueue(TrashRequests.restore(items())).id()

            assertEquals(EnqueueResult.InUse, kit.queue.enqueue(TrashRequests.delete(items())))
            assertEquals(EnqueueResult.InUse, kit.queue.enqueue(TrashRequests.empty(items())))
        }

    @Test
    fun `the items of a removed card are hidden until it is back`() =
        runBlocking<Unit> {
            kit.trashed("trashitem001", "a.txt")
            kit.scan.onMount(kit.root.volume)
            val volume =
                kit.volumes
                    .observeVolumes()
                    .first()
                    .single()

            kit.volumes.unmount(volume.id)
            assertEquals(emptyList<Any>(), items())

            kit.volumes.mount(volume, kit.provider)
            assertEquals(listOf(kit.root.child("a.txt")), items().map { it.origin })
        }

    @Test
    fun `at start the items wait for a card that is slow to answer`() =
        runBlocking<Unit> {
            val cardsKnown = kit.volumes.startWithoutCards()

            assertNull(withTimeoutOrNull(200) { items() })
            cardsKnown.complete(Unit)
            assertEquals(emptyList<Any>(), items())
        }
}
