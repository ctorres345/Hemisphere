package io.github.ctorres345.hemisphere.core.fs.preview

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.createBitmap
import io.github.ctorres345.hemisphere.core.fs.ShareSource

/**
 * The icon of the app in an APK. Android reads a package by its path only, so one on a card that is read through SAF
 * has none; nor has a bundle of several (`.apks`, `.xapk`).
 */
internal fun apkPreview(
    context: Context,
    source: ShareSource,
    sizePx: Int,
): Bitmap? {
    val file = (source as? ShareSource.LocalFile)?.file
    val icon = file?.let { context.packageManager.iconIn(it.path) } ?: return null
    return createBitmap(sizePx, sizePx).also { icon.fill(Canvas(it), sizePx) }
}

/** Not with `loadIcon`, which gives the icon of the last APK it read with the same package name. */
private fun PackageManager.iconIn(path: String): Drawable? {
    val app = getPackageArchiveInfo(path, 0)?.applicationInfo ?: return null
    app.sourceDir = path
    app.publicSourceDir = path
    val resources = getResourcesForApplication(app)
    // Without an icon of its own Android would give its default one, which says less than the type's.
    val canShow = app.icon != 0 && IconCheck(resources).isSmall(app.icon)
    return if (canShow) resources.getDrawable(app.icon, null) else null
}

private fun Drawable.fill(
    canvas: Canvas,
    sizePx: Int,
) {
    if (this is AdaptiveIconDrawable) {
        // Its layers reach past what a launcher shows. Drawn without its mask they fill the square.
        val past = (sizePx * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
        val place = Rect(-past, -past, sizePx + past, sizePx + past)
        listOfNotNull(background, foreground).forEach { it.drawIn(canvas, place) }
    } else {
        drawIn(canvas, Rect(0, 0, sizePx, sizePx))
    }
}

private fun Drawable.drawIn(
    canvas: Canvas,
    place: Rect,
) {
    bounds = place
    draw(canvas)
}
