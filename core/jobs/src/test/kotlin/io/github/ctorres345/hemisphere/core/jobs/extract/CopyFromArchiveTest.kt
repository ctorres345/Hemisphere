package io.github.ctorres345.hemisphere.core.jobs.extract

import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.archiveOpener
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.root
import io.github.ctorres345.hemisphere.core.jobs.failure
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.insideArchive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/** Copying files out of an archive that is looked into (HEM-134). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CopyFromArchiveTest {
    private val kit = CopyTestKit()
    private val card = InMemoryProvider()
    private val cardRoot = FsPath.root(VolumeId("card"))
    private val onCard = Volume(cardRoot.volume, "SD card", Volume.Kind.SdCard, VolumeLimits.NONE)
    private val archive = cardRoot.child("game.zip")
    private val inside = archive.insideArchive()
    private val large = Random(1).nextBytes(400)

    @After
    fun tearDown() = kit.close()

    private val files = arrayOf("dir/a" to large, "dir/sub/b" to byteArrayOf(2), "c" to byteArrayOf(3))

    private suspend fun putZip(vararg more: Pair<String, ByteArray>) {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((path, bytes) in files + more) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
            }
        }
        card.putFile(archive, out.toByteArray())
        kit.volumes.mount(onCard, card)
    }

    private fun copy(vararg roots: FsPath) = JobRequest(JobKind.Copy, roots.toList(), root)

    @Test
    fun `a folder and a file come out, and nothing else`() =
        runBlocking {
            putZip()

            val (_, status) = kit.copyAndWait(copy(inside.child("dir"), inside.child("c")))

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("c", "dir"), kit.names(root))
            assertEquals(listOf("a", "sub"), kit.names(root.child("dir")))
            assertArrayEquals(large, kit.memory.bytesOf(root.child("dir").child("a")))
            assertArrayEquals(byteArrayOf(2), kit.memory.bytesOf(root.child("dir").child("sub").child("b")))
        }

    @Test
    fun `a pulled card pauses the job, which goes on when it is back`() =
        runBlocking {
            putZip()
            var pulled = false
            kit.provider.beforeFlush = {
                if (!pulled) {
                    pulled = true
                    kit.volumes.unmount(onCard.id)
                }
            }
            val id = kit.enqueue(copy(inside.child("dir")))
            kit.awaitStatus(id, JobStatus.Paused)

            kit.volumes.mount(onCard, card)
            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertArrayEquals(large, kit.memory.bytesOf(root.child("dir").child("a")))
            assertEquals(listOf("dir"), kit.names(root))
        }

    @Test
    fun `an archive that is copied from cannot be changed, but copied from again`() =
        runBlocking {
            putZip()
            kit.volumes.unmount(onCard.id)
            kit.awaitStatus(kit.enqueue(copy(inside.child("dir"))), JobStatus.Paused)

            assertTrue(kit.queue.enqueue(copy(inside.child("c"))) is EnqueueResult.Accepted)
            for (kind in listOf(JobKind.Rename, JobKind.Delete)) {
                val request = JobRequest(kind, listOf(archive), newName = "x".takeIf { kind == JobKind.Rename })
                assertEquals(EnqueueResult.InUse, kit.queue.enqueue(request))
            }
        }

    @Test
    fun `an archive that is gone fails the job`() =
        runBlocking {
            putZip()
            card.delete(archive)

            assertEquals(JobStatus.Failed, kit.copyAndWait(copy(inside.child("c"))).second)
            assertEquals(emptyList<String>(), kit.names(root))
        }

    @Test
    fun `files come out of a packed tar, which can only be read from the start`() =
        runBlocking {
            val tar = cardRoot.child("game.tar.gz")
            card.putFile(tar, tarGzipOf(*files))
            kit.volumes.mount(onCard, card)

            // The last file is chosen first.
            val status = kit.copyAndWait(copy(tar.insideArchive().child("c"), tar.insideArchive().child("dir"))).second

            assertEquals(JobStatus.Done, status)
            assertArrayEquals(byteArrayOf(3), kit.memory.bytesOf(root.child("c")))
            assertArrayEquals(large, kit.memory.bytesOf(root.child("dir").child("a")))
            assertArrayEquals(byteArrayOf(2), kit.memory.bytesOf(root.child("dir").child("sub").child("b")))
        }

    @Test
    fun `what was left out of a copied folder is told, and nothing of the others`() =
        runBlocking {
            putZip("dir/../evil" to byteArrayOf(4), "other/../evil" to byteArrayOf(5))

            val status = kit.copyAndWait(copy(inside.child("dir"))).second

            assertEquals(JobStatus.Done, status)
            assertEquals(1 to FsError.Unsafe, kit.state().run { itemsFailed to failure })
            assertEquals(listOf("dir"), kit.names(root))
        }

    @Test
    fun `an archive that the count asks for first can be read when the count is over`() =
        runBlocking {
            val tar = cardRoot.child("game.tar.gz")
            card.putFile(tar, tarGzipOf(*files))
            kit.volumes.mount(onCard, card)
            val inside = tar.insideArchive()
            val written = suspend { FsResult.Err(FsError.NotFound) }
            val sources =
                SourceArchives(kit.volumes, archiveOpener(), listOf(inside), currentCoroutineContext().job, written)
            launch { sources.providerFor(inside) }.join()

            val provider = (sources.providerFor(inside) as FsResult.Ok).value
            val file = (provider.openRead(inside.child("dir").child("a")) as FsResult.Ok).value

            assertArrayEquals(large, file.use { it.readBytes() })
            sources.close()
        }
}
