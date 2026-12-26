package io.github.ctorres345.hemisphere.core.fs.preview

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.core.net.toUri
import io.github.ctorres345.hemisphere.core.fs.ShareSource
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** The frame in the middle of a video, as many start with a black one. */
internal fun videoPreview(
    context: Context,
    source: ShareSource,
    sizePx: Int,
): Bitmap? =
    readVideo(context, source) {
        val middle = (number(MediaMetadataRetriever.METADATA_KEY_DURATION) ?: 0) / 2 * MICROS_PER_MILLI
        frame(middle, sizePx)?.filling(sizePx)
    }

/** What [read] finds in the video at [source]. */
internal fun <T> readVideo(
    context: Context,
    source: ShareSource,
    read: MediaMetadataRetriever.() -> T,
): T {
    val video = MediaMetadataRetriever()
    try {
        when (source) {
            // Open, as a path with a colon in it would be taken for an address.
            is ShareSource.LocalFile -> source.file.inputStream().use { video.setDataSource(it.fd) }

            is ShareSource.Document -> video.setDataSource(context, source.uri.toUri())
        }
        return video.read()
    } finally {
        video.release()
    }
}

private fun MediaMetadataRetriever.frame(
    timeMicros: Long,
    sizePx: Int,
): Bitmap? {
    val width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0
    val height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
    if (!isReadable(width, height, MAX_VIDEO_PIXELS)) return null
    val canScale = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1
    // The frame is made to fit in a box: one this big leaves its short side as long as the preview's.
    val box = ceil(sizePx.toDouble() * max(width, height) / min(width, height)).toInt()
    return if (canScale) getScaledFrameAtTime(timeMicros, NEAR, box, box) else getFrameAtTime(timeMicros, NEAR)
}

internal fun MediaMetadataRetriever.number(key: Int): Long? = extractMetadata(key)?.toLongOrNull()

/** A frame that can be read by itself, which is much faster than the exact one. */
private const val NEAR = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
private const val MICROS_PER_MILLI = 1_000L
