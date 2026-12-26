package io.github.ctorres345.hemisphere.core.platform

import android.graphics.Bitmap
import io.github.ctorres345.hemisphere.core.model.LocatedEntry

/**
 * Small pictures of files: a photo, one frame of a video, an APK's icon (architecture §3). Each is a square of
 * `sizePx`, filled and cut to its middle. One is made again when the file's size or date changes. Implemented in
 * `core:fs`.
 */
interface FilePreviews {
    /** The preview of [file] if it is in memory, at once; null when it must be [load]ed, or there is none. */
    fun ready(
        file: LocatedEntry,
        sizePx: Int,
    ): Bitmap?

    /** The preview of [file]. Null when it has none: another type, a broken file, or one too big to read. */
    suspend fun load(
        file: LocatedEntry,
        sizePx: Int,
    ): Bitmap?
}
