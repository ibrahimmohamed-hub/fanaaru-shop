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
        if (Store.seen(this, raw.hashCode().toString() + ":" + (sbn.postTime / 60000))) return
        val pkg = sbn.packageName
        scope.launch {
            Recorder.retryPending(this@BmlListener)
            if (!Recorder.handle(this@BmlListener, raw, pkg)) Store.addPending(this@BmlListener, raw, pkg)
        }
    }

    override fun onListenerConnected() {
        scope.launch { Recorder.retryPending(this@BmlListener) }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
