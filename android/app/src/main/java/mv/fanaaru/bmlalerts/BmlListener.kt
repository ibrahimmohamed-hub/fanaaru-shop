package mv.fanaaru.bmlalerts

import android.app.Notification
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
        scope.launch {
            Recorder.retryPending(this@BmlListener)
            if (!Recorder.handle(this@BmlListener, raw, pkg, key)) Store.addPending(this@BmlListener, raw, pkg + "\u001D" + key)
        }
    }

    override fun onListenerConnected() {
        scope.launch { Recorder.retryPending(this@BmlListener) }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
