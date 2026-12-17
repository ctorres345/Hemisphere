package io.github.ctorres345.hemisphere.core.fs

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ctorres345.hemisphere.core.fs.testing.FileSystemProviderContract
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * The shared contract suite against [LegacyRemovableProvider] on the emulator's virtual SD card,
 * Android 8 to 10 only: reads by path, changes through a real volume-root grant. Each test gets a
 * fresh folder on the card as its volume root, deleted afterwards. Set-up:
 * `core/fs/src/androidTest/README.md`.
 */
@RunWith(AndroidJUnit4::class)
@Suppress("InjectDispatcher") // real file and provider I/O on its own threads
class LegacyRemovableProviderContractTest : FileSystemProviderContract() {
    private val volume = VolumeId("card")
    private val resolver get() = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
    private val store by lazy { ResolverDocumentStore(resolver, tree) }
    private val name = "hemisphere-test-${UUID.randomUUID()}"
    private val testRootId by lazy { store.create("$uuid:", DocumentStore.MIME_FOLDER, name) }
    private val paths by lazy { LocalProvider(mapOf(volume to File("/storage/$uuid/$name")), Dispatchers.IO) }

    override fun newProvider(): FileSystemProvider =
        LegacyRemovableProvider(
            paths,
            SafProvider(volume, store, SafRoot(testRootId, pathIds = true), VolumeLimits.EXFAT, Dispatchers.IO),
        )

    override fun newRoot(): FsPath = FsPath.root(volume, caseInsensitive = true)

    // Per test, not in @BeforeClass: a skipped class makes the instrumentation runner miscount the run.
    @Before
    fun onlyOnAndroid8To10() {
        assumeTrue("LegacyRemovableProvider is for Android 8 to 10", LEGACY)
    }

    @After
    fun deleteTestFolder() {
        if (!LEGACY) return
        runCatching { store.delete(testRootId) }
    }

    @Test
    fun capabilitiesAreMoveOnly() {
        assertEquals(Capabilities(move = true), provider.capabilities)
    }

    @Test
    fun noGrantIsReadOnly() =
        runTest {
            val path = write(root.child("a.txt"), "kept")
            val noGrant = LegacyRemovableProvider(paths, saf = null)

            assertError(FsError.ReadOnly, noGrant.openWrite(root.child("b.txt"), WriteMode.Create))
            assertError(FsError.ReadOnly, noGrant.delete(path))
            assertEquals("kept", noGrant.openRead(path).value().use { it.readBytes().decodeToString() })
            assertEquals(listOf("a.txt"), names(root))
        }

    companion object {
        private val LEGACY = Build.VERSION.SDK_INT < Build.VERSION_CODES.R
        private lateinit var tree: Uri
        private lateinit var uuid: String

        @JvmStatic
        @BeforeClass
        fun grantCard() {
            if (!LEGACY) return
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            )
            uuid = SafTestTree.cardUuid()
            tree = SafTestTree.cardVolumeRoot()
        }
    }
}
