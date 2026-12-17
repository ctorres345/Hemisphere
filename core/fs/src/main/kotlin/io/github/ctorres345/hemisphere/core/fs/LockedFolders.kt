package io.github.ctorres345.hemisphere.core.fs

import android.os.Build
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import java.util.Locale

/**
 * Folders Android keeps from every app (architecture §3, ADR 0002): on Android 11 (API 30) and up,
 * `Android/data` and `Android/obb` at a real storage root cannot be read, even with all-files access.
 * The browser shows them as locked instead of an empty list or an error.
 *
 * Names are compared ignoring case, because shared storage is case-insensitive. Whether the path's
 * volume starts at a real storage root comes from the volume's kind, never from the path text
 * ([isRealRoot]): internal storage and a removable volume are, also when a SAF volume-root grant
 * serves them; a folder granted by hand is not (unless its tree is a whole storage volume), so the
 * `Android/data` inside it lists normally.
 *
 * [sdkInt] is `Build.VERSION.SDK_INT` in the app ([FsModule]); tests pass the level they need.
 */
class LockedFolders(
    private val sdkInt: Int,
) {
    /**
     * True when [path] could be locked on some root: callers skip looking its volume up otherwise.
     * That is `Android` or one of its children on Android 11+.
     */
    fun mayLock(path: FsPath): Boolean =
        sdkInt >= API_R && path.segments.size in 1..LOCKED_DEPTH && fold(path.segments.first()) == ANDROID

    /** True when [path] is a locked folder on this Android version. [root] is its volume, null when unknown. */
    fun isLocked(
        path: FsPath,
        root: Volume?,
    ): Boolean {
        val segments = path.segments
        return segments.size == LOCKED_DEPTH &&
            lockedChildren(segments.first(), root).contains(fold(segments.last()))
    }

    /**
     * The names (lower case) of the locked children of [dir], so a listing can mark those rows. Empty
     * for every folder but `Android` at a real storage root on Android 11+.
     */
    fun lockedChildren(
        dir: FsPath,
        root: Volume?,
    ): Set<String> =
        if (dir.segments.size ==
            LOCKED_DEPTH - 1
        ) {
            lockedChildren(dir.segments.first(), root)
        } else {
            emptySet()
        }

    private fun lockedChildren(
        parentName: String,
        root: Volume?,
    ): Set<String> =
        if (sdkInt >= API_R && isRealRoot(root) && fold(parentName) == ANDROID) LOCKED_NAMES else emptySet()

    companion object {
        /** Android 11, the first version that blocks `Android/data` and `Android/obb`. */
        const val API_R = Build.VERSION_CODES.R

        private const val LOCKED_DEPTH = 2
        private const val ANDROID = "android"
        private val LOCKED_NAMES = setOf("data", "obb")

        /** Lower-cases a name the way [lockedChildren] reports it. */
        fun fold(name: String): String = name.lowercase(Locale.ROOT)

        /**
         * Whether [volume] starts at a storage root where Android blocks `Android/data`: internal
         * storage, an SD card or a USB drive. Not the app's own folder ([AppHomeVolume]), and not a
         * folder granted by hand, unless its tree is a whole storage volume (a card without a UUID,
         * or one picked while it was not mounted, is saved that way). An unknown volume (null) counts
         * as a root, so a real root is never listed by mistake; it is not mounted then anyway.
         */
        fun isRealRoot(volume: Volume?): Boolean =
            when {
                volume == null -> {
                    true
                }

                volume.id == AppHomeVolume -> {
                    false
                }

                volume.kind == Volume.Kind.GrantedFolder -> {
                    volume.storageTree()?.let { it.storageVolume != null && it.storagePath.isEmpty() } == true
                }

                else -> {
                    true
                }
            }
    }
}
