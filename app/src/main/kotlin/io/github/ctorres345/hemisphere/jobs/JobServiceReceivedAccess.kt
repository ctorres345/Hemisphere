package io.github.ctorres345.hemisphere.jobs

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ctorres345.hemisphere.core.domain.files.ReceivedAccess
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import javax.inject.Inject

/**
 * Android takes the right to read shared files back when the Activity that got them closes, which would end a job
 * that still copies them. So [JobService], which runs for as long as the job does, is started with a grant of its own.
 */
class JobServiceReceivedAccess
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : ReceivedAccess {
        override fun keepFor(files: List<ReceivedFile>) {
            val uris = files.map { it.uri.toUri() }
            // One file that may not be passed on refuses all of them, so then each goes on its own.
            if (!grant(uris) && uris.size > 1) uris.forEach { grant(listOf(it)) }
        }

        /** False when an app did not let its file be passed on. The Activity can still read it while it is open. */
        private fun grant(uris: List<Uri>): Boolean {
            val clip = ClipData(null, arrayOf(ANY_TYPE), ClipData.Item(uris.first()))
            uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            val start = Intent(context, JobService::class.java).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            start.clipData = clip
            return try {
                ContextCompat.startForegroundService(context, start)
                true
            } catch (e: SecurityException) {
                Log.w(TAG, "A received file cannot be kept readable", e)
                false
            } catch (e: IllegalStateException) {
                // The app is not in front any more: JobServiceHost pauses the job for the same reason.
                Log.w(TAG, "Android refused the job service", e)
                true
            }
        }

        private companion object {
            const val TAG = "HemisphereJobs"
            const val ANY_TYPE = "*/*"
        }
    }
