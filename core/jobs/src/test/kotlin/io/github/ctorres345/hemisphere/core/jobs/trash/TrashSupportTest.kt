package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrashSupportTest {
    private val volumes = FakeVolumeRepository()
    private val support = TrashSupport(volumes)
    private val card = VolumeId("1234-ABCD")
    private val withMove = Capabilities(move = true)

    private fun mount(
        kind: Volume.Kind,
        provider: InMemoryProvider = InMemoryProvider(),
        capabilities: Capabilities = withMove,
        access: Volume.Access = Volume.Access.Ready,
    ): InMemoryProvider {
        volumes.mount(Volume(card, "SD card", kind, capabilities = capabilities, access = access), provider)
        return provider
    }

    @Test
    fun `a SAF volume-root grant has Trash, made on first ask with files, info and nomedia`() =
        runTest {
            val provider =
                mount(
                    Volume.Kind.SdCard,
                    InMemoryProvider(caseInsensitive = true),
                    Capabilities(move = true),
                )

            assertTrue(support.hasTrash(card))

            val trash = FsPath.root(card).child(".Trash-hemisphere")
            listOf(
                "files",
                "info",
                ".nomedia",
            ).forEach { assertTrue(it, provider.stat(trash.child(it)) is FsResult.Ok) }
            assertTrue(support.hasTrash(card))
        }

    @Test
    fun `a folder granted by hand has no Trash`() =
        runTest {
            val provider = mount(Volume.Kind.GrantedFolder)

            assertFalse(support.hasTrash(card))
            assertFalse(provider.stat(FsPath.root(card).child(".Trash-hemisphere")) is FsResult.Ok)
        }

    @Test
    fun `a provider without move has no Trash`() =
        runTest {
            val provider = InMemoryProvider().apply { capabilities = capabilities.copy(move = false) }
            mount(Volume.Kind.SdCard, provider, Capabilities())

            assertFalse(support.hasTrash(card))
        }

    @Test
    fun `a read-only card, or one that refuses the Trash folder, has no Trash`() =
        runTest {
            mount(Volume.Kind.SdCard, access = Volume.Access.ReadOnly)
            assertFalse(support.hasTrash(card))

            val refusing = WatchedProvider(InMemoryProvider()).apply { failCreateDirectory = true }
            volumes.mount(Volume(card, "SD card", Volume.Kind.SdCard, capabilities = withMove), refusing)
            assertEquals(false, support.hasTrash(card))
        }

    @Test
    fun `a card not writable yet is scanned again later, a folder granted by hand never`() =
        runTest {
            mount(Volume.Kind.SdCard, access = Volume.Access.NeedsGrant)
            assertTrue(support.mayHoldTrashLater(card))

            mount(Volume.Kind.GrantedFolder)
            assertFalse(support.mayHoldTrashLater(card))
        }
}
