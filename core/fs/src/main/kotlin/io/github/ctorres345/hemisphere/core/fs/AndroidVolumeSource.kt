package io.github.ctorres345.hemisphere.core.fs

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import io.github.ctorres345.hemisphere.core.model.Volume
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import java.io.File
import java.util.concurrent.Executor

/**
 * Removable volumes from `StorageManager`. Listens with `StorageVolumeCallback` on Android 11+ and
 * the `ACTION_MEDIA_*` broadcasts below that, and lists the volumes again on each event.
 */
internal class AndroidVolumeSource(
    private val context: Context,
    private val mountTable: () -> List<String> = ::readMountTable,
) : VolumeSource {
    private val storage = context.getSystemService(StorageManager::class.java)

    override fun mounted(): Flow<List<MountedVolume>> =
        changes()
            .conflate()
            .map { list() }

    /** Emits once on collect, then once per mount-state change. */
    private fun changes(): Flow<Unit> =
        callbackFlow {
            val stop =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    listenWithCallback { trySend(Unit) }
                } else {
                    listenWithBroadcasts { trySend(Unit) }
                }
            trySend(Unit) // after registering, so a mount between the first list and the listener is not lost
            awaitClose(stop)
        }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun listenWithCallback(onEvent: () -> Unit): () -> Unit {
        val callback =
            object : StorageManager.StorageVolumeCallback() {
                override fun onStateChanged(volume: StorageVolume) = onEvent()
            }
        val direct = Executor { it.run() }
        storage.registerStorageVolumeCallback(direct, callback)
        return { storage.unregisterStorageVolumeCallback(callback) }
    }

    private fun listenWithBroadcasts(onEvent: () -> Unit): () -> Unit {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) = onEvent()
            }
        val filter =
            IntentFilter().apply {
                mediaActions.forEach(::addAction)
                addDataScheme("file")
            }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        return { context.unregisterReceiver(receiver) }
    }

    private fun list(): List<MountedVolume> {
        val mounts = parseMountTable(mountTable())
        val legacyRoots = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) emptyMap() else legacyRoots()
        return storage.storageVolumes
            .filter { !it.isPrimary && it.isRemovable && it.state in mountedStates }
            .map { volume ->
                val path = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) volume.directory else legacyRoots[volume]
                val label = volume.getDescription(context).orEmpty()
                MountedVolume(
                    uuid = volume.uuid,
                    label = label,
                    kind = kindOf(label),
                    path = path,
                    fileSystem = fileSystemFor(mounts, path, volume.uuid),
                    capacityBytes = path?.totalSpace ?: 0L,
                )
            }
    }

    /**
     * Below Android 11 `StorageVolume` has no public path getter. Each volume's app-specific folder
     * is `<root>/Android/data/<package>/files`, so the root is four levels up from it.
     */
    private fun legacyRoots(): Map<StorageVolume, File> =
        context
            .getExternalFilesDirs(null)
            .filterNotNull()
            .mapNotNull { dir ->
                val root =
                    dir.parentFile
                        ?.parentFile
                        ?.parentFile
                        ?.parentFile
                storage.getStorageVolume(dir)?.let { volume -> root?.let { volume to it } }
            }.toMap()

    /**
     * SD card unless the system says USB. `StorageVolume` has no kind; its description ("SanDisk USB
     * drive") is the only hint, and "USB" stays as it is in most languages. A wrong guess changes
     * only the icon in Places.
     */
    private fun kindOf(description: String): Volume.Kind =
        if (description.contains("USB")) Volume.Kind.Usb else Volume.Kind.SdCard

    private companion object {
        val mountedStates = setOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY)

        val mediaActions =
            listOf(
                Intent.ACTION_MEDIA_MOUNTED,
                Intent.ACTION_MEDIA_UNMOUNTED,
                Intent.ACTION_MEDIA_REMOVED,
                Intent.ACTION_MEDIA_BAD_REMOVAL,
                Intent.ACTION_MEDIA_EJECT,
            )
    }
}

private fun readMountTable(): List<String> =
    runCatching {
        File("/proc/self/mounts").readLines()
    }.getOrDefault(emptyList())

/** One mount: where it is and its file-system type (`/proc/mounts` columns 2 and 3). */
internal data class MountEntry(
    val mountPoint: String,
    val type: String,
)

internal fun parseMountTable(lines: List<String>): List<MountEntry> =
    lines.mapNotNull { line ->
        val parts = line.trim().split(whitespace)
        if (parts.size >= MIN_MOUNT_COLUMNS) MountEntry(unescapeMountPath(parts[1]), parts[2]) else null
    }

/**
 * The file-system type of the volume at [path], or `null` when the table does not say. On Android
 * 11+ `/storage/<uuid>` is a FUSE view of `/mnt/media_rw/<uuid>`, so FUSE and sdcardfs mounts are
 * skipped and the backing mount is looked up by UUID. Anything not found is unknown, which gets no
 * FAT preset.
 */
internal fun fileSystemFor(
    mounts: List<MountEntry>,
    path: File?,
    uuid: String?,
): String? {
    val candidates =
        listOfNotNull(
            uuid?.let { "/mnt/media_rw/$it" },
            path?.path,
            uuid?.let { "/storage/$it" },
        )
    return candidates.firstNotNullOfOrNull { point ->
        mounts.lastOrNull { it.mountPoint == point && it.type !in viewFileSystems }?.type
    }
}

private val viewFileSystems = setOf("fuse", "sdcardfs", "esdfs")

/** `/proc/mounts` writes a space as `\040`, a tab as `\011`, and so on. */
private fun unescapeMountPath(raw: String): String =
    octalEscape.replace(raw) {
        it.groupValues[1]
            .toInt(OCTAL)
            .toChar()
            .toString()
    }

private val whitespace = Regex("\\s+")
private val octalEscape = Regex("\\\\([0-7]{3})")
private const val MIN_MOUNT_COLUMNS = 3
private const val OCTAL = 8
