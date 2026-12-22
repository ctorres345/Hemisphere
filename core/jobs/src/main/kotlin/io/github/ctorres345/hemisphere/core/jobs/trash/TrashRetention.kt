package io.github.ctorres345.hemisphere.core.jobs.trash

import android.util.Log
import io.github.ctorres345.hemisphere.core.data.settings.SettingsRepository
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.MountTask
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.db.FINISHED
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.db.savedCursor
import io.github.ctorres345.hemisphere.core.jobs.db.savedRequest
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.VolumeId
import java.time.LocalDateTime
import javax.inject.Inject

/**
 * Deletes the Trash items that are older than the user's limit (architecture §5 "Retention"), when a volume
 * mounts and once a day while the app runs. It goes by the info files, not the index:
 *
 * - one deletion date in the future means that the clock is or was wrong, so no age can be trusted: the
 *   whole run is skipped;
 * - an info file or a setting that cannot be read stops the run too, and the scan tries again;
 * - an item an unfinished job claims is skipped, and so is one without a readable date or with one from
 *   before this app existed: a handheld whose clock was reset to 1970 wrote it.
 */
internal class TrashRetention(
    private val database: StateDatabase,
    private val support: TrashSupport,
    private val locks: VolumeLocks,
    private val keepDays: suspend () -> Int,
    private val now: () -> LocalDateTime,
) : MountTask {
    @Inject
    constructor(
        database: StateDatabase,
        support: TrashSupport,
        locks: VolumeLocks,
        settings: SettingsRepository,
    ) : this(database, support, locks, { settings.saved().trashRetentionDays }, LocalDateTime::now)

    override val isDaily: Boolean get() = true

    override suspend fun onMount(volume: VolumeId): Boolean {
        val trash = support.existingFor(volume) ?: return !support.mayHoldTrashLater(volume)
        val oldest = now().minusDays(keepDays().toLong())
        val dates = locks.withVolumes(setOf(volume)) { trash.deletionDates() }
        when {
            dates == null -> {}

            dates.values.any { it > now() } -> {
                Log.w(TAG, CLOCK_IS_OFF)
            }

            else -> {
                dates.filterValues { it >= APP_EPOCH && it < oldest }.keys.forEach { deleteUnclaimed(trash, it) }
            }
        }
        return dates != null
    }

    private suspend fun deleteUnclaimed(
        trash: TrashFolder,
        id: String,
    ) {
        val volume = trash.root.volume
        locks.withVolumes(setOf(volume)) {
            if (id !in database.claimedTrashIds(volume)) trash.deleteForever(id, database.trash())
        }
    }

    /** When each item with a readable date was deleted, by id; `null` when an info file could not be read. */
    private suspend fun TrashFolder.deletionDates(): Map<String, LocalDateTime>? {
        val dates = mutableMapOf<String, LocalDateTime>()
        val allRead =
            ids()?.all { id ->
                val file = provider.readInfo(infoFile(id))
                file?.deletedAt?.let { dates[id] = it }
                file != null
            }
        return dates.takeIf { allRead == true }
    }

    private companion object {
        val APP_EPOCH: LocalDateTime = LocalDateTime.of(2026, 1, 1, 0, 0)
        const val TAG = "HemisphereTrash"
        const val CLOCK_IS_OFF =
            "Old Trash items are kept: one has a deletion date in the future, so the clock may be wrong"
    }
}

/**
 * The items on [volume] that unfinished jobs are about: the one a Trash job or a Replace is putting there,
 * and those a restore, a delete or an Undo is taking out.
 */
internal suspend fun StateDatabase.claimedTrashIds(volume: VolumeId): Set<String> =
    jobs()
        .unfinished(FINISHED)
        .flatMap { row ->
            val cursor = row.savedCursor()
            val replacing = cursor.replacing?.takeIf { cursor.target?.volume == volume }
            val request =
                row.savedRequest()?.takeIf {
                    it.kind == JobKind.Restore || it.kind == JobKind.DeleteFromTrash
                }
            val taken = request?.let(TrashRequests::places).orEmpty().filter { it.volume == volume }
            taken.mapNotNull { it.trashId() } + listOfNotNull(cursor.trashingId(volume), replacing)
        }.toSet() + undo().claimedTrashIds()

/** The item on [volume] that this place of a Trash job is putting there. */
internal fun JobCursor.trashingId(volume: VolumeId): String? = tempPath?.takeIf { it.volume == volume }?.let(::idOf)
