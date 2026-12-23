package io.github.ctorres345.hemisphere.jobs

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import io.github.ctorres345.hemisphere.MainActivity
import io.github.ctorres345.hemisphere.core.model.JobId

/**
 * The intent of the notification's Answer button: opens the app on what a job asks. It changes nothing by
 * itself, so it does not matter that another app can send it too.
 */
internal object AnswerRequest {
    private const val ACTION = "io.github.ctorres345.hemisphere.ANSWER"

    /** The job's id is in the data, so each job keeps its own pending intent. */
    fun intent(
        context: Context,
        id: JobId,
    ): Intent = Intent(context, MainActivity::class.java).setAction(ACTION).setData("job:${id.value}".toUri())

    /** The job [intent] asks to answer; null for any other intent, and when Recents only repeats an old one. */
    fun jobOf(intent: Intent): JobId? {
        val repeated = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        return intent
            .takeIf { it.action == ACTION && !repeated }
            ?.data
            ?.schemeSpecificPart
            ?.toLongOrNull()
            ?.let(::JobId)
    }
}
