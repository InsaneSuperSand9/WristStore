package io.github.insanesupersand9.wriststore

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** The "N updates available" notification. */
object UpdateNotifier {
    private const val CHANNEL_ID = "updates"
    private const val NOTIFICATION_ID = 1
    private const val PREFS = "update_notifier"
    private const val KEY_LAST = "last_notified"

    @SuppressLint("MissingPermission") // checked in canNotify()
    fun show(context: Context, updates: List<IndexApp>) {
        val nm = NotificationManagerCompat.from(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        if (updates.isEmpty()) {
            nm.cancel(NOTIFICATION_ID)
            prefs.edit().remove(KEY_LAST).apply()
            return
        }

        // Don't repeat the same notification every day for the same updates.
        val key = updates
            .map { "${it.packageName}:${it.bestVersion()?.versionCode}" }
            .sorted()
            .joinToString(",")
        if (prefs.getString(KEY_LAST, null) == key) return
        if (!canNotify(context)) return

        nm.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.notif_channel))
                .build(),
        )

        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = context.resources.getQuantityString(R.plurals.notif_updates_title, updates.size, updates.size)
        val names = updates.joinToString(", ") { it.name }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(names)
            .setStyle(NotificationCompat.BigTextStyle().bigText(names))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()

        try {
            nm.notify(NOTIFICATION_ID, notification)
            prefs.edit().putString(KEY_LAST, key).apply()
        } catch (e: SecurityException) {
            // Permission was revoked in the meantime; nothing to do.
        }
    }

    /** Called when the app is opened: the list shows the updates now. */
    fun dismiss(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
}
