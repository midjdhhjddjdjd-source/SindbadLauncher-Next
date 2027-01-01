package com.sindbad.launcher.next.launch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.sindbad.launcher.next.MainActivity
import com.sindbad.launcher.next.R

/**
 * What the launch notification says, in its three states.
 *
 * The launch runs in the `:game` process for as long as the game takes, and
 * Android freezes a background process that long: the run that found this had the
 * child frozen mid-start with no crash and no message. A foreground service is
 * the price of doing that work, and the notification is the price of the
 * foreground service, so it may as well say something true at each stage rather
 * than one line for the whole launch.
 */
object LaunchNotifications {

    const val CHANNEL_ID = "launch"
    const val NOTIFICATION_ID = 1001

    /** One channel, created once, low importance: it is a status, not an alarm. */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.launch_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.launch_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /** The JVM is not up yet: libraries, environment, the launcher call. */
    fun starting(context: Context, instance: String): Notification =
        build(context, context.getString(R.string.launch_notify_starting), instance, ongoing = true)

    /** The game has started and is drawing. */
    fun running(context: Context, instance: String): Notification =
        build(context, context.getString(R.string.launch_notify_running), instance, ongoing = true)

    /** The launch is over; the card has the detail. */
    fun ended(context: Context, instance: String): Notification =
        build(context, context.getString(R.string.launch_notify_ended), instance, ongoing = false)

    private fun build(
        context: Context,
        text: String,
        instance: String,
        ongoing: Boolean,
    ): Notification {
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setSubText(instance)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }
}
