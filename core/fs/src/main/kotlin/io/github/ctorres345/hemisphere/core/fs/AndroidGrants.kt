package io.github.ctorres345.hemisphere.core.fs

import android.content.ContentResolver
import android.content.Intent
import androidx.core.net.toUri
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.CoroutineDispatcher

/** The SAF side of the volume list: which grants still hold, and a provider and a label for each. */
internal interface SafVolumes {
    /** The tree URIs the app still holds read and write access to. */
    fun persisted(): Set<String>

    /** A provider for [volume] over [grant], or `null` when the grant is not a SAF tree. */
    fun provider(
        volume: VolumeId,
        grant: TreeGrant,
        limits: VolumeLimits,
        onAccessDenied: () -> Unit,
    ): FileSystemProvider?

    /** The name to show for a folder granted by hand: the folder's own name. */
    fun label(grant: TreeGrant): String

    /** No SAF at all: every grant is gone. For tests that do not touch grants. */
    object None : SafVolumes {
        override fun persisted(): Set<String> = emptySet()

        override fun provider(
            volume: VolumeId,
            grant: TreeGrant,
            limits: VolumeLimits,
            onAccessDenied: () -> Unit,
        ): FileSystemProvider? = null

        override fun label(grant: TreeGrant): String = fallbackLabel(grant)
    }
}

/** The last folder name in the tree's id (`Music` for `primary:Download/Music`), or the whole id. */
internal fun fallbackLabel(grant: TreeGrant): String {
    val tree = TreeRef.parse(grant.uri) ?: return grant.uri
    val path = tree.storagePath.substringAfterLast('/')
    return path.ifEmpty { tree.documentId }
}

private const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

/** [UriPermissions] through the `ContentResolver`'s persistable grants. */
internal class AndroidUriPermissions(
    private val resolver: ContentResolver,
) : UriPermissions {
    override fun take(uri: String): Boolean =
        try {
            resolver.takePersistableUriPermission(uri.toUri(), READ_WRITE)
            true
        } catch (
            @Suppress("SwallowedException") e: SecurityException, // the picker did not offer a persistable grant
        ) {
            false
        }

    override fun release(uri: String) {
        try {
            resolver.releasePersistableUriPermission(uri.toUri(), READ_WRITE)
        } catch (
            @Suppress("SwallowedException") e: SecurityException, // already gone
        ) {
            Unit
        }
    }

    override fun persisted(): Set<String> =
        resolver.persistedUriPermissions
            .filter { it.isReadPermission && it.isWritePermission }
            .map { it.uri.toString() }
            .toSet()
}

/** [SafVolumes] on the device. */
internal class AndroidSafVolumes(
    private val resolver: ContentResolver,
    private val ioDispatcher: CoroutineDispatcher,
) : SafVolumes {
    private val permissions = AndroidUriPermissions(resolver)

    override fun persisted(): Set<String> = permissions.persisted()

    override fun provider(
        volume: VolumeId,
        grant: TreeGrant,
        limits: VolumeLimits,
        onAccessDenied: () -> Unit,
    ): FileSystemProvider? {
        val tree = TreeRef.parse(grant.uri) ?: return null
        return SafProvider(
            volume = volume,
            store = ResolverDocumentStore(resolver, grant.uri.toUri()),
            root = SafRoot(tree.documentId, pathIds = tree.authority == EXTERNAL_STORAGE_AUTHORITY),
            limits = limits,
            ioDispatcher = ioDispatcher,
            onAccessDenied = onAccessDenied,
        )
    }

    override fun label(grant: TreeGrant): String {
        val tree = TreeRef.parse(grant.uri) ?: return grant.uri
        // A revoked grant cannot be read: the name from the id is enough then.
        val name =
            runCatching {
                ResolverDocumentStore(resolver, grant.uri.toUri()).query(tree.documentId)?.name
            }.getOrNull()
        return name?.takeIf { it.isNotBlank() } ?: fallbackLabel(grant)
    }
}
