// The ExifInterface of Android 8 and 9 does all that is needed here, without another library.
@file:Suppress("ExifInterface")

package io.github.ctorres345.hemisphere.core.fs.preview

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import io.github.ctorres345.hemisphere.core.fs.FileFactsReader
import io.github.ctorres345.hemisphere.core.fs.ShareSource
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.fs.ownSourceOf
import io.github.ctorres345.hemisphere.core.model.FileFacts
import io.github.ctorres345.hemisphere.core.model.FileType
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.fileType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.time.Duration

/** [FileFactsReader] with Android's own readers, which throw almost anything for a broken file. */
internal class AndroidFileFactsReader(
    private val context: Context,
    private val volumes: VolumeRepository,
    private val ioDispatcher: CoroutineDispatcher,
) : FileFactsReader {
    override suspend fun read(file: LocatedEntry): FileFacts? {
        val type = file.entry.fileType
        if (type !in WITH_FACTS) return null
        return withContext(ioDispatcher) {
            volumes.awaitVolume(file.folder.volume)
            val provider = volumes.providerFor(file.folder.volume) as? FsResult.Ok
            val source = provider?.value?.ownSourceOf(file.path) as? FsResult.Ok
            source?.let { factsOf(it.value, type) }
        }
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // The sheet leaves them out, whatever is wrong.
    internal fun factsOf(
        source: ShareSource,
        type: FileType,
    ): FileFacts? =
        try {
            when (type) {
                FileType.Image -> pictureFacts(source)
                FileType.Video -> readVideo(context, source) { facts() }
                FileType.Apk -> appFacts(source)
                else -> null
            }
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }

    private fun pictureFacts(source: ShareSource): FileFacts? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        source.open(context).use { BitmapFactory.decodeStream(it, null, options) }
        // The size of a HEIF picture is given upright.
        val turned = options.outMimeType !in HEIF && source.open(context).use { isTurned(it) }
        return when {
            options.outWidth <= 0 || options.outHeight <= 0 -> null
            turned -> FileFacts.Picture(width = options.outHeight, height = options.outWidth)
            else -> FileFacts.Picture(options.outWidth, options.outHeight)
        }
    }

    /** Android 8 and 9 throw for a kind of picture that cannot say how it was taken, such as a PNG. */
    @Suppress("SwallowedException")
    private fun isTurned(picture: InputStream): Boolean =
        try {
            ExifInterface(picture).liesOnItsSide()
        } catch (e: IOException) {
            false
        }

    private fun MediaMetadataRetriever.facts(): FileFacts? {
        val width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt()
        val height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt()
        val length = number(MediaMetadataRetriever.METADATA_KEY_DURATION)?.let(Duration::ofMillis)
        val turned = (number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) ?: 0) % HALF_TURN != 0L
        val facts = if (turned) FileFacts.Video(height, width, length) else FileFacts.Video(width, height, length)
        return facts.takeIf { (width != null && height != null) || length != null }
    }

    /** Android reads a package by its path only, as for its icon ([apkPreview]). */
    private fun appFacts(source: ShareSource): FileFacts? {
        val path = (source as? ShareSource.LocalFile)?.file?.path ?: return null
        val packages = context.packageManager
        return packages.getPackageArchiveInfo(path, 0)?.let { info ->
            val label = info.applicationInfo?.let { packages.labelOf(it, path) }?.trim()
            val name = if (label.isNullOrEmpty()) info.packageName else label
            FileFacts.App(name.take(MAX_NAME), info.versionName?.take(MAX_NAME))
        }
    }

    /** Not with `loadLabel`, which gives the name of the last APK it read with the same package name. */
    @Suppress("SwallowedException") // The name of the package says enough.
    private fun PackageManager.labelOf(
        app: ApplicationInfo,
        path: String,
    ): String? =
        try {
            app.sourceDir = path
            app.publicSourceDir = path
            if (app.labelRes == 0) {
                app.nonLocalizedLabel?.toString()
            } else {
                getResourcesForApplication(app).getString(app.labelRes)
            }
        } catch (e: PackageManager.NameNotFoundException) {
            null
        } catch (e: Resources.NotFoundException) {
            null
        }

    private companion object {
        val WITH_FACTS = setOf(FileType.Image, FileType.Video, FileType.Apk)
        const val HALF_TURN = 180L

        /** Of an app's name and its version: an APK can hold one of any length. */
        const val MAX_NAME = 100
    }
}
