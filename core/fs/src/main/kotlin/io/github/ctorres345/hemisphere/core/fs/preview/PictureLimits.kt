package io.github.ctorres345.hemisphere.core.fs.preview

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Whether a picture of [width] by [height] is read at all. Some formats need memory for every pixel however small the
 * result, and a very long strip still does after it is made small.
 */
internal fun isReadable(
    width: Int,
    height: Int,
    maxPixels: Long = MAX_PIXELS_AT_ONCE,
): Boolean =
    min(width, height) > 0 &&
        width.toLong() * height <= maxPixels &&
        max(width, height) / min(width, height) <= MAX_STRIP

/** As above for a picture of the type [mimeType] that [open] reads: photos are read a part at a time, so more fits. */
internal fun isReadable(
    width: Int,
    height: Int,
    mimeType: String?,
    open: () -> InputStream,
): Boolean =
    isReadable(width, height) ||
        when (mimeType) {
            "image/jpeg" -> isReadable(width, height, MAX_JPEG_PIXELS) && open().buffered().use(::isInOrder)
            in HEIF -> isReadable(width, height, MAX_HEIF_PIXELS)
            else -> false
        }

/**
 * Whether [jpeg] holds its picture from top to bottom, so that a part of it at a time can be read. One that holds a
 * coarse version first, or its colors after each other, takes memory for all of it. False when it ends too soon to
 * tell.
 */
internal fun isInOrder(jpeg: InputStream): Boolean =
    try {
        DataInputStream(jpeg).isInOrder()
    } catch (_: EOFException) {
        false
    }

private fun DataInputStream.isInOrder(): Boolean {
    var colors = -1
    while (true) {
        val marker = nextMarker()
        if (marker in WITHOUT_LENGTH) continue
        val left = readUnsignedShort() - Short.SIZE_BYTES
        when (marker) {
            in FRAMES_IN_ORDER -> {
                skipFully(COLORS_AT)
                colors = readUnsignedByte()
                skipFully(left - COLORS_AT - 1)
            }

            in OTHER_FRAMES -> {
                return false
            }

            START_OF_SCAN -> {
                return readUnsignedByte() == colors
            }

            else -> {
                skipFully(left)
            }
        }
    }
}

/** What follows the next 0xFF bytes, of which there can be several, after anything that is no marker. */
private fun DataInputStream.nextMarker(): Int {
    var byte = readUnsignedByte()
    while (byte != MARKER) byte = readUnsignedByte()
    while (byte == MARKER) byte = readUnsignedByte()
    return byte
}

private fun DataInputStream.skipFully(count: Int) {
    var left = count
    while (left > 0) {
        val skipped = skipBytes(left)
        if (skipped == 0) throw EOFException()
        left -= skipped
    }
}

/** Of how many pixels in a row one is read: the largest power of two that leaves enough for [sizePx]. */
internal fun sampleSize(
    width: Int,
    height: Int,
    sizePx: Int,
): Int = (min(width, height) / sizePx).coerceAtLeast(1).takeHighestOneBit()

/** A little more than a 108 megapixel photo. */
private const val MAX_JPEG_PIXELS = 128_000_000L

/** A 64 megapixel photo. Its decoder, in a process of Android's, holds all of it. */
private const val MAX_HEIF_PIXELS = 65_000_000L

/** An 8K video. */
internal const val MAX_VIDEO_PIXELS = 36_000_000L
private const val MAX_PIXELS_AT_ONCE = 32_000_000L

/** How many times longer than wide a picture may be, or wider than long. */
private const val MAX_STRIP = 32

// What a JPEG is made of: its frame header says how many colors it has, after three other fields.
private const val MARKER = 0xFF
private const val START_OF_SCAN = 0xDA
private const val COLORS_AT = 5
private val FRAMES_IN_ORDER = 0xC0..0xC1
private val OTHER_FRAMES = (0xC2..0xCF) - setOf(0xC4, 0xC8, 0xCC)
private val WITHOUT_LENGTH = setOf(0x00, 0x01) + (0xD0..0xD9)
