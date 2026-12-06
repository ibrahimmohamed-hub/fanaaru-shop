package mv.fanaaru.bmlalerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Alerts {
    private const val CH = "deposits_popup"

    private fun channel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH) != null) return
        nm.deleteNotificationChannel("deposits")
        val ch = NotificationChannel(CH, "BML money received", NotificationManager.IMPORTANCE_HIGH)
        ch.description = "Pop-up when money arrives in the shop's BML accounts"
        ch.setSound(
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build()
        )
        ch.enableVibration(true)
        ch.vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 600)
        ch.lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        nm.createNotificationChannel(ch)
    }

    /** Shows the pop-up window over other apps (when allowed) plus a heads-up notification. */
    fun show(c: Context, title: String, text: String) {
        val popup = Intent(c, PopupActivity::class.java)
            .putExtra("title", title).putExtra("text", text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        // Over other apps: needs "Display over other apps", which lets the app open its pop-up from the background.
        if (Settings.canDrawOverlays(c)) {
            try { c.startActivity(popup) } catch (_: Exception) { }
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        channel(c)
        val id = (System.currentTimeMillis() % 100000).toInt()
        val open = PendingIntent.getActivity(
            c, id, Intent(c, MainActivity::class.java).putExtra("hash", "#bml")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val full = PendingIntent.getActivity(c, id + 1, popup, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, CH)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .setFullScreenIntent(full, true)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(c).notify(id, n)
        } catch (_: SecurityException) { }
    }
}
