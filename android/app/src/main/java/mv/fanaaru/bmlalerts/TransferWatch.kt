package mv.fanaaru.bmlalerts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

/**
 * Staff phone: keeps watching the shop's transfer list (saved by the owner's BML phone)
 * and shows the pop-up for each new transfer. Needs internet, not the BML app.
 */
class TransferWatch : Service() {
    companion object {
        private const val CH = "watching"
        fun enabled(c: Context) = c.getSharedPreferences("bml", Context.MODE_PRIVATE).getBoolean("watch_on", false)
        fun setEnabled(c: Context, on: Boolean) {
            c.getSharedPreferences("bml", Context.MODE_PRIVATE).edit().putBoolean("watch_on", on).apply()
            val i = Intent(c, TransferWatch::class.java)
            if (on) { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } else c.stopService(i)
        }
        private fun lastSeen(c: Context) = c.getSharedPreferences("bml", Context.MODE_PRIVATE).getLong("watch_last", 0L)
        private fun setLastSeen(c: Context, v: Long) = c.getSharedPreferences("bml", Context.MODE_PRIVATE).edit().putLong("watch_last", v).apply()
    }

    private var reg: ListenerRegistration? = null
    private val loop = android.os.Handler(android.os.Looper.getMainLooper())
    private val upd = object : Runnable { override fun run() { Updater.notifyIfNewer(this@TransferWatch); loop.postDelayed(this, 6 * 3600_000L) } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(NotificationChannel(CH, "Watching for transfers", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 9, Intent(this, MainActivity::class.java).putExtra("hash", "#transfers"), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle("Watching for BML transfers")
            .setContentText("A pop-up appears when a customer pays")
            .setOngoing(true).setContentIntent(open).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(7, n)
        if (reg == null) listen()
        loop.removeCallbacks(upd); loop.post(upd)
        return START_STICKY
    }

    private fun listen() {
        if (FirebaseAuth.getInstance().currentUser == null) { Store.log(this, "Transfer pop-ups: not signed in"); return }
        // Don't replay old transfers: start from the last one seen, at most 30 minutes back.
        val since = maxOf(lastSeen(this), System.currentTimeMillis() - 30 * 60_000L)
        reg = FirebaseFirestore.getInstance().collection("transfers").whereGreaterThan("ts", since)
            .addSnapshotListener { snap, err ->
                if (err != null) { Store.log(this, "Transfer pop-ups: ${err.message}"); return@addSnapshotListener }
                snap ?: return@addSnapshotListener
                for (ch in snap.documentChanges) {
                    if (ch.type != DocumentChange.Type.ADDED) continue
                    val d = ch.document
                    val ts = d.getLong("ts") ?: continue
                    if (ts <= lastSeen(this)) continue
                    setLastSeen(this, ts)
                    val st = d.getString("status") ?: ""
                    if (st == "duplicate" || st == "personal") continue
                    val amount = (d.get("amount") as? Number)?.toDouble() ?: 0.0
                    val acct = d.getString("acctName") ?: ""
                    val parts = listOf(
                        "From ${d.getString("sender")?.ifEmpty { null } ?: "unknown sender"}",
                        d.getString("remarks")?.let { if (it.isNotEmpty()) "Remarks: $it" else "" } ?: "",
                        d.getString("time") ?: ""
                    ).filter { it.isNotEmpty() }
                    Alerts.show(this, "${if (acct.isEmpty()) "" else "$acct: "}${Recorder.money(amount)} received", parts.joinToString(" · "))
                }
            }
    }

    override fun onDestroy() { loop.removeCallbacks(upd); reg?.remove(); reg = null; super.onDestroy() }
}

/** Restarts transfer pop-ups after the phone restarts. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED && TransferWatch.enabled(c)) TransferWatch.setEnabled(c, true)
    }
}
