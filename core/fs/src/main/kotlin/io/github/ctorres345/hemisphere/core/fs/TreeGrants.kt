package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A SAF tree the app wants the user to pick. `app` turns it into the system picker. */
sealed interface GrantRequest {
    /** "Pick a folder instead": any folder, which becomes a volume of its own or extends one. */
    data object PickFolder : GrantRequest

    /** The root of a removable [volume] that needs a grant (architecture §3, "Volume-root grant"). */
    data class VolumeRoot(
        val volume: VolumeId,
    ) : GrantRequest
}

/**
 * Where grant requests meet the picker. A use case calls [request]; `app` collects
 * [requests] while its Activity is started and launches the picker for each, one at a time.
 */
interface GrantRequests {
    val requests: Flow<GrantRequest>

    fun request(request: GrantRequest)
}

/** What [TreeGrants.accept] did with a picked tree. */
sealed interface GrantOutcome {
    /** The tree is that removable volume's root, now saved as its grant. */
    data class VolumeRoot(
        val volume: VolumeId,
    ) : GrantOutcome

    /** The tree became a folder granted by hand, a volume of its own. */
    data class Added(
        val volume: VolumeId,
    ) : GrantOutcome

    /** The tree lies in a volume the app already has, so no volume was added. */
    data class Extended(
        val volume: VolumeId,
    ) : GrantOutcome

    /** The tree is not a SAF tree, or the system would not keep the permission. */
    data object Failed : GrantOutcome
}

/** Takes the tree the user picked, keeps its permission and saves it where it belongs. */
interface TreeGrants {
    suspend fun accept(treeUri: String): GrantOutcome
}

/** The persisted URI permissions the app holds. Android: `ContentResolver`'s persistable grants. */
internal interface UriPermissions {
    /** Keeps read and write access to [uri] across reboots. False when the system refuses. */
    fun take(uri: String): Boolean

    fun release(uri: String)

    /** The URIs the app still holds read and write access to. */
    fun persisted(): Set<String>
}

internal class ChannelGrantRequests : GrantRequests {
    private val channel = Channel<GrantRequest>(Channel.BUFFERED)

    override val requests: Flow<GrantRequest> = channel.receiveAsFlow()

    override fun request(request: GrantRequest) {
        channel.trySend(request)
    }
}

/**
 * [TreeGrants] by the rules in [placeGrant]. One accept at a time, so two picks never race on the
 * saved grants. A permission is released only when no saved grant still uses its URI.
 */
internal class StoreTreeGrants(
    private val volumes: VolumeRepository,
    private val store: VolumeStore,
    private val permissions: UriPermissions,
) : TreeGrants {
    private val lock = Mutex()

    // Not cancellable: the permission is taken first, so a caller cancelled half-way (an Activity
    // recreated on rotation) would leave a held permission that no volume uses.
    override suspend fun accept(treeUri: String): GrantOutcome =
        withContext(NonCancellable) { lock.withLock { place(treeUri) } }

    private suspend fun place(treeUri: String): GrantOutcome =
        run {
            val picked = TreeRef.parse(treeUri)
            if (picked == null || !permissions.take(treeUri)) return@run GrantOutcome.Failed
            val grant = TreeGrant(treeUri)
            val known = known()
            when (val placement = placeGrant(picked, known)) {
                is GrantPlacement.VolumeRoot -> {
                    val old = store.grantFor(placement.volume)
                    store.saveGrant(placement.volume, grant)
                    old?.let { releaseIfUnused(it) }
                    removeFolders(placement.replaces)
                    GrantOutcome.VolumeRoot(placement.volume)
                }

                is GrantPlacement.Inside -> {
                    // A readable volume keeps the grant for writes that need SAF (HEM-42) if it has none.
                    val folder = known.any { it.volume == placement.volume && it.grantedFolder }
                    if (!folder && store.grantFor(placement.volume) == null) store.saveGrant(placement.volume, grant)
                    releaseIfUnused(grant)
                    GrantOutcome.Extended(placement.volume)
                }

                is GrantPlacement.Own -> {
                    val id = VolumeId(treeUri)
                    store.saveGrant(id, grant)
                    removeFolders(placement.replaces.filter { it != id })
                    GrantOutcome.Added(id)
                }
            }
        }

    private suspend fun removeFolders(folders: List<VolumeId>) =
        folders.forEach { folder ->
            val old = store.grantFor(folder)
            store.removeGrant(folder)
            old?.let { releaseIfUnused(it) }
        }

    private suspend fun known(): List<KnownRoot> =
        volumes.observeVolumes().first().mapNotNull { volume ->
            volume.storageTree()?.let { tree ->
                KnownRoot(
                    volume = volume.id,
                    tree = tree,
                    readable = volume.access == Volume.Access.Ready,
                    removable = volume.kind == Volume.Kind.SdCard || volume.kind == Volume.Kind.Usb,
                    grantedFolder = volume.kind == Volume.Kind.GrantedFolder,
                )
            }
        }

    private suspend fun releaseIfUnused(grant: TreeGrant) {
        if (store
                .observeGrants()
                .first()
                .values
                .none { it == grant }
        ) {
            permissions.release(grant.uri)
        }
    }
}
