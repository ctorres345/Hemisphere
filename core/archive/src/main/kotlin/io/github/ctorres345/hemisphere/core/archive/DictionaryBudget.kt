package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.model.FsError
import org.tukaani.xz.ArrayCache
import java.lang.ref.SoftReference

/**
 * Where XZ for Java gets the memory for its dictionaries. It asks for all of one whenever a part or run starts, however
 * short that is, so a small archive of many could take minutes only for that. This hands out the last one again when
 * the next has the same size, and fails with `TooMuchMemory` once new ones took more than [left] bytes in turn.
 */
internal class DictionaryBudget(
    private var left: Long = MAX_DICTIONARIES,
) : ArrayCache() {
    private var last: SoftReference<ByteArray>? = null
    val isSpent get() = left < 0

    override fun getByteArray(
        size: Int,
        fillWithZeros: Boolean,
    ): ByteArray {
        if (size <= SMALL) return super.getByteArray(size, fillWithZeros)
        val again = last?.get()?.takeIf { it.size == size }
        // Before a new one is made, so that there is never memory for two.
        last = null
        if (again == null) {
            left -= size
            if (isSpent) throw FsErrorException(FsError.TooMuchMemory)
        } else if (fillWithZeros) {
            again.fill(0)
        }
        return again ?: ByteArray(size)
    }

    override fun putArray(array: ByteArray) {
        if (array.size > SMALL) last = SoftReference(array)
    }

    /**
     * Runs [block] with this for all that XZ for Java is asked for on this thread. Commons Compress has no way to hand
     * it over for a 7z.
     */
    fun <T> within(block: () -> T): T {
        PerThread.budget.set(this)
        try {
            return block()
        } finally {
            PerThread.budget.remove()
        }
    }

    private companion object {
        /** XZ for Java also asks for a buffer of this size for each run. */
        const val SMALL = 64 * 1024
    }
}

/** What XZ for Java uses where nothing else was handed to it. */
private object PerThread : ArrayCache() {
    val budget = ThreadLocal<DictionaryBudget>()

    init {
        setDefaultCache(this)
    }

    override fun getByteArray(
        size: Int,
        fillWithZeros: Boolean,
    ): ByteArray = budget.get()?.getByteArray(size, fillWithZeros) ?: super.getByteArray(size, fillWithZeros)

    override fun putArray(array: ByteArray) {
        budget.get()?.putArray(array)
    }
}

/** A few seconds on a slow device. */
internal const val MAX_DICTIONARIES = 32L * 1024 * 1024 * 1024
