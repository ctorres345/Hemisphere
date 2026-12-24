package io.github.ctorres345.hemisphere.feature.trash

import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.TrashItem
import io.github.ctorres345.hemisphere.core.model.Volume

/**
 * Everything the Trash screen shows. [groups] is null until Trash is read, so "Trash is empty" never flashes
 * first. [selection] holds the keys of the selected items' [places][TrashItem.place], and [selectionAnchor] is
 * where a long-press range starts. [confirm] is the danger dialog on screen, about [confirmItems].
 *
 * [settings] is null until the saved settings are read; the layout pin in them picks the bars, so
 * the screen draws neither bars nor items until then, and the bar never changes height.
 *
 * [message] is the one-off message to show in the snackbar, cleared by [TrashIntent.MessageShown].
 * [lastMessageId] only grows, so a message never has the id of one already shown.
 */
data class TrashUiState(
    val groups: List<TrashGroup>? = null,
    val selection: Set<EntryKey> = emptySet(),
    val selectionAnchor: EntryKey? = null,
    val confirm: TrashConfirm? = null,
    val settings: Settings? = null,
    val message: TrashMessage? = null,
    val lastMessageId: Int = 0,
) {
    /** Every item, in the order the screen lists them. */
    val items: List<TrashItem> by lazy { groups.orEmpty().flatMap { it.items } }

    val selectedItems: List<TrashItem> by lazy { if (selecting) items.filter { it.key in selection } else emptyList() }

    /** What the danger dialog deletes. An item that leaves Trash meanwhile leaves it, and a new one never joins. */
    val confirmItems: List<TrashItem> by lazy {
        when (confirm) {
            null -> emptyList()
            TrashConfirm.DeleteSelected -> selectedItems
            is TrashConfirm.EmptyTrash -> items.filter { it.key in confirm.listed }
        }
    }

    /** True while any item is selected: Back clears the selection. */
    val selecting: Boolean get() = selection.isNotEmpty()

    /** An item of unknown origin has nowhere to go back to, so it holds back a restore. */
    val canRestore: Boolean get() = selecting && selectedItems.none { it.origin == null }
}

/** One volume's items, last deleted first, under its [label]. */
data class TrashGroup(
    val label: String,
    val items: List<TrashItem>,
)

/** What the danger dialog asks about. */
sealed interface TrashConfirm {
    data object DeleteSelected : TrashConfirm

    /** Everything [listed] when the user asked. */
    data class EmptyTrash(
        val listed: Set<EntryKey>,
    ) : TrashConfirm
}

/** A one-off message. A new [id] each time, so a repeated one shows again for its full time. */
data class TrashMessage(
    val id: Int,
    val kind: Kind,
) {
    enum class Kind {
        /** A job that is not finished uses the items, so nothing was queued. */
        InUse,

        /** Emptying left the Trash of a volume a job is using. */
        SomeInUse,

        /** The job could not be saved. */
        NotSaved,
    }
}

/** What selects [TrashItem]: its own folder in Trash. */
val TrashItem.key: EntryKey get() = place.key

/** How many items, and the sum of the sizes known; [complete] is false when a size, such as a folder's, is not. */
data class TrashSummary(
    val count: Int,
    val bytes: Long,
    val complete: Boolean,
)

fun List<TrashItem>.summary() =
    TrashSummary(count = size, bytes = sumOf { it.size ?: 0L }, complete = all { it.size != null })

/** Everything the user can do on the Trash screen. */
sealed interface TrashIntent {
    /** A press on an item: it joins or leaves the selection. */
    data class Toggle(
        val item: TrashItem,
    ) : TrashIntent

    /** A long-press selects every item from the last one selected to this one. */
    data class LongPress(
        val item: TrashItem,
    ) : TrashIntent

    data object SelectAll : TrashIntent

    /** The close button, or Back while selecting. */
    data object ClearSelection : TrashIntent

    /** Puts the selected items back where they were. */
    data object Restore : TrashIntent

    /** Asks before deleting the selected items for good. */
    data object DeleteForever : TrashIntent

    /** Asks before emptying Trash. */
    data object EmptyTrash : TrashIntent

    /** Yes, in the danger dialog. */
    data object Confirm : TrashIntent

    data object Dismiss : TrashIntent

    /** The snackbar finished showing the message [id]. */
    data class MessageShown(
        val id: Int,
    ) : TrashIntent
}

/** Everything that can change [TrashUiState]. */
sealed interface TrashResult {
    /** What is in Trash now, last deleted first, and the mounted volumes, in the order Places lists them. */
    data class Listed(
        val items: List<TrashItem>,
        val volumes: List<Volume>,
    ) : TrashResult

    /** The saved settings changed, or were read for the first time. */
    data class SettingsLoaded(
        val settings: Settings,
    ) : TrashResult

    data class Toggled(
        val key: EntryKey,
    ) : TrashResult

    data class LongPressed(
        val key: EntryKey,
    ) : TrashResult

    data object SelectedAll : TrashResult

    data object SelectionCleared : TrashResult

    /** A job took the items with these [keys]. What the user selected since stays selected. */
    data class SelectionQueued(
        val keys: Set<EntryKey>,
    ) : TrashResult

    data object DeleteAsked : TrashResult

    data object EmptyAsked : TrashResult

    data object ConfirmClosed : TrashResult

    data class MessageRaised(
        val kind: TrashMessage.Kind,
    ) : TrashResult

    data class MessageCleared(
        val id: Int,
    ) : TrashResult
}
