package io.github.ctorres345.hemisphere.core.jobs.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * The reverse of one finished job, as the job that would do it (architecture §5 "Undo"): its [kind], its
 * roots as [payload] (see [PathList]) and a rename's [newName]. Not tied to the jobs table, so clearing
 * finished jobs keeps it. Once [claimed], a reverse job runs from it, and it goes when that job ends.
 */
@Entity(tableName = "undo")
internal data class UndoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "job_id") val jobId: Long,
    val kind: String,
    val payload: String,
    @ColumnInfo(name = "new_name") val newName: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(defaultValue = "0") val claimed: Boolean = false,
)

/** One record of the finished job that its reverse needs, in the order the job wrote them. */
@Entity(
    tableName = "undo_steps",
    foreignKeys = [ForeignKey(UndoEntity::class, ["id"], ["undo_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("undo_id")],
)
internal data class UndoStepEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "undo_id") val undoId: Long,
    val type: String,
    val path: String,
    val detail: String?,
    @ColumnInfo(name = "entry_kind") val entryKind: String? = null,
    @ColumnInfo(name = "entry_size") val entrySize: Long? = null,
    @ColumnInfo(name = "entry_modified") val entryModified: Long? = null,
)

/** The job an undo reverses. */
internal data class UndoableRow(
    @ColumnInfo(name = "job_id") val jobId: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** One entry a move put at [path], from [source]. */
internal data class LandedRow(
    val id: Long,
    val path: String,
    val source: String?,
)

@Dao
internal interface UndoDao {
    @Insert
    suspend fun insert(undo: UndoEntity): Long

    /** Copies the records of [jobId] a reverse needs, all in SQL: a big move has one per file. */
    @Query(
        "INSERT INTO undo_steps (undo_id, type, path, detail, entry_kind, entry_size, entry_modified) " +
            "SELECT :undoId, type, path, detail, entry_kind, entry_size, entry_modified FROM records " +
            "WHERE job_id = :jobId AND type NOT IN ('Failure', 'Skip') ORDER BY id",
    )
    suspend fun copySteps(
        undoId: Long,
        jobId: Long,
    )

    /** How many entries the job changed: moved, trashed, renamed, made or, as an emptied folder, removed. */
    @Query(
        "SELECT COUNT(*) FROM records WHERE job_id = :jobId " +
            "AND type IN ('UndoStep', 'FolderMade', 'SourceFolderRemoved')",
    )
    suspend fun changes(jobId: Long): Int

    /** How many files the job sent to Trash for a Replace. */
    @Query("SELECT COUNT(*) FROM records WHERE job_id = :jobId AND type = 'Replace' AND detail IS NOT NULL")
    suspend fun replacedToTrash(jobId: Long): Int

    /** The one Undo step of a job with a single root (a rename, a new folder). */
    @Query("SELECT * FROM records WHERE job_id = :jobId AND type = 'UndoStep' ORDER BY id LIMIT 1")
    suspend fun firstStep(jobId: Long): RecordEntity?

    /** What the move [jobId] put where, after record [after]. */
    @Query(
        "SELECT id, path, detail AS source FROM records WHERE job_id = :jobId AND id > :after " +
            "AND type IN ('UndoStep', 'FolderMade') ORDER BY id LIMIT :limit",
    )
    suspend fun landed(
        jobId: Long,
        after: Long,
        limit: Int,
    ): List<LandedRow>

    /** The newest undo nobody took yet, without its paths. */
    @Query("SELECT job_id, created_at FROM undo WHERE claimed = 0 ORDER BY id DESC LIMIT 1")
    suspend fun lastJob(): UndoableRow?

    /** The Trash ids (12 characters) reverse jobs still need; a detail that only looks like one does no harm. */
    @Query(
        "SELECT detail FROM undo_steps JOIN undo ON undo.id = undo_steps.undo_id " +
            "WHERE claimed = 1 AND LENGTH(detail) = 12",
    )
    suspend fun claimedTrashIds(): List<String>

    @Query("SELECT MAX(id) FROM undo")
    suspend fun newest(): Long?

    /** The undo of [jobId], if nobody took it yet. */
    @Query("SELECT * FROM undo WHERE claimed = 0 AND job_id = :jobId")
    suspend fun unclaimedOf(jobId: Long): UndoEntity?

    /** Takes undo [id], unless it was taken before. */
    @Query("UPDATE undo SET claimed = 1 WHERE id = :id AND claimed = 0")
    suspend fun claim(id: Long)

    @Query("DELETE FROM undo WHERE claimed = 0")
    suspend fun deleteUnclaimed()

    @Query("DELETE FROM undo WHERE id = :id")
    suspend fun delete(id: Long)

    /** The ids of the undos a reverse job took. */
    @Query("SELECT id FROM undo WHERE claimed = 1")
    suspend fun claimed(): List<Long>

    @Query("SELECT COUNT(*) FROM undo_steps WHERE undo_id = :undoId")
    suspend fun stepCount(undoId: Long): Int

    /** Steps in undo order: the job's last one first. */
    @Query("SELECT * FROM undo_steps WHERE undo_id = :undoId ORDER BY id DESC LIMIT :limit OFFSET :offset")
    suspend fun steps(
        undoId: Long,
        limit: Int,
        offset: Int,
    ): List<UndoStepEntity>
}
