package io.github.ctorres345.hemisphere.ftp

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ctorres345.hemisphere.MainActivity
import io.github.ctorres345.hemisphere.R
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import javax.inject.Inject
import javax.inject.Singleton

/** What the FTP server shows outside the app: that it is on, with a Stop button, and why it stopped by itself. */
@Singleton
class FtpNotifications
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private val manager = checkNotNull(context.getSystemService<NotificationManager>())

        /** The service's notification. It never shows the password. */
        fun ongoing(state: FtpServerState): Notification {
            val on = state as? FtpServerState.On
            val count = on?.clients?.size ?: 0
            return builder()
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentTitle(context.getString(R.string.ftp_notification_on))
                .setContentText(on?.url ?: context.getString(R.string.ftp_notification_starting))
                .setSubText(
                    if (count ==
                        0
                    ) {
                        null
                    } else {
                        context.resources.getQuantityString(R.plurals.ftp_notification_clients, count, count)
                    },
                ).addAction(0, context.getString(R.string.ftp_notification_stop), stop())
                .build()
        }

        fun update(state: FtpServerState) = manager.notify(ONGOING_ID, ongoing(state))

        /** Says that it stopped without the user asking, or removes that for a [reason] that is no news. */
        fun showStopped(reason: FtpOffReason?) {
            val text = reason?.let(::textOf)
            if (text == null) {
                manager.cancel(STOPPED_ID)
                return
            }
            manager.notify(
                STOPPED_ID,
                builder()
                    .setContentTitle(context.getString(R.string.ftp_notification_stopped))
                    .setContentText(context.getString(text))
                    .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(text)))
                    .build(),
            )
        }

        @StringRes
        private fun textOf(reason: FtpOffReason): Int? =
            when (reason) {
                FtpOffReason.Stopped -> null

                FtpOffReason.NetworkGone -> R.string.ftp_notification_stopped_network

                FtpOffReason.Idle -> R.string.ftp_notification_stopped_idle

                FtpOffReason.System -> R.string.ftp_notification_stopped_system

                FtpOffReason.NoNetwork,
                FtpOffReason.NoLocalNetworkAccess,
                FtpOffReason.NoFolder,
                FtpOffReason.FolderUnavailable,
                FtpOffReason.Failed,
                -> R.string.ftp_notification_stopped_failed
            }

        private fun builder(): NotificationCompat.Builder =
            NotificationCompat
                .Builder(context, channel)
                .setSmallIcon(R.drawable.ic_stat_ftp)
                .setContentIntent(openApp())
                .setAutoCancel(true)

        private val channel by lazy {
            val channel =
                NotificationChannelCompat
                    .Builder("ftp", NotificationManagerCompat.IMPORTANCE_LOW)
                    .setName(context.getString(R.string.ftp_notification_channel))
                    .build()
            NotificationManagerCompat.from(context).createNotificationChannel(channel)
            channel.id
        }

        private fun openApp(): PendingIntent =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        private fun stop(): PendingIntent =
            PendingIntent.getService(
                context,
                0,
                Intent(context, FtpService::class.java).setAction(FtpService.STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        companion object {
            /** 1 to 3 are the job notifications. */
            const val ONGOING_ID = 4
            const val STOPPED_ID = 5
        }
    }
