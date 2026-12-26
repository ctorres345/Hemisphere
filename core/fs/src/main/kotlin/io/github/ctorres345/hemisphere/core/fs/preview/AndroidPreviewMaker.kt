package io.github.ctorres345.hemisphere.core.fs.preview

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import io.github.ctorres345.hemisphere.core.fs.ShareSource
import io.github.ctorres345.hemisphere.core.model.FileType
import java.io.IOException

/**
 * Previews made by Android's own readers. A file they cannot read has none: a broken one makes them throw almost
 * anything, and a huge one can take more memory than there is.
 */
internal class AndroidPreviewMaker(
    private val context: Context,
) : PreviewMaker {
    @Suppress("TooGenericExceptionCaught", "SwallowedException") // The icon stays, whatever is wrong with the file.
    override fun make(
        source: ShareSource,
        type: FileType,
        sizePx: Int,
    ): Bitmap? =
        try {
            when (type) {
                FileType.Image -> picturePreview(context, source, sizePx)
                FileType.Video -> videoPreview(context, source, sizePx)
                FileType.Apk -> apkPreview(context, source, sizePx)
                else -> null
            }
        } catch (e: IOException) {
            null
        } catch (e: PackageManager.NameNotFoundException) {
            null
        } catch (e: RuntimeException) {
            null
        } catch (e: VirtualMachineError) {
            // out of memory, or an icon that names itself
            null
        }
}
