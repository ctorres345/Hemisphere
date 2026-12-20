package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class TreeGrantsTest {
    private val card = VolumeId("1234-ABCD")
    private val store = TestVolumeStore()
    private val permissions = FakePermissions()
    private val volumes = FakeVolumeRepository(home = FsPath.root(AppHomeVolume))
    private val grants = StoreTreeGrants(volumes, store, permissions)

    private fun tree(id: String) =
        "content://$EXTERNAL_STORAGE_AUTHORITY/tree/" + id.replace(":", "%3A").replace("/", "%2F")

    private fun mountCard(access: Volume.Access) =
        volumes.mount(Volume(card, "SD card", Volume.Kind.SdCard, access = access), InMemoryProvider())

    @Test
    fun `the root of a card that needs a grant becomes its grant`() =
        runTest {
            mountCard(Volume.Access.NeedsGrant)

            assertEquals(GrantOutcome.VolumeRoot(card), grants.accept(tree("1234-ABCD:")))

            assertEquals(mapOf(card to TreeGrant(tree("1234-ABCD:"))), store.grants.value)
            assertEquals(setOf(tree("1234-ABCD:")), permissions.held)
        }

    @Test
    fun `the root of a card takes over a folder granted by hand inside it`() =
        runTest {
            mountCard(Volume.Access.NeedsGrant)
            val music = tree("1234-ABCD:Music")
            grants.accept(music)
            volumes.mount(Volume(VolumeId(music), "Music", Volume.Kind.GrantedFolder), InMemoryProvider())

            assertEquals(GrantOutcome.VolumeRoot(card), grants.accept(tree("1234-ABCD:")))

            assertEquals(mapOf(card to TreeGrant(tree("1234-ABCD:"))), store.grants.value)
            assertEquals(setOf(tree("1234-ABCD:")), permissions.held)
        }

    @Test
    fun `a subfolder of a card that needs a grant becomes a folder granted by hand`() =
        runTest {
            mountCard(Volume.Access.NeedsGrant)
            val uri = tree("1234-ABCD:Music")

            assertEquals(GrantOutcome.Added(VolumeId(uri)), grants.accept(uri))

            assertEquals(mapOf(VolumeId(uri) to TreeGrant(uri)), store.grants.value)
        }

    @Test
    fun `a subfolder of a read-only card adds no second volume for the same files`() =
        runTest {
            mountCard(Volume.Access.ReadOnly)
            val uri = tree("1234-ABCD:Music")

            assertEquals(GrantOutcome.Extended(card), grants.accept(uri))
        }

    @Test
    fun `the root of a read-only card becomes its grant`() =
        runTest {
            mountCard(Volume.Access.ReadOnly)

            assertEquals(GrantOutcome.VolumeRoot(card), grants.accept(tree("1234-ABCD:")))
        }

    @Test
    fun `a folder inside a readable card adds no volume and keeps the grant for writes`() =
        runTest {
            mountCard(Volume.Access.Ready)
            val uri = tree("1234-ABCD:Music")

            assertEquals(GrantOutcome.Extended(card), grants.accept(uri))
            assertEquals(mapOf(card to TreeGrant(uri)), store.grants.value)

            assertEquals(GrantOutcome.Extended(card), grants.accept(tree("1234-ABCD:Photos")))
            assertEquals(mapOf(card to TreeGrant(uri)), store.grants.value)
            assertEquals(setOf(uri), permissions.held)
        }

    @Test
    fun `a folder inside a granted folder is released, the granted folder kept`() =
        runTest {
            val music = tree("1234-ABCD:Music")
            grants.accept(music)
            volumes.mount(Volume(VolumeId(music), "Music", Volume.Kind.GrantedFolder), InMemoryProvider())

            assertEquals(GrantOutcome.Extended(VolumeId(music)), grants.accept(tree("1234-ABCD:Music/A")))
            // Picking the same folder again keeps its permission: a saved grant still uses it.
            assertEquals(GrantOutcome.Extended(VolumeId(music)), grants.accept(music))

            assertEquals(setOf(music), permissions.held)
            assertEquals(setOf(VolumeId(music)), store.grants.value.keys)
        }

    @Test
    fun `a parent folder replaces the granted folders inside it`() =
        runTest {
            val inner = tree("1234-ABCD:Music/A")
            grants.accept(inner)
            volumes.mount(Volume(VolumeId(inner), "A", Volume.Kind.GrantedFolder), InMemoryProvider())
            val outer = tree("1234-ABCD:Music")

            assertEquals(GrantOutcome.Added(VolumeId(outer)), grants.accept(outer))

            assertEquals(setOf(VolumeId(outer)), store.grants.value.keys)
            assertEquals(setOf(outer), permissions.held)
        }

    @Test
    fun `a URI that is not a tree, or a permission the system refuses, fails and saves nothing`() =
        runTest {
            assertEquals(GrantOutcome.Failed, grants.accept("content://x/document/1"))
            permissions.refuse = true
            assertEquals(GrantOutcome.Failed, grants.accept(tree("primary:Documents")))

            assertEquals(emptyMap<VolumeId, TreeGrant>(), store.grants.value)
        }

    private class FakePermissions : UriPermissions {
        val held = mutableSetOf<String>()
        var refuse = false

        override fun take(uri: String): Boolean = !refuse && held.add(uri).let { true }

        override fun release(uri: String) {
            held -= uri
        }

        override fun persisted(): Set<String> = held.toSet()
    }
}
