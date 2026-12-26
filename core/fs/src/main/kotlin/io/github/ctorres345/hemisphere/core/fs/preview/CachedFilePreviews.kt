package io.github.ctorres345.hemisphere.core.fs.preview

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.LruCache
import io.github.ctorres345.hemisphere.core.fs.ShareSource
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.fs.ownSourceOf
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FileType
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.encode
import io.github.ctorres345.hemisphere.core.model.fileType
import io.github.ctorres345.hemisphere.core.platform.FilePreviews
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Instant

/** Makes one preview from the file at [ShareSource]. It blocks for as long as that takes. */
internal fun interface PreviewMaker {
    /** A square of [sizePx], or null when this file has none. */
    fun make(
        source: ShareSource,
        type: FileType,
        sizePx: Int,
    ): Bitmap?
}

/**
 * [FilePreviews] kept in memory and on [disk]. At most [AT_ONCE] are read at a time, so a folder of photos leaves the
 * storage free for the list itself. A caller that goes away while it waits its turn costs nothing; one whose file is
 * being read has it kept for the next time.
 */
internal class CachedFilePreviews(
    private val volumes: VolumeRepository,
    private val maker: PreviewMaker,
    private val disk: PreviewDiskCache,
    private val ioDispatcher: CoroutineDispatcher,
    memoryBytes: Int = (Runtime.getRuntime().maxMemory() / MEMORY_SHARE).coerceAtMost(MAX_MEMORY).toInt(),
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : FilePreviews {
    private val memory =
        object : LruCache<PreviewKey, Bitmap>(memoryBytes) {
            override fun sizeOf(
                key: PreviewKey,
                value: Bitmap,
            ): Int = value.allocationByteCount
        }

    /**
     * When files gave none, so that they are not read again each time their row comes back. After a while they are:
     * the storage or a decoder may only have been busy.
     */
    private val without = LruCache<PreviewKey, Long>(MAX_WITHOUT)
    private val turns = Semaphore(AT_ONCE)

    override fun ready(
        file: LocatedEntry,
        sizePx: Int,
    ): Bitmap? = if (file.entry.canHavePreview) memory[file.previewKey(sizePx)] else null

    override suspend fun load(
        file: LocatedEntry,
        sizePx: Int,
    ): Bitmap? {
        if (!file.entry.canHavePreview) return null
        val key = file.previewKey(sizePx)
        return turns.withPermit {
            // The other pane may have loaded it meanwhile.
            when {
                memory[key] != null -> memory[key]
                without[key].let { it != null && now() - it < TRY_AGAIN_MS } -> null
                else -> withContext(ioDispatcher) { read(file, key) }?.also { memory.put(key, it) }
            }
        }
    }

    private suspend fun read(
        file: LocatedEntry,
        key: PreviewKey,
    ): Bitmap? {
        disk[key]?.let { return it }
        val provider = volumes.providerFor(file.folder.volume) as? FsResult.Ok
        val source = provider?.value?.ownSourceOf(file.path) as? FsResult.Ok
        return source?.let { make(file, it.value, key) }
    }

    private fun make(
        file: LocatedEntry,
        source: ShareSource,
        key: PreviewKey,
    ): Bitmap? {
        val preview = maker.make(source, file.entry.fileType, key.sizePx)
        if (preview == null) without.put(key, now()) else disk[key] = preview
        return preview
    }

    private companion object {
        /** Two, so that one slow video does not hold up every photo. */
        const val AT_ONCE = 2

        /** The part of the app's memory that previews may take: one eighth, and no more than [MAX_MEMORY]. */
        const val MEMORY_SHARE = 8
        const val MAX_MEMORY = 48L * 1024 * 1024
        const val MAX_WITHOUT = 1_000
        const val TRY_AGAIN_MS = 30_000L
    }
}

/** What a preview was made from. A file that changed has another key, so its old preview is not found any more. */
internal data class PreviewKey(
    val file: EntryKey,
    val size: Long?,
    val modified: Instant?,
    val sizePx: Int,
) {
    override fun toString(): String = listOf(file.encode(), size, modified?.toEpochMilli(), sizePx).joinToString("|")
}

private fun LocatedEntry.previewKey(sizePx: Int) = PreviewKey(path.key, entry.size, entry.modified, sizePx)

private val Entry.canHavePreview: Boolean
    get() = size != 0L && fileType in setOf(FileType.Image, FileType.Video, FileType.Apk)
