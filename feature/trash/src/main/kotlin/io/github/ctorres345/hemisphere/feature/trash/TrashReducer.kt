package io.github.ctorres345.hemisphere.feature.trash

import io.github.ctorres345.hemisphere.core.model.EntryKey

/** Pure: no I/O, no coroutines, no clock. A key that Trash does not list is ignored. */
fun reduce(
    state: TrashUiState,
    result: TrashResult,
): TrashUiState =
    when (result) {
        is TrashResult.Listed -> {
            state.listing(result)
        }

        is TrashResult.Toggled -> {
            state.toggling(result.key)
        }

        is TrashResult.LongPressed -> {
            state.selectingTo(result.key)
        }

        TrashResult.SelectedAll -> {
            state.copy(selection = state.items.mapTo(HashSet()) { it.key })
        }

        TrashResult.SelectionCleared -> {
            state.copy(selection = emptySet(), selectionAnchor = null).withLiveConfirm()
        }

        is TrashResult.ConfirmAsked -> {
            state.copy(confirm = result.confirm).withLiveConfirm()
        }

        TrashResult.ConfirmClosed -> {
            state.copy(confirm = null)
        }

        is TrashResult.MessageRaised -> {
            val id = state.lastMessageId + 1
            state.copy(message = TrashMessage(id, result.kind), lastMessageId = id)
        }

        is TrashResult.MessageCleared -> {
            if (state.message?.id == result.id) state.copy(message = null) else state
        }
    }

/** Groups the items by volume. Those of a volume that is not mounted are left out until it comes back. */
private fun TrashUiState.listing(result: TrashResult.Listed): TrashUiState {
    val byVolume = result.items.groupBy { it.place.volume }
    val groups = result.volumes.mapNotNull { volume -> byVolume[volume.id]?.let { TrashGroup(volume.label, it) } }
    val listing = copy(groups = groups)
    // Keeps what is still listed: `selectedItems` holds no other item.
    return listing
        .copy(selection = listing.selectedItems.mapTo(HashSet()) { it.key })
        .withoutStaleAnchor()
        .withLiveConfirm()
}

private fun TrashUiState.toggling(key: EntryKey): TrashUiState =
    when {
        items.none { it.key == key } -> this
        key in selection -> copy(selection = selection - key).withoutStaleAnchor()
        else -> copy(selection = selection + key, selectionAnchor = key)
    }

private fun TrashUiState.selectingTo(key: EntryKey): TrashUiState {
    val keys = items.map { it.key }
    val to = keys.indexOf(key)
    if (to < 0) return this
    val from = keys.indexOf(selectionAnchor).takeIf { it >= 0 } ?: to
    return copy(selection = selection + keys.subList(minOf(from, to), maxOf(from, to) + 1), selectionAnchor = key)
}

/** The anchor only names a selected item. */
private fun TrashUiState.withoutStaleAnchor() = if (selectionAnchor in selection) this else copy(selectionAnchor = null)

/** Closes the dialog once nothing is left of what it asks about. */
private fun TrashUiState.withLiveConfirm(): TrashUiState {
    val live =
        when (confirm) {
            TrashConfirm.DeleteSelected -> selecting
            TrashConfirm.EmptyTrash -> items.isNotEmpty()
            null -> true
        }
    return if (live) this else copy(confirm = null)
}
