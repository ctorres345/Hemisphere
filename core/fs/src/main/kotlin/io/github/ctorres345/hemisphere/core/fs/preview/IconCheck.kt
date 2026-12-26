package io.github.ctorres345.hemisphere.core.fs.preview

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.os.Build
import android.util.AttributeSet
import android.util.TypedValue
import org.xmlpull.v1.XmlPullParser

/**
 * Looks at what an icon is made of before Android reads all of that in full. Anyone can make an APK, and one with huge
 * pictures, or a great many, would take all the memory there is.
 */
internal class IconCheck(
    private val resources: Resources,
) {
    /** How many drawables it has, a shared one each time, as Android builds it: endless when one names itself. */
    private var parts = 0
    private var pixels = 0L

    /** Whether the drawable [id], with all that it names, stays within the limits. */
    fun isSmall(id: Int): Boolean {
        parts++
        val value = TypedValue().also { resources.getValue(id, it, true) }
        val file = value.string?.toString()
        return when {
            parts > MAX_PARTS -> false

            // A color, say.
            file == null -> true

            file.endsWith(".xml") -> namedIn(id).all(::isSmall)

            else -> hasRoomFor(id, value.density)
        }
    }

    private fun hasRoomFor(
        id: Int,
        density: Int,
    ): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resources.openRawResource(id).use { BitmapFactory.decodeStream(it, null, bounds) }
        // Not a picture, such as a font: nothing here draws it.
        if (bounds.outWidth <= 0) return true
        val scale = scaleOf(density)
        pixels += (bounds.outWidth * scale * bounds.outHeight * scale).toLong()
        return pixels <= MAX_PIXELS
    }

    /** Android 8 makes a picture as much larger as the screen is sharper than what the picture is for. */
    private fun scaleOf(density: Int): Double {
        val meant = if (density == TypedValue.DENSITY_DEFAULT) DEFAULT_DENSITY else density
        val scales = Build.VERSION.SDK_INT < Build.VERSION_CODES.P && meant != TypedValue.DENSITY_NONE
        return if (scales) maxOf(1.0, resources.displayMetrics.densityDpi.toDouble() / meant) else 1.0
    }

    /** The drawables that the XML file [id] names, such as the layers of an adaptive icon. */
    private fun namedIn(id: Int): List<Int> =
        resources.getXml(id).use { xml ->
            buildList {
                while (xml.next() != XmlPullParser.END_DOCUMENT) {
                    if (xml.eventType == XmlPullParser.START_TAG) addAll(xml.drawables())
                }
            }
        }

    private fun AttributeSet.drawables(): List<Int> {
        val values = resources.obtainAttributes(this, DRAWABLES)
        try {
            return DRAWABLES.indices.mapNotNull { index ->
                val id = values.getResourceId(index, 0)
                // No tool writes the path of a file here, but Android would read it.
                require(id != 0 || values.getType(index) != TypedValue.TYPE_STRING) { "a file by its path" }
                id.takeIf { it != 0 }
            }
        } finally {
            values.recycle()
        }
    }

    private companion object {
        /** The attributes through which a drawable has another, in the order that Android asks for. */
        val DRAWABLES = intArrayOf(android.R.attr.src, android.R.attr.drawable)

        /** An adaptive icon at the size of the sharpest screens has two pictures of 432 pixels wide. */
        const val MAX_PIXELS = 8_000_000L
        const val MAX_PARTS = 100
        const val DEFAULT_DENSITY = 160
    }
}
