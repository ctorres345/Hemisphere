package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.StorageAccessState
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.root
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** Where removable volumes come from: the system's list, the storage permission, the probe and the SDK level. */
internal class DeviceStorage(
    val source: VolumeSource,
    /** Re-probes each volume when it changes: on most devices Local on a card needs the storage permission too. */
    val storageAccess: StorageAccess,
    val probe: VolumeProbe,
    val sdkInt: Int,
    /** Told about writes on removable volumes served by path, so other apps see them. */
    val mediaScanner: MediaScanner = MediaScanner.None,
    /** SAF grants: which still hold, and a provider for each. */
    val saf: SafVolumes = SafVolumes.None,
)

/**
 * The app's volumes ([base]: internal storage and the app's own folder) plus every removable volume
 * [DeviceStorage.source] reports (architecture §3, "Volume identity" and "Providers in the MVP").
 *
 * A removable volume's id is its file-system UUID. One without a UUID gets a saved id from
 * [volumeStore], matched by capacity ([idFor]). Its provider is picked on each mount from a
 * readable and writable probe of its root ([chooseProvider]). A volume that needs SAF gets a
 * [SafProvider] when [volumeStore] holds a root grant for it that the system still honours; until
 * then it is listed with [Volume.Access.NeedsGrant] and its provider is `AccessDenied`. Each grant
 * saved under its own tree URI is a folder granted by hand ([Volume.Kind.GrantedFolder]), listed
 * after the removable volumes and `NeedsGrant` once its permission is gone. A provider that meets a
 * revoked grant asks for the list to be resolved again ([recheck]).
 *
 * The list is kept hot in [scope], so [providerFor] answers for a card before anyone collects
 * [observeVolumes]; [awaitVolume] waits for the first list (a pane restored after process
 * death), while [observeVolumes] lists [base] at once: the probe of a busy card can take seconds. A
 * volume that goes away leaves the list, and [providerFor] turns `VolumeUnavailable` for it; the
 * caller moves a pane on it to [homeFolder].
 */
