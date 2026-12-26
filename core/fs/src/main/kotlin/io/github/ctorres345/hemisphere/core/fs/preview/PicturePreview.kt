// The ExifInterface of Android 8 and 9 does all that is needed here, without another library.
@file:Suppress("ExifInterface")

package io.github.ctorres345.hemisphere.core.fs.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import io.github.ctorres345.hemisphere.core.fs.ShareSource
import java.io.IOException
import java.io.InputStream
import kotlin.math.ceil
import kotlin.math.min

/** The middle of a picture, upright, read at about [sizePx] and never in full. */
internal fun picturePreview(
    context: Context,
    source: ShareSource,
    sizePx: Int,
): Bitmap? =
    // ImageDecoder turns photos upright by itself, but not yet well on Android 9.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        decode(context, source, sizePx)
    } else {
        decodeBefore10(sizePx) { source.open(context) }
    }

/** The middle of this bitmap as a square of [sizePx], turned by [upright] first. */
internal fun Bitmap.filling(
    sizePx: Int,
    upright: Matrix = Matrix(),
): Bitmap {
    val scale = sizePx.toFloat() / min(width, height)
    val place =
        Matrix().apply {
            setTranslate(-width / 2f, -height / 2f)
            postConcat(upright)
            postScale(scale, scale)
            postTranslate(sizePx / 2f, sizePx / 2f)
        }
    val square = createBitmap(sizePx, sizePx)
    Canvas(square).drawBitmap(this, place, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    return square
}

internal fun ShareSource.open(context: Context): InputStream =
    when (this) {
        is ShareSource.LocalFile -> {
            file.inputStream()
        }

        is ShareSource.Document -> {
            context.contentResolver.openInputStream(uri.toUri())
                ?: throw IOException("no stream")
        }
    }

@RequiresApi(Build.VERSION_CODES.Q)
private fun decode(
    context: Context,
    source: ShareSource,
    sizePx: Int,
): Bitmap {
    val from =
        when (source) {
            is ShareSource.LocalFile -> ImageDecoder.createSource(source.file)
            is ShareSource.Document -> ImageDecoder.createSource(context.contentResolver, source.uri.toUri())
        }
    return ImageDecoder.decodeBitmap(from) { decoder, info, _ ->
        val (width, height) = info.size.run { width to height }
        if (!isReadable(
                width,
                height,
                info.mimeType,
            ) { source.open(context) }
        ) {
            throw IOException("too big for a preview")
        }
        val scale = sizePx.toDouble() / min(width, height)
        val scaledWidth = ceil(width * scale).toInt()
        val scaledHeight = ceil(height * scale).toInt()
        val left = (scaledWidth - sizePx) / 2
        val top = (scaledHeight - sizePx) / 2
        // Not in the graphics memory, from where it could not be written to the disk.
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSize(scaledWidth, scaledHeight)
        decoder.crop = Rect(left, top, left + sizePx, top + sizePx)
    }
}

private fun decodeBefore10(
    sizePx: Int,
    open: () -> InputStream,
): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, options) }
    if (!isReadable(options.outWidth, options.outHeight, options.outMimeType, open)) return null
    options.inJustDecodeBounds = false
    options.inSampleSize = sampleSize(options.outWidth, options.outHeight, sizePx)
    // A HEIF picture is turned upright as it is read.
    val upright = if (options.outMimeType in HEIF) Matrix() else open().use { ExifInterface(it).upright() }
    return open().use { BitmapFactory.decodeStream(it, null, options) }?.filling(sizePx, upright)
}

/** Whether a photo's sides change places as it is turned upright. */
internal fun ExifInterface.liesOnItsSide(): Boolean =
    getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) in
        setOf(
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE,
        )

/** What turns a photo upright that was taken with the camera held another way. */
private fun ExifInterface.upright(): Matrix {
    val orientation = getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    val degrees =
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> QUARTER_TURN
            ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 2 * QUARTER_TURN
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> -QUARTER_TURN
            else -> 0f
        }
    val mirrored =
        orientation in
            setOf(
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                ExifInterface.ORIENTATION_TRANSPOSE,
                ExifInterface.ORIENTATION_TRANSVERSE,
            )
    return Matrix().apply {
        setRotate(degrees)
        if (mirrored) postScale(-1f, 1f)
    }
}

internal val HEIF = setOf("image/heif", "image/heic")

private const val QUARTER_TURN = 90f
