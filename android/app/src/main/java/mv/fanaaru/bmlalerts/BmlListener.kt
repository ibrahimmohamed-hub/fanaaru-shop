package mv.fanaaru.bmlalerts

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Build
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Android hands this service every notification; it keeps only the BML ones. */
class BmlListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in Store.watched(this)) return
        val ex = sbn.notification.extras
        if ((sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val body = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
        val raw = listOf(title, body).filter { it.isNotBlank() }.joinToString(" | ")
        if (raw.isBlank()) return
        // BML re-posts old alerts (e.g. when its app is opened). A re-post keeps the same
        // notification key and event time, so use those, not the time it was posted again.
        val evt = sbn.notification.`when`.takeIf { it > 0 } ?: sbn.postTime
        val key = sbn.key + "@" + evt
        if (Store.seen(this, raw.hashCode().toString() + ":" + key)) return
        val pkg = sbn.packageName
        beat(this, "lastBml")
        scope.launch {
            Recorder.retryPending(this@BmlListener)
            if (!Recorder.handle(this@BmlListener, raw, pkg, key)) Store.addPending(this@BmlListener, raw, pkg + "\u001D" + key)
        }
    }

    override fun onListenerConnected() {
        Store.log(this, "Alert reader connected")
        beat(this, "connected")
        scope.launch { Recorder.retryPending(this@BmlListener) }
        // Catch up: BML alerts that arrived while the reader was stopped are usually still in the tray.
        try { activeNotifications?.forEach { if (it.packageName in Store.watched(this)) onNotificationPosted(it) } } catch (_: Exception) { }
    }

    override fun onListenerDisconnected() {
        Store.log(this, "Alert reader was stopped by Android; asking to restart")
        beat(this, "disconnected")
        NotificationListenerService.requestRebind(ComponentName(this, BmlListener::class.java))
    }

    companion object {
        /** Lets the portal show when this phone's alert reader last worked. */
        fun beat(c: Context, what: String) {
            if (FirebaseAuth.getInstance().currentUser == null) return
            val id = (Build.MANUFACTURER + "-" + Build.MODEL).replace(Regex("[^A-Za-z0-9_-]"), "_")
            FirebaseFirestore.getInstance().collection("devices").document(id).set(mapOf(
                "name" to "${Build.MANUFACTURER} ${Build.MODEL}", what to System.currentTimeMillis(),
                "build" to Updater.installed(c), "reader" to (what != "disconnected")), SetOptions.merge())
        }
        fun rebind(c: Context) {
            try { NotificationListenerService.requestRebind(ComponentName(c, BmlListener::class.java)) } catch (_: Exception) { }
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