internal class DeviceVolumeRepository(
    private val base: VolumeRepository,
    private val device: DeviceStorage,
    private val volumeStore: VolumeStore,
    private val ioDispatcher: CoroutineDispatcher,
    scope: CoroutineScope,
    /** Gets the removable volumes each time the list changes (empty after a failure upstream). */
    private val onChange: (List<Volume>) -> Unit = {},
) : VolumeRepository {
    private data class Resolved(
        val volume: Volume,
        val provider: FileSystemProvider?,
        /**
         * A folder granted by hand whose card is out or not ready yet: the grant holds, but nothing can be
         * read. Android may still find the folder for a moment after its card is out, so there can be a [provider].
         */
        val away: Boolean = false,
    )

    // One provider object per volume while it stays mounted at the same path, so watchers and
    // in-flight listings keep the object they started with.
    private data class ProviderKey(
        val volume: VolumeId,
        val root: String,
    )

    private val providers = mutableMapOf<ProviderKey, FileSystemProvider>()

    // The id each mounted root had in the last list. The system lists volumes in no fixed order, so
    // a volume that stays mounted keeps its id when an identical one (same capacity, or the same
    // FAT serial) joins. Only touched from the resolving flow, which runs one list at a time.
    private var lastIds = emptyMap<String, VolumeId>()

    // Failures in a row, so the pause before a retry starts short again after a good list.
    private var failures = 0

    // Bumped when a SAF provider meets a revoked grant, so the list checks the grants again.
    private val recheck = MutableStateFlow(0)

    // While true a card may be in that Android's storage provider does not know yet: see [mountedAndSettled].
    @Volatile
    private var settling = true

    // `null` until the first list is resolved. A failure upstream (the system's volume list, the
    // listener) lists no removable volumes and starts over after a growing pause.
    private val resolved: StateFlow<List<Resolved>?> =
        combine(
            mountedAndSettled(),
            device.storageAccess.state,
            volumeStore.observeGrants(),
            recheck,
        ) { mounted, _, grants, _ -> resolveAll(mounted, grants) }
            .onEach { failures = 0 }
            .retryWhen { cause, _ ->
                if (cause is CancellationException) return@retryWhen false
                emit(emptyList())
                delay(RETRY_BASE_MS shl failures.coerceAtMost(RETRY_MAX_SHIFT))
                failures++
                true
            }.distinctUntilChanged()
            .onEach { list -> onChange(list.map { it.volume }) }
            .flowOn(ioDispatcher)
            .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * The mounted volumes, and the same list again after each of [SETTLE_MS] while a granted folder cannot be
     * read: Android reports a card a moment before its storage provider knows it.
     */
    @OptIn(ExperimentalCoroutinesApi::class) // transformLatest
    private fun mountedAndSettled(): Flow<List<MountedVolume>> =
        device.source.mounted().transformLatest { mounted ->
            settling = true
            emit(mounted)
            for (pause in SETTLE_MS) {
                delay(pause)
                if (pause == SETTLE_MS.last()) settling = false
                if (removable.any { it.away }) emit(mounted)
            }
        }

    private val removable: List<Resolved> get() = resolved.value.orEmpty()

    override suspend fun awaitVolume(volume: VolumeId) {
        if (base.providerFor(volume) == FsResult.Err(FsError.VolumeUnavailable)) awaitRemovableVolumes()
    }

    override suspend fun awaitRemovableVolumes() {
        resolved.first { it != null }
    }

    /**
     * Internal storage once access is granted. Without it, the first folder the user picked that can be
     * read, on a volume of its own or in a card, so "Pick one folder instead" opens on that folder.
     */
    override fun homeFolder(): FsPath {
        if (device.storageAccess.state.value == StorageAccessState.Granted) return base.homeFolder()
        return removable
            .filter { it.provider != null }
            .map { it.volume }
            .sortedWith(compareBy({ it.kind != Volume.Kind.GrantedFolder }, { it.pickedFolder == null }))
            .firstOrNull()
            ?.let { it.pickedFolder ?: it.root() }
            ?: base.homeFolder()
    }

    override fun providerFor(volume: VolumeId): FsResult<FileSystemProvider> {
        val own = base.providerFor(volume)
        val found = removableFor(volume)
        return when {
            own != FsResult.Err(FsError.VolumeUnavailable) || found == null -> own
            found.provider != null -> FsResult.Ok(found.provider)
            found.away -> FsResult.Err(FsError.VolumeUnavailable)
            else -> FsResult.Err(FsError.AccessDenied) // no provider yet: see Volume.Access.NeedsGrant
        }
    }

    override fun observeVolumes(): Flow<List<Volume>> =
        combine(base.observeVolumes(), resolved, ::Pair)
            .distinctUntilChanged() // before the map: what [providerFor] says can change while the list stays the same
            .map { (own, extra) -> own + extra.orEmpty().map { it.volume } }

    override fun limitsFor(volume: VolumeId): FsResult<VolumeLimits> {
        val own = base.limitsFor(volume)
        val found = removableFor(volume)
        return if (own != FsResult.Err(FsError.VolumeUnavailable) ||
            found == null
        ) {
            own
        } else {
            FsResult.Ok(found.volume.limits)
        }
    }

    private fun removableFor(volume: VolumeId): Resolved? = removable.firstOrNull { it.volume.id == volume }

    private suspend fun resolveAll(
        mounted: List<MountedVolume>,
        grants: Map<VolumeId, TreeGrant>,
    ): List<Resolved> {
        val live = mutableSetOf<ProviderKey>()
        val list = mutableListOf<Resolved>()
        val ids = mutableMapOf<String, VolumeId>()
        val held = Grants(grants, safely { device.saf.persisted() }.orEmpty())
        // Volumes already listed go first, so they keep their ids and win a repeated FAT serial.
        for (volume in mounted.sortedBy { it.path?.path !in lastIds }) {
            // A repeated FAT serial: the second card with one UUID is left out until the first goes.
            resolveOrSkip(volume, list.map { it.volume.id }.toSet(), live, held)
                ?.takeIf { r -> list.none { it.volume.id == r.volume.id } }
                ?.let { r ->
                    list += r
                    volume.path?.let { ids[it.path] = r.volume.id }
                }
        }
        lastIds = ids
        val readable =
            (base.observeVolumes().first() + list.map { it.volume })
                .filter { it.access.browsable }
                .mapNotNull { it.storageTree() }
        val cards = mounted.mapNotNullTo(mutableSetOf()) { it.uuid }
        list += grantedFolders(held, list.map { it.volume.id }.toSet(), readable, live, cards)
        synchronized(providers) { providers.keys.retainAll(live) }
        return list
    }

    private class Grants(
        val saved: Map<VolumeId, TreeGrant>,
        val persisted: Set<String>,
    ) {
        fun live(volume: VolumeId): TreeGrant? = saved[volume]?.takeIf { it.uri in persisted }
    }

    /**
     * Every grant saved under its own tree URI: a folder granted by hand. One inside a volume the app
     * can now read (all-files access granted after the pick) is left out while it is, so one set of
     * files never has two volume ids; its grant stays for when that volume cannot be read again.
     */
    private fun grantedFolders(
        held: Grants,
        taken: Set<VolumeId>,
        readable: List<TreeRef>,
        live: MutableSet<ProviderKey>,
        cards: Set<String>,
    ): List<Resolved> =
        held.saved
            .filter { (id, grant) -> id.value == grant.uri && id !in taken }
            .filterNot { (_, grant) ->
                TreeRef.parse(grant.uri)?.let { tree -> readable.any { contains(it, tree) } } ==
                    true
            }.mapNotNull { (id, grant) ->
                safely {
                    val name = device.saf.rootName(grant)
                    // Served only while its folder can be read, so the access screen comes back for a gone card.
                    val provider =
                        held.live(id)?.takeIf { name != null }?.let { safProvider(id, it, GRANTED_FOLDER_LIMITS, live) }
                    val away = held.live(id) != null && (grant.isOnCardOutOf(cards) || (provider == null && settling))
                    Resolved(
                        Volume(
                            id = id,
                            label = name ?: fallbackLabel(grant),
                            kind = Volume.Kind.GrantedFolder,
                            limits = GRANTED_FOLDER_LIMITS,
                            capabilities = provider?.capabilities ?: Capabilities.NONE,
                            access = if (provider != null) Volume.Access.Ready else Volume.Access.NeedsGrant,
                            away = away && provider == null,
                        ).let { if (provider != null) it.copy(pickedFolder = it.root()) else it },
                        provider,
                        away = away,
                    )
                }
            }

    /** Whether this grant is for a folder on a removable volume that is not one of [cards], by its UUID. */
    private fun TreeGrant.isOnCardOutOf(cards: Set<String>): Boolean {
        val volume = TreeRef.parse(uri)?.storageVolume ?: return false
        return (cards + BUILT_IN_VOLUMES).none { it.equals(volume, ignoreCase = true) }
    }

    private fun safProvider(
        id: VolumeId,
        grant: TreeGrant,
        limits: VolumeLimits,
        live: MutableSet<ProviderKey>,
    ): FileSystemProvider? {
        val key = ProviderKey(id, grant.uri)
        val made =
            synchronized(providers) {
                providers[key]
                    ?: device.saf
                        .provider(
                            id,
                            grant,
                            limits,
                        ) { recheck.update { it + 1 } }
                        ?.also { providers[key] = it }
            }
        if (made != null) live += key
        return made
    }

    /** [block]'s answer, or `null` when the system or a vendor provider throws. */
    private inline fun <T> safely(block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception, // vendor provider error
        ) {
            null
        }

    /** One volume the system or `volumes.db` fails on is left out, so the others are still listed. */
    private suspend fun resolveOrSkip(
        mounted: MountedVolume,
        taken: Set<VolumeId>,
        live: MutableSet<ProviderKey>,
        held: Grants,
    ): Resolved? =
        try {
            resolve(mounted, taken, live, held)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception, // vendor or Room error
        ) {
            null
        }

    private suspend fun resolve(
        mounted: MountedVolume,
        taken: Set<VolumeId>,
        live: MutableSet<ProviderKey>,
        held: Grants,
    ): Resolved {
        val id = idFor(mounted, taken)
        val root = mounted.path
        val choice =
            if (root == null) {
                ProviderChoice.Saf
            } else {
                val readable = device.probe.readable(root)
                chooseProvider(readable, readable && device.probe.writable(root), device.sdkInt)
            }
        val fileLimits = limitsForFileSystem(mounted.fileSystem)
        val limits = if (choice == ProviderChoice.Local) fileLimits else safLimits(fileLimits)
        var readOnly = false
        val provider: FileSystemProvider? =
            when (choice) {
                ProviderChoice.Local -> {
                    localProvider(id, checkNotNull(root), live)
                }

                ProviderChoice.LegacyRemovable -> {
                    val grant = rootGrant(held, id)
                    val saf = grant?.let { safProvider(id, it, limits, live) }
                    readOnly = saf == null
                    legacyProvider(id, checkNotNull(root), saf?.let { grant.uri to it }, live)
                }

                ProviderChoice.Saf -> {
                    rootGrant(held, id)?.let { safProvider(id, it, limits, live) }
                }
            }
        val volume =
            Volume(
                id = id,
                label = mounted.label,
                kind = mounted.kind,
                limits = limits,
                capabilities = provider?.capabilities ?: Capabilities.NONE,
                access =
                    when {
                        provider == null -> Volume.Access.NeedsGrant
                        readOnly -> Volume.Access.ReadOnly
                        else -> Volume.Access.Ready
                    },
                matchedByCapacity = mounted.uuid.isNullOrBlank(),
            )
        return Resolved(volume.copy(pickedFolder = provider?.pickedFolder(volume, held.saved[id])), provider)
    }

    /** The folder of [volume] that [grant] is for, or the root when that folder is gone. */
    private suspend fun FileSystemProvider.pickedFolder(
        volume: Volume,
        grant: TreeGrant?,
    ): FsPath? {
        val tree = grant?.let { TreeRef.parse(it.uri) } ?: return null
        val names = tree.storagePath.split('/').filter { it.isNotEmpty() }
        val folder = names.fold(volume.root()) { path, name -> path.child(name) }
        return if (stat(folder) is FsResult.Ok) folder else volume.root()
    }

    private fun rootGrant(
        held: Grants,
        id: VolumeId,
    ): TreeGrant? = held.live(id)?.takeIf { isRootOf(it, id) }

    private fun legacyProvider(
        id: VolumeId,
        root: File,
        saf: Pair<String, FileSystemProvider>?,
        live: MutableSet<ProviderKey>,
    ): FileSystemProvider {
        val key = ProviderKey(id, "${root.path}|${saf?.first}")
        live += key
        return synchronized(providers) {
            providers.getOrPut(key) {
                LegacyRemovableProvider(
                    LocalProvider(mapOf(id to root), ioDispatcher, mediaScanner = device.mediaScanner),
                    saf?.second,
                )
            }
        }
    }

    private fun localProvider(
        id: VolumeId,
        root: File,
        live: MutableSet<ProviderKey>,
    ): FileSystemProvider {
        val key = ProviderKey(id, root.path)
        live += key
        return synchronized(providers) {
            providers.getOrPut(
                key,
            ) { LocalProvider(mapOf(id to root), ioDispatcher, mediaScanner = device.mediaScanner) }
        }
    }

    /**
     * The UUID when there is one. Without it, a saved id matched by capacity alone: the label and
     * the kind come from the system's description, which it translates for a volume with no
     * file-system label, so they change with the device language. A volume still mounted keeps the
     * id it had in the last list ([lastIds]). Saved ids that match are handed
     * out in order to the volumes mounted together ([taken] holds those already given), so two
     * identical drives get two ids; a new id is saved only when none is left. This picks among
     * matches instead of asking the user, so a resumed job still checks that its files look as
     * recorded (architecture §3), and asking which card this is belongs to the job and Places tickets.
     */
    private suspend fun idFor(
        mounted: MountedVolume,
        taken: Set<VolumeId>,
    ): VolumeId {
        val known =
            mounted.uuid?.takeIf { it.isNotBlank() }?.let(::VolumeId)
                ?: lastIds[mounted.path?.path]?.takeIf { it !in taken }
        if (known != null) return known
        val candidates =
            when (val match = volumeStore.findOrCreateRemovableId(NO_UUID_KEY, mounted.capacityBytes)) {
                is RemovableMatch.One -> listOf(match.id)
                is RemovableMatch.Ambiguous -> match.candidates.sortedBy { it.value }
                RemovableMatch.None -> emptyList()
            }
        return candidates.firstOrNull { it !in taken }
            ?: volumeStore.createRemovableId(NO_UUID_KEY, mounted.capacityBytes)
    }

    private companion object {
        /**
         * Android's storage provider makes every name FAT-safe whatever the file system, swapping the
         * characters FAT refuses, and folds case on FAT and on emulated storage. So SAF volumes take
         * the FAT name rules; a FAT32 card keeps its 4 GiB cap.
         */
        val GRANTED_FOLDER_LIMITS = VolumeLimits.EXFAT

        fun safLimits(fileLimits: VolumeLimits): VolumeLimits =
            if (fileLimits == VolumeLimits.FAT32) fileLimits else VolumeLimits.EXFAT

        /** A grant saved for a removable volume serves it only when it is that volume's whole root. */
        fun isRootOf(
            grant: TreeGrant,
            id: VolumeId,
        ): Boolean = TreeRef.parse(grant.uri)?.documentId.equals("${id.value}:", ignoreCase = true)

        /** The `label` given to [VolumeStore] for every volume with no UUID: see [idFor]. */
        const val NO_UUID_KEY = "removable"
        val SETTLE_MS = listOf(1_000L, 3_000L)

        /** What Android's storage provider calls internal storage, and the Documents folder on it. */
        val BUILT_IN_VOLUMES = setOf("primary", "home")
        const val RETRY_BASE_MS = 1_000L
        const val RETRY_MAX_SHIFT = 6 // at most about a minute between tries
    }
}
