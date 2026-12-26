package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.fs.testing.FileSystemProviderContract
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shared contract suite against [LegacyRemovableProvider] when its path view and its SAF side
 * see the same files, plus the rules of its own: no grant is read-only, and a change waits until
 * both sides agree on the entry.
 */
class LegacyRemovableProviderTest : FileSystemProviderContract() {
    private val files = InMemoryProvider()

    override fun newProvider(): FileSystemProvider = LegacyRemovableProvider(files, files)

    override fun newRoot(): FsPath = FsPath.root(VolumeId("card"))

    @Test
    fun `without a grant every change is ReadOnly and reads still work`() =
        runTest {
            val path = write(root.child("a.txt"), "kept")
            val noGrant = LegacyRemovableProvider(files, saf = null)

            assertEquals(Capabilities(randomAccess = true), noGrant.capabilities)
            assertError(FsError.ReadOnly, noGrant.openWrite(path, WriteMode.Overwrite))
            assertError(FsError.ReadOnly, noGrant.openWrite(root.child("b.txt"), WriteMode.Create))
            assertError(FsError.ReadOnly, noGrant.createDirectory(root.child("d")))
            assertError(FsError.ReadOnly, noGrant.rename(path, "c.txt"))
            assertError(FsError.ReadOnly, noGrant.move(path, root.child("c.txt")))
            assertError(FsError.ReadOnly, noGrant.replace(path, path))
            assertError(FsError.ReadOnly, noGrant.delete(path))
            assertEquals("kept", noGrant.openRead(path).value().use { it.readBytes().decodeToString() })
            assertEquals(listOf("a.txt"), names(root))
        }

    @Test
    fun `a SAF side that sees another file at the path changes nothing`() =
        runTest {
            val path = write(root.child("a.txt"), "by path")
            val other = InMemoryProvider()
            other.openWrite(path, WriteMode.Create).value().use { it.write("a longer file elsewhere".toByteArray()) }
            val split = LegacyRemovableProvider(files, other)

            assertIo(split.delete(path))
            assertIo(split.rename(path, "b.txt"))
            assertIo(split.move(path, root.child("b.txt")))
            assertIo(split.replace(path, path))
            assertIo(split.openWrite(path, WriteMode.Overwrite))
            assertEquals(
                "a longer file elsewhere",
                other.openRead(path).value().use { it.readBytes().decodeToString() },
            )
            assertEquals("by path", read(path))
        }

    @Test
    fun `an entry only one side sees is not changed, one neither sees is NotFound`() =
        runTest {
            val path = write(root.child("a.txt"), "by path")
            val split = LegacyRemovableProvider(files, InMemoryProvider())

            assertIo(split.delete(path))
            assertError(FsError.NotFound, split.delete(root.child("missing")))
            assertEquals("by path", read(path))
        }

    @Test
    fun `an overwrite of a missing file creates it through SAF`() =
        runTest {
            write(root.child("new.txt"), "made", WriteMode.Overwrite)

            assertEquals("made", read(root.child("new.txt")))
        }

    @Test
    fun `a link is seen by path, where it is followed`() =
        runTest {
            val linked =
                object : FileSystemProvider by files {
                    override suspend fun isLink(path: FsPath) = path == root.child("link")
                }

            assertTrue(LegacyRemovableProvider(linked, InMemoryProvider()).isLink(root.child("link")))
        }

    private fun assertIo(result: FsResult<*>) {
        assertTrue("expected Io, got $result", result is FsResult.Err && result.error is FsError.Io)
    }
}
