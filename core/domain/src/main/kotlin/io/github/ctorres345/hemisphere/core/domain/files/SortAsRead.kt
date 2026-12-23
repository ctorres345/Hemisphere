package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.Listing

/**
 * Sorts each listing of a folder. While one reading streams and the order stays the same, the listing
 * only grows at its end, so the new tail joins the list sorted last time and TimSort merges the two
 * runs. A listing after a complete one is a new reading and is sorted whole.
 */
internal class SortAsRead {
    private var sort = FolderSort.DEFAULT
    private var order = sort.comparator()
    private var sorted = emptyList<Entry>()
    private var reading = false

    fun sorted(
        listing: Listing,
        next: FolderSort,
    ): Listing {
        val entries = listing.entries
        val sameSort = next == sort
        if (!sameSort) order = next.comparator()
        sorted =
            if (reading && sameSort && entries.size >= sorted.size) {
                (sorted + entries.subList(sorted.size, entries.size)).sortedWith(order)
            } else {
                entries.sortedWith(order)
            }
        sort = next
        reading = !listing.complete
        return listing.copy(entries = sorted, sort = next)
    }
}
