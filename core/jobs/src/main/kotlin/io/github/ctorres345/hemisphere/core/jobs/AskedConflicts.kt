package io.github.ctorres345.hemisphere.core.jobs

import androidx.room.withTransaction
import io.github.ctorres345.hemisphere.core.jobs.db.ConflictEntity
import io.github.ctorres345.hemisphere.core.jobs.db.ConflictsDao
import io.github.ctorres345.hemisphere.core.jobs.db.JobsDao
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.db.conflictChoice
import io.github.ctorres345.hemisphere.core.jobs.db.savedDetails
import io.github.ctorres345.hemisphere.core.jobs.db.toEntity
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.ConflictId
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobConflict
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.isSamePlaceAs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

/**
 * One run's view of its job's saved conflicts, read once so a walk asks the database nothing per file.
 * Used from the runner's coroutine only. [wait] puts the question to the user through the queue.
 */
internal class AskedConflicts(
    private val job: JobId,
    private val dao: ConflictsDao,
    rows: List<ConflictEntity>,
    private val wait: suspend (ConflictDetails) -> ConflictChoice,
) {
    private var asked = decoded(rows)

    fun of(source: FsPath): AskedConflict? =
        asked[source]?.let { (row, details) -> AskedConflict(details, conflictChoice(row.choice), row.keptName) }

    suspend fun ask(conflict: ConflictDetails): ConflictChoice {
        val choice = wait(conflict)
        asked = decoded(dao.of(job.value))
        return choice
    }

    suspend fun keepName(
        source: FsPath,
        name: String,
    ) {
        asked[source]?.let { (row, details) ->
            dao.setKeptName(row.id, name)
            asked[source] = row.copy(keptName = name) to details
        }
    }

    /** The item is finished, so its answer is used up. Runs in the transaction that saves the item. */
    suspend fun dropSettled() {
        val settled = asked.values.any { (row, _) -> row.keptName == null || row.sourceKind != Entry.Kind.Folder.name }
        if (!settled) return
        dao.deleteSettled(job.value)
        asked = decoded(dao.of(job.value))
    }

    private fun decoded(rows: List<ConflictEntity>) =
        rows
            .mapNotNull { row -> row.savedDetails()?.let { it.source to (row to it) } }
            .toMap(mutableMapOf())
}

/**
 * The queue's side of conflicts: saves a question with the job's new status in one transaction, and holds
 * what each waiting runner waits for. Used under the queue's lock only.
 */
internal class ConflictDesk(
    private val database: StateDatabase,
    private val jobs: JobsDao,
) {
    private class Open(
        val conflict: JobConflict,
        val answer: CompletableDeferred<ConflictChoice>,
    )

    private val dao = database.conflicts()
    private val open = mutableMapOf<JobId, Open>()

    /** [id]'s saved conflicts, as its next run sees them. */
    suspend fun of(
        id: JobId,
        wait: suspend (ConflictDetails) -> ConflictChoice,
    ) = AskedConflicts(id, dao, dao.of(id.value), wait)

    /** What each job was asked and has not answered, for the jobs an earlier run of the app left. */
    suspend fun unanswered(): Map<JobId, JobConflict> =
        dao
            .unanswered()
            .mapNotNull { row -> row.savedDetails()?.let { JobId(row.jobId) to JobConflict(ConflictId(row.id), it) } }
            .toMap()

    /**
     * The answer [details] has without asking, or `null` when the user has to be asked. An entry copied into
     * its own folder is kept beside itself. Else it is an earlier "apply to all", unless this conflict does not
     * offer it, or it would delete for good and was not given for that.
     */
    suspend fun standing(
        id: JobId,
        details: ConflictDetails,
    ): ConflictChoice? {
        val row = jobs.byId(id.value)
        val ontoItself = details.keepBothName != null && details.target.isSamePlaceAs(details.source)
        val given = if (ontoItself) ConflictChoice.KeepBoth else conflictChoice(row?.applyToAll)
        val choice = given?.takeIf { it in details.choices }
        val asksAgain = choice == ConflictChoice.Replace && details.permanent && row?.applyToAllPermanent != true
        if (choice == null || asksAgain) return null
        if (choice != ConflictChoice.Skip) database.withTransaction { save(id, details, choice) }
        return choice
    }

    /** Saves the question and the job as waiting on it. */
    suspend fun open(
        id: JobId,
        details: ConflictDetails,
    ): Pair<JobConflict, Deferred<ConflictChoice>> {
        val row =
            database.withTransaction {
                jobs.setStatus(id.value, JobStatus.WaitingForConflict.name)
                save(id, details, choice = null)
            }
        val opened = Open(JobConflict(ConflictId(row), details), CompletableDeferred())
        open[id] = opened
        return opened.conflict to opened.answer
    }

    /** Saves the answer with the job as running again, then lets the runner go on; `false` when it does not fit. */
    suspend fun answer(
        id: JobId,
        conflict: ConflictId,
        choice: ConflictChoice,
        applyToAll: Boolean,
    ): Boolean {
        val asked = open[id]?.takeIf { it.conflict.id == conflict && choice in it.conflict.details.choices }
        if (asked == null) return false
        database.withTransaction {
            dao.setChoice(conflict.value, choice.name)
            if (applyToAll) dao.setApplyToAll(id.value, choice.name, asked.conflict.details.permanent)
            jobs.setStatus(id.value, JobStatus.Running.name)
        }
        open.remove(id)
        asked.answer.complete(choice)
        return true
    }

    /** [id]'s run is over, so nobody waits for its answer any more. */
    fun close(id: JobId) {
        open.remove(id)
    }

    private suspend fun save(
        id: JobId,
        details: ConflictDetails,
        choice: ConflictChoice?,
    ): Long {
        dao.deleteSettled(id.value)
        return dao.insert(details.toEntity(id, choice))
    }
}
