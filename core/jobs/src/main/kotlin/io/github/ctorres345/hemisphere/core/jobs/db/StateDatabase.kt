package io.github.ctorres345.hemisphere.core.jobs.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

// Paths are stored in their v1 text form (`FsPath.encode()`), never as keys (PathCodec.kt).
// Statuses, kinds and record types are stored by enum name.

/** One job: what it asked for, its saved place and its last saved progress (architecture §4). */
@Entity(tableName = "jobs")
internal data class JobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val status: String,
    /** The roots as one text, see [PathList]. */
    val roots: String,
    val destination: String?,
    val options: String,
    @ColumnInfo(name = "new_name") val newName: String? = null,
    @ColumnInfo(name = "cursor_last_item") val cursorLastItem: String? = null,
    @ColumnInfo(name = "cursor_bytes") val cursorBytes: Long = 0,
    @ColumnInfo(name = "temp_counter") val tempCounter: Long = 0,
    @ColumnInfo(name = "temp_path") val tempPath: String? = null,
    @ColumnInfo(name = "cursor_item") val cursorItem: String? = null,
    @ColumnInfo(name = "cursor_source_size") val cursorSourceSize: Long? = null,
    @ColumnInfo(name = "cursor_source_modified") val cursorSourceModified: Long? = null,
    @ColumnInfo(name = "cursor_rename_due", defaultValue = "0") val cursorRenameDue: Boolean = false,
    @ColumnInfo(name = "cursor_target") val cursorTarget: String? = null,
    @ColumnInfo(name = "cursor_replacing") val cursorReplacing: String? = null,
    @ColumnInfo(name = "cursor_replaced", defaultValue = "0") val cursorReplaced: Boolean = false,
    /** The conflict answer the user gave for all later conflicts, by [ConflictChoice] name. */
    @ColumnInfo(name = "apply_to_all") val applyToAll: String? = null,
    /** Whether that answer was given knowing that Replace deletes for good. */
    @ColumnInfo(name = "apply_to_all_permanent", defaultValue = "0") val applyToAllPermanent: Boolean = false,
    @ColumnInfo(name = "items_done") val itemsDone: Long = 0,
    @ColumnInfo(name = "items_total") val itemsTotal: Long? = null,
    @ColumnInfo(name = "bytes_done") val bytesDone: Long = 0,
    @ColumnInfo(name = "bytes_total") val bytesTotal: Long? = null,
    @ColumnInfo(name = "current_item") val currentItem: String? = null,
    val error: String? = null,
    /** Whether the user was shown that this job, or some of its items, failed. */
    @ColumnInfo(name = "failure_seen", defaultValue = "0") val failureSeen: Boolean = false,
)

