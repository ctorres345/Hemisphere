package io.github.ctorres345.hemisphere.feature.browser.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.platform.FilePreviews

/** A drawn landscape for every picture, video and app but those called "broken", ready at once. */
internal object SamplePreviews : FilePreviews {
    override fun ready(
        file: LocatedEntry,
        sizePx: Int,
    ): Bitmap? =
        when {
            "broken" in file.entry.name -> null
            file.entry.name.endsWith(".jpg") -> landscape(sizePx, DAY, HILL)
            file.entry.name.endsWith(".mp4") -> landscape(sizePx, DUSK, SEA)
            file.entry.name.endsWith(".apk") -> landscape(sizePx, MINT, Color.WHITE)
            else -> null
        }

    override suspend fun load(
        file: LocatedEntry,
        sizePx: Int,
    ): Bitmap? = ready(file, sizePx)

    private fun landscape(
        sizePx: Int,
        sky: Int,
        ground: Int,
    ): Bitmap {
        val size = sizePx.toFloat()
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, size, sky, Color.WHITE, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, size, size, paint)
        paint.shader = null
        paint.color = SUN
        canvas.drawCircle(size * 0.7f, size * 0.3f, size * 0.14f, paint)
        paint.color = ground
        canvas.drawCircle(size * 0.3f, size * 1.2f, size * 0.6f, paint)
        return bitmap
    }

    private const val DAY = 0xFF3D8FD9.toInt()
    private const val HILL = 0xFF2E7D4F.toInt()
    private const val DUSK = 0xFF7A3E8E.toInt()
    private const val SEA = 0xFF1F3B63.toInt()
    private const val MINT = 0xFF2BA58B.toInt()
    private const val SUN = 0xFFFFD166.toInt()
}
