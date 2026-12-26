package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root

/** A volume the app already has, as a SAF tree, for placing a new grant ([placeGrant]). */
internal data class KnownRoot(
    val volume: VolumeId,
    val tree: TreeRef,
    /** The app can read the volume now ([Volume.Access.Ready]). Only then does a grant inside it extend it. */
    val readable: Boolean,
    /** A removable volume (SD card, USB drive): only these can take a volume-root grant. */
    val removable: Boolean = false,
    /** A folder granted by hand: a grant inside it adds nothing, one around it replaces it. */
    val grantedFolder: Boolean = false,
)

/** Where a picked tree goes (architecture §3, "Volume-root grant" and "Overlapping volumes"). */
internal sealed interface GrantPlacement {
    /**
     * The tree is the root of this removable volume: it becomes the volume's grant, and replaces the
     * folders granted by hand inside it.
     */
    data class VolumeRoot(
        val volume: VolumeId,
        val replaces: List<VolumeId> = emptyList(),
    ) : GrantPlacement

    /**
     * The tree is inside a volume the app can read, or inside (or equal to) a readable folder granted
     * by hand. It extends that volume and adds none, so one set of files never has two volume ids.
     */
    data class Inside(
        val volume: VolumeId,
    ) : GrantPlacement

    /** The tree is a new volume of its own, and holds these folders granted by hand, which it replaces. */
    data class Own(
        val replaces: List<VolumeId> = emptyList(),
    ) : GrantPlacement
}

/**
 * Places [picked] among the [known] volumes. Only Android's storage provider has ids that show where a
 * folder lies (`uuid:path`), so for any other provider only the same tree counts as inside. A volume the
 * app cannot read (internal storage while all-files access is denied, a card that still needs a grant)
 * does not count as known: a folder picked in it becomes its own volume, so it can be browsed.
 */
internal fun placeGrant(
    picked: TreeRef,
    known: List<KnownRoot>,
): GrantPlacement =
    known
        .firstOrNull { it.removable && it.tree.storagePath.isEmpty() && sameTree(it.tree, picked) }
        ?.let { GrantPlacement.VolumeRoot(it.volume, foldersInside(picked, known)) }
        ?: known
            .firstOrNull { it.readable && it.grantedFolder && contains(it.tree, picked) }
            ?.let { GrantPlacement.Inside(it.volume) }
        ?: known
            .firstOrNull { it.readable && !it.grantedFolder && contains(it.tree, picked) }
            ?.let { GrantPlacement.Inside(it.volume) }
        ?: GrantPlacement.Own(foldersInside(picked, known))

/** The folders granted by hand that lie in [picked] (a revoked one included), which [picked] replaces. */
private fun foldersInside(
    picked: TreeRef,
    known: List<KnownRoot>,
): List<VolumeId> = known.filter { it.grantedFolder && contains(picked, it.tree) }.map { it.volume }

/** The SAF tree a [Volume]'s root stands for on Android's storage provider, or `null` when it has none. */
internal fun Volume.storageTree(): TreeRef? =
    when (kind) {
        Volume.Kind.Internal -> if (id == PrimaryVolume) TreeRef(EXTERNAL_STORAGE_AUTHORITY, "primary:") else null

        // A removable volume's id is its file-system UUID, which is also its storage-provider id. A saved
        // random id (no UUID) never matches a real tree, so such a card's root cannot be confirmed.
        Volume.Kind.SdCard, Volume.Kind.Usb -> TreeRef(EXTERNAL_STORAGE_AUTHORITY, "${id.value}:")

        Volume.Kind.GrantedFolder -> TreeRef.parse(id.value)
    }

private fun sameTree(
    a: TreeRef,
    b: TreeRef,
): Boolean = a.authority == b.authority && a.documentId.equals(b.documentId, ignoreCase = a.storageVolume != null)

/**
 * True when [inner] is [outer] or lies under it. Storage-provider ids are compared without case: FAT
 * and the emulated storage both fold case, and the UUID part is upper-case hex either way.
 */
internal fun contains(
    outer: TreeRef,
    inner: TreeRef,
): Boolean {
    val volume = outer.storageVolume
    val sameVolume =
        volume != null && inner.authority == outer.authority && volume.equals(inner.storageVolume, ignoreCase = true)
    val under = outer.storagePath.isEmpty() || inner.storagePath.startsWith("${outer.storagePath}/", ignoreCase = true)
    return sameTree(outer, inner) || (sameVolume && under)
}

/**
 * [path] as these volumes have it now, found by its names. A folder granted by hand is a volume of its own only until
 * the app can read the storage it is on: from then on its files are found there. Unchanged when no readable volume
 * has it.
 */
fun List<Volume>.locate(path: FsPath): FsPath =
    firstOrNull { it.id == path.volume }?.root()?.descend(path.segments)
        ?: TreeRef
            .parse(path.volume.value)
            ?.let { tree ->
                firstNotNullOfOrNull { it.pathOf(tree) }
            }?.descend(path.segments)
        ?: path

/** Where the folder [tree] grants is on this volume; null when it is not on it, or cannot be read there. */
private fun Volume.pathOf(tree: TreeRef): FsPath? =
    storageTree()?.takeIf { access.browsable && contains(it, tree) }?.let { own ->
        root().descend(
            tree.storagePath
                .drop(own.storagePath.length)
                .split('/')
                .filter { it.isNotEmpty() },
        )
    }

private fun FsPath.descend(names: List<String>): FsPath = names.fold(this) { path, name -> path.child(name) }