/** One failure, skip, Replace or Undo step of a job, written with the cursor that passed it. */
@Entity(
    tableName = "records",
    foreignKeys = [ForeignKey(JobEntity::class, ["id"], ["job_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("job_id")],
)
internal data class RecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "job_id") val jobId: Long,
    val type: String,
    val path: String,
    val detail: String?,
    /** The entry at [path] as the job left it, for an Undo step. */
    @ColumnInfo(name = "entry_kind") val entryKind: String? = null,
    @ColumnInfo(name = "entry_size") val entrySize: Long? = null,
    @ColumnInfo(name = "entry_modified") val entryModified: Long? = null,
)

/**
 * A conflict a job waits on ([choice] is `null`), or one it still needs the answer of: a file's until
 * that file is finished, and a folder's kept name until the job is cleared, since a resumed walk has to
 * find the folder again.
 */
@Entity(
    tableName = "conflicts",
    foreignKeys = [ForeignKey(JobEntity::class, ["id"], ["job_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("job_id")],
)
internal data class ConflictEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "job_id") val jobId: Long,
    val source: String,
    val target: String,
    @ColumnInfo(name = "source_kind") val sourceKind: String,
    @ColumnInfo(name = "source_size") val sourceSize: Long? = null,
    @ColumnInfo(name = "source_modified") val sourceModified: Long? = null,
    /** `null` when the volume could not show what has the name. */
    @ColumnInfo(name = "target_kind") val targetKind: String? = null,
    @ColumnInfo(name = "target_size") val targetSize: Long? = null,
    @ColumnInfo(name = "target_modified") val targetModified: Long? = null,
    @ColumnInfo(name = "can_replace") val canReplace: Boolean,
    val permanent: Boolean,
    val choice: String? = null,
    /** The name a Keep both answer picked, saved before anything is written under it. */
    @ColumnInfo(name = "kept_name") val keptName: String? = null,
)

@Dao
internal interface ConflictsDao {
    @Insert
    suspend fun insert(conflict: ConflictEntity): Long

    @Query("SELECT * FROM conflicts WHERE job_id = :jobId ORDER BY id")
    suspend fun of(jobId: Long): List<ConflictEntity>

    @Query("SELECT * FROM conflicts WHERE choice IS NULL ORDER BY id")
    suspend fun unanswered(): List<ConflictEntity>

    @Query("UPDATE conflicts SET choice = :choice WHERE id = :id")
    suspend fun setChoice(
        id: Long,
        choice: String,
    )

    @Query("UPDATE conflicts SET kept_name = :name WHERE id = :id")
    suspend fun setKeptName(
        id: Long,
        name: String,
    )

    /** Drops a job's conflicts, except the folders whose kept name a resumed walk needs. */
    @Query("DELETE FROM conflicts WHERE job_id = :jobId AND (kept_name IS NULL OR source_kind != 'Folder')")
    suspend fun deleteSettled(jobId: Long)

    @Query("UPDATE jobs SET apply_to_all = :choice, apply_to_all_permanent = :permanent WHERE id = :jobId")
    suspend fun setApplyToAll(
        jobId: Long,
        choice: String,
        permanent: Boolean,
    )
}

/**
 * One entry in a volume's Trash folder (HEM-47), keyed by its id ([trashName]). A cache of the
 * volume's `info/` files, rebuilt by the mount scan; it outlives the job that trashed the entry.
 */
@Entity(tableName = "trash_index", indices = [Index(value = ["volume_id", "trash_name"], unique = true)])
internal data class TrashIndexEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "volume_id") val volumeId: String,
    @ColumnInfo(name = "trash_name") val trashName: String,
    /** The entry's own name. */
    val name: String,
    /** Its [io.github.ctorres345.hemisphere.core.model.Entry.Kind], by name. */
    val kind: String,
    /** A file's bytes. */
    val size: Long?,
    /** `null` for an item of unknown origin, which cannot be restored. */
    @ColumnInfo(name = "original_path") val originalPath: String?,
    /** `null` when its info file has no readable date. */
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Dao
internal interface TrashDao {
    /** Adds or replaces the row of each entry, by volume and id. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rows: List<TrashIndexEntity>)

    @Query("SELECT * FROM trash_index WHERE volume_id = :volume ORDER BY trash_name")
    suspend fun onVolume(volume: String): List<TrashIndexEntity>

    @Query("SELECT * FROM trash_index ORDER BY deleted_at DESC, id")
    fun observe(): Flow<List<TrashIndexEntity>>

    @Query("DELETE FROM trash_index WHERE volume_id = :volume AND trash_name = :trashName")
    suspend fun deleteOne(
        volume: String,
        trashName: String,
    )

    @Query("DELETE FROM trash_index WHERE volume_id = :volume AND trash_name NOT IN (:keep)")
    suspend fun deleteOnVolumeExcept(
        volume: String,
        keep: List<String>,
    )

    @Query("DELETE FROM trash_index")
    suspend fun clear()

    /** Trash jobs that are not finished: their cursors claim ids the mount scan leaves alone. */
    @Query("SELECT * FROM jobs WHERE kind = 'Trash' AND status NOT IN (:finished) ORDER BY id")
    suspend fun unfinishedTrashJobs(finished: List<String>): List<JobEntity>
}

/** How many entries a job recorded as failed, or as copied with their original kept. */
internal data class FailedCount(
    @ColumnInfo(name = "job_id") val jobId: Long,
    val items: Int,
)

@Dao
internal interface FailuresDao {
    @Query("SELECT job_id, COUNT(DISTINCT path) AS items FROM records WHERE type = 'Failure' GROUP BY job_id")
    suspend fun counts(): List<FailedCount>

    @Query("SELECT COUNT(DISTINCT path) FROM records WHERE type = 'Failure' AND job_id = :jobId")
    suspend fun countOf(jobId: Long): Int

    @Query("SELECT detail FROM records WHERE type = 'Failure' AND job_id = :jobId ORDER BY id LIMIT 1")
    suspend fun firstDetailOf(jobId: Long): String?

    /**
     * The files each move copied but could not delete. A kept file comes after its Undo step; a kept folder has none,
     * and is left out.
     */
    @Query(
        "SELECT job_id, COUNT(DISTINCT path) AS items FROM records WHERE type = 'SourceKept' AND (job_id, path) IN " +
            "(SELECT job_id, detail FROM records WHERE type = 'UndoStep') GROUP BY job_id",
    )
    suspend fun keptCounts(): List<FailedCount>

    @Query(
        "SELECT COUNT(DISTINCT path) FROM records WHERE type = 'SourceKept' AND job_id = :jobId AND path IN " +
            "(SELECT detail FROM records WHERE type = 'UndoStep' AND job_id = :jobId)",
    )
    suspend fun keptCountOf(jobId: Long): Int

    @Query(
        "SELECT detail FROM records WHERE type = 'SourceKept' AND job_id = :jobId AND path IN " +
            "(SELECT detail FROM records WHERE type = 'UndoStep' AND job_id = :jobId) ORDER BY id LIMIT 1",
    )
    suspend fun firstKeptDetailOf(jobId: Long): String?

    @Query("UPDATE jobs SET failure_seen = 1 WHERE id = :jobId")
    suspend fun setSeen(jobId: Long)
}

@Dao
internal interface JobsDao {
    @Insert
    suspend fun insert(job: JobEntity): Long

    @Query("SELECT * FROM jobs ORDER BY id")
    suspend fun all(): List<JobEntity>

    @Query("SELECT * FROM jobs WHERE id = :id")
    suspend fun byId(id: Long): JobEntity?

    @Query("SELECT * FROM jobs WHERE status NOT IN (:finished) ORDER BY id")
    suspend fun unfinished(finished: List<String>): List<JobEntity>

    /** Process death: whatever was running, or waiting for an answer, is now paused (architecture §4). */
    @Query("UPDATE jobs SET status = 'Paused' WHERE status IN ('Running', 'WaitingForConflict')")
    suspend fun pauseRunning()

    @Query("UPDATE jobs SET status = :status, error = :error WHERE id = :id")
    suspend fun setStatus(
        id: Long,
        status: String,
        error: String? = null,
    )

    /** Saves progress only while the job runs, so a late write never undoes a status change. */
    @Query(
        "UPDATE jobs SET items_done = :itemsDone, items_total = :itemsTotal, bytes_done = :bytesDone, " +
            "bytes_total = :bytesTotal, current_item = :currentItem WHERE id = :id AND status = 'Running'",
    )
    @Suppress("LongParameterList") // One parameter per column of a column-targeted UPDATE.
    suspend fun saveProgress(
        id: Long,
        itemsDone: Long,
        itemsTotal: Long?,
        bytesDone: Long,
        bytesTotal: Long?,
        currentItem: String?,
    )

    @Query(
        "UPDATE jobs SET cursor_last_item = :lastItem, cursor_bytes = :bytes, temp_counter = :tempCounter, " +
            "temp_path = :tempPath, cursor_item = :item, cursor_source_size = :sourceSize, " +
            "cursor_source_modified = :sourceModified, cursor_rename_due = :renameDue, " +
            "cursor_target = :target, cursor_replacing = :replacing, cursor_replaced = :replaced " +
            "WHERE id = :id AND status = 'Running'",
    )
    @Suppress("LongParameterList") // One parameter per column of a column-targeted UPDATE.
    suspend fun saveCursor(
        id: Long,
        lastItem: String?,
        bytes: Long,
        tempCounter: Long,
        tempPath: String?,
        item: String?,
        sourceSize: Long?,
        sourceModified: Long?,
        renameDue: Boolean,
        target: String?,
        replacing: String?,
        replaced: Boolean,
    ): Int

    @Insert
    suspend fun insertRecords(records: List<RecordEntity>)

    @Query("SELECT * FROM records WHERE job_id = :jobId ORDER BY id")
    suspend fun records(jobId: Long): List<RecordEntity>

    @Query("DELETE FROM records WHERE job_id IN (:ids)")
    suspend fun deleteRecordsOf(ids: List<Long>)

    @Query("DELETE FROM conflicts WHERE job_id IN (:ids)")
    suspend fun deleteConflictsOf(ids: List<Long>)

    @Query("DELETE FROM jobs WHERE id IN (:ids)")
    suspend fun deleteJobs(ids: List<Long>)

    /** Rename jobs that saved a temp path: a case-only rename between its steps, or one that could not finish. */
    @Query("SELECT * FROM jobs WHERE kind = 'Rename' AND temp_path IS NOT NULL ORDER BY id")
    suspend fun renamesWithTemp(): List<JobEntity>

    /** Finished copies, moves and undos that still name a temp file: it was left behind when they ended. */
    @Query(
        "SELECT * FROM jobs WHERE kind IN ('Copy', 'Move', 'Undo') AND temp_path IS NOT NULL " +
            "AND status IN (:finished) ORDER BY id",
    )
    suspend fun finishedCopiesWithTemp(finished: List<String>): List<JobEntity>

    /** Forgets a finished job's temp path once its temp has been dealt with. */
    @Query("UPDATE jobs SET temp_path = NULL WHERE id = :id AND status IN (:finished)")
    suspend fun clearTempPath(
        id: Long,
        finished: List<String>,
    )
}

/**
 * `state.db` (architecture §8): jobs, their records and conflicts, the Trash index and Undo. It
 * stays at version 1 until the MVP ships; later tickets edit the entities and `1.json` in place.
 */
@Database(
    entities = [
        JobEntity::class,
        RecordEntity::class,
        ConflictEntity::class,
        TrashIndexEntity::class,
        UndoEntity::class,
        UndoStepEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
internal abstract class StateDatabase : RoomDatabase() {
    abstract fun jobs(): JobsDao

    abstract fun trash(): TrashDao

    abstract fun conflicts(): ConflictsDao

    abstract fun undo(): UndoDao

    abstract fun failures(): FailuresDao

    companion object {
        const val FILE_NAME = "state.db"
    }
}
