package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** Where removable volumes come from: the system's list, the storage permission, the probe and the SDK level. */
internal class DeviceStorage(
    val source: VolumeSource,
    /** Re-probes each volume when it changes: Local on a card needs the storage permission too. */
    val storageAccess: StorageAccess,
    val probe: VolumeProbe,
    val sdkInt: Int,
    /** Told about writes on removable volumes served by path, so other apps see them. */
    val mediaScanner: MediaScanner = MediaScanner.None,
)

/**
 * The app's volumes ([base]: internal storage and the app's own folder) plus every removable volume
 * [DeviceStorage.source] reports (architecture §3, "Volume identity" and "Providers in the MVP").
 *
 * A removable volume's id is its file-system UUID. One without a UUID gets a saved id from
 * [volumeStore], matched by capacity ([idFor]). Its provider is picked on each mount from a
 * readable and writable probe of its root ([chooseProvider]); a volume that needs SAF is listed
 * with [Volume.Access.NeedsGrant] and its provider is `AccessDenied` until the SAF ticket.
 *
 * The list is kept hot in [scope], so [providerFor] answers for a card before anyone collects
 * [observeVolumes]; [awaitVolume] waits for the first list (a pane restored after process
 * death). A volume that goes away leaves the list, and [providerFor] turns `VolumeUnavailable`
 * for it; the caller moves a pane on it to [homeFolder].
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

    // `null` until the first list is resolved. A failure upstream (the system's volume list, the
    // listener) lists no removable volumes and starts over after a growing pause.
    private val resolved: StateFlow<List<Resolved>?> =
        combine(device.source.mounted(), device.storageAccess.state) { mounted, _ -> resolveAll(mounted) }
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

    private val removable: List<Resolved> get() = resolved.value.orEmpty()

    override suspend fun awaitVolume(volume: VolumeId) {
        if (base.providerFor(volume) == FsResult.Err(FsError.VolumeUnavailable)) resolved.first { it != null }
    }

    override fun homeFolder(): FsPath = base.homeFolder()

    override fun providerFor(volume: VolumeId): FsResult<FileSystemProvider> {
        val own = base.providerFor(volume)
        val found = removableFor(volume)
        return when {
            own != FsResult.Err(FsError.VolumeUnavailable) || found == null -> own
            found.provider != null -> FsResult.Ok(found.provider)
            else -> FsResult.Err(FsError.AccessDenied) // no provider yet: see Volume.Access.NeedsGrant
        }
    }

    override fun observeVolumes(): Flow<List<Volume>> =
        combine(base.observeVolumes(), resolved.filterNotNull()) { own, extra -> own + extra.map { it.volume } }
            .distinctUntilChanged()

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

    private suspend fun resolveAll(mounted: List<MountedVolume>): List<Resolved> {
        val live = mutableSetOf<ProviderKey>()
        val list = mutableListOf<Resolved>()
        val ids = mutableMapOf<String, VolumeId>()
        // Volumes already listed go first, so they keep their ids and win a repeated FAT serial.
        for (volume in mounted.sortedBy { it.path?.path !in lastIds }) {
            // A repeated FAT serial: the second card with one UUID is left out until the first goes.
            resolveOrSkip(volume, list.map { it.volume.id }.toSet(), live)
                ?.takeIf { r -> list.none { it.volume.id == r.volume.id } }
                ?.let { r ->
                    list += r
                    volume.path?.let { ids[it.path] = r.volume.id }
                }
        }
        lastIds = ids
        synchronized(providers) { providers.keys.retainAll(live) }
        return list
    }

    /** One volume the system or `volumes.db` fails on is left out, so the others are still listed. */
    private suspend fun resolveOrSkip(
        mounted: MountedVolume,
        taken: Set<VolumeId>,
        live: MutableSet<ProviderKey>,
    ): Resolved? =
        try {
            resolve(mounted, taken, live)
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
        val provider =
            when (choice) {
                ProviderChoice.Local -> localProvider(id, checkNotNull(root), live)

                // Placeholders until SafProvider (HEM-41) and LegacyRemovableProvider (HEM-42).
                ProviderChoice.LegacyRemovable, ProviderChoice.Saf -> null
            }
        val volume =
            Volume(
                id = id,
                label = mounted.label,
                kind = mounted.kind,
                limits = limitsForFileSystem(mounted.fileSystem),
                capabilities = provider?.capabilities ?: Capabilities.NONE,
                access = if (provider != null) Volume.Access.Ready else Volume.Access.NeedsGrant,
            )
        return Resolved(volume, provider)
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
        /** The `label` given to [VolumeStore] for every volume with no UUID: see [idFor]. */
        const val NO_UUID_KEY = "removable"
        const val RETRY_BASE_MS = 1_000L
        const val RETRY_MAX_SHIFT = 6 // at most about a minute between tries
    }
}
