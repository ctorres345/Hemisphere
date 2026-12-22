package io.github.ctorres345.hemisphere.jobs

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.ActivityResultLauncher
import androidx.core.content.ContextCompat
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.keepsAppAlive
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Asks for `POST_NOTIFICATIONS` (Android 13+) when the first long job is queued: short jobs have no
 * notification. A denial changes nothing else, and the app does not ask again after one.
 */
@Singleton
class NotificationPermission
    @Inject
    constructor(
        private val queue: JobQueue,
    ) {
        private var asked = false

        /** Waits for a long job, then asks through [launcher] if it should. */
        suspend fun askOnFirstJob(
            activity: Activity,
            launcher: ActivityResultLauncher<String>,
        ) {
            if (asked || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            queue.observe().first { jobs -> jobs.any { it.keepsAppAlive } }
            val permission = Manifest.permission.POST_NOTIFICATIONS
            val granted = ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED
            // Android asks for a rationale after one denial. After that the app stays quiet.
            if (granted || activity.shouldShowRequestPermissionRationale(permission)) return
            asked = true
            launcher.launch(permission)
        }
    }
