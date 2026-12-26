package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.fs.DefaultDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Where a text has what is looked for, upper or lower case alike, from its start. Matches never overlap. */
class FindInTextUseCase
    @Inject
    constructor(
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        suspend operator fun invoke(
            text: String,
            query: String,
        ): TextMatches =
            withContext(dispatcher) {
                val starts = ArrayList<Int>()
                val last = if (query.isEmpty()) -1 else text.length - query.length
                var more = false
                var at = 0
                while (at <= last && !more) {
                    if (at % CHECK_EVERY == 0) ensureActive()
                    val matches = text.regionMatches(at, query, 0, query.length, ignoreCase = true)
                    if (matches && starts.size == MAX_MATCHES) {
                        more = true
                    } else if (matches) {
                        starts += at
                    }
                    at += if (matches) query.length else 1
                }
                TextMatches(starts, more)
            }

        private companion object {
            const val MAX_MATCHES = 10_000

            /** A search that is no longer wanted ends within this many characters, or a few times that. */
            const val CHECK_EVERY = 1024
        }
    }

/** The [starts] of what was found, in order. With [more], there is more after the last one. */
data class TextMatches(
    val starts: List<Int> = emptyList(),
    val more: Boolean = false,
)
