package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.key
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/**
 * One lazy-list key per entry, unique within the listing, as a String so it can be saved.
 *
 * An entry with a provider ref (a SAF document id) is keyed by it, so it keeps its key when later
 * batches land. Otherwise the key is the kind and name; an equal one gets a `#n` suffix in listing
 * order, because some providers return two entries with the same name.
 */
internal fun rowKeys(entries: List<Entry>): List<String> =
    entries.map { "entry:${it.kind}:" + (it.ref?.let { ref -> "ref:${ref.value}" } ?: "name:${it.name}") }.numbered()

/** As the other [rowKeys], for the rows this tab shows. That of a search result names its folder too. */
internal fun TabState.rowKeys(): List<String> =
    if (search == null) {
        rowKeys(listing.entries)
    } else {
        rows
            .map { (folder, entry) ->
                val name = entry.ref?.value ?: (folder.segments + entry.name).joinToString("/")
                "found:${entry.kind}:${folder.volume.value}:$name"
            }.numbered()
    }

private fun List<String>.numbered(): List<String> {
    val used = HashSet<String>(size * 2)
    return map { base ->
        var key = base
        var n = 1
        while (!used.add(key)) key = "$base#${n++}"
        key
    }
}

/** Row keys start with `entry:` or `found:`, so this key can never collide with one. */
internal const val ERROR_ROW_KEY = "error-row"
