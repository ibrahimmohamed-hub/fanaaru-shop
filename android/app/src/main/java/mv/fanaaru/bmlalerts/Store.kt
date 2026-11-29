package mv.fanaaru.bmlalerts

import android.content.Context

/** Small on-phone storage: settings, a log of what the app saw, and alerts waiting to be sent. */
object Store {
    private fun p(c: Context) = c.getSharedPreferences("bml", Context.MODE_PRIVATE)
    private const val SEP = "\u001E"

    fun watched(c: Context): Set<String> =
        (p(c).getString("watch", "mv.com.bml.mib") ?: "")
            .split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    fun setWatched(c: Context, v: String) = p(c).edit().putString("watch", v).apply()
    fun watchedText(c: Context) = p(c).getString("watch", "mv.com.bml.mib") ?: ""

    private fun list(c: Context, k: String) =
        (p(c).getString(k, "") ?: "").split(SEP).filter { it.isNotEmpty() }

    private fun save(c: Context, k: String, l: List<String>) =
        p(c).edit().putString(k, l.joinToString(SEP)).apply()

    @Synchronized fun log(c: Context, line: String) {
        val t = java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.US).format(java.util.Date())
        save(c, "log", (listOf("$t  $line") + list(c, "log")).take(40))
    }
    fun logs(c: Context) = list(c, "log")

    /** Remembers alerts already handled so one alert is never recorded twice. */
    @Synchronized fun seen(c: Context, key: String): Boolean {
        val l = list(c, "seen")
        if (key in l) return true
        save(c, "seen", (listOf(key) + l).take(200))
        return false
    }

    @Synchronized fun addPending(c: Context, raw: String, pkg: String) =
        save(c, "pending", list(c, "pending") + "$pkg\u001F$raw")

    @Synchronized fun takePending(c: Context): List<Pair<String, String>> {
        val l = list(c, "pending"); save(c, "pending", emptyList())
        return l.mapNotNull { val i = it.indexOf('\u001F'); if (i < 0) null else it.substring(0, i) to it.substring(i + 1) }
    }
    fun pendingCount(c: Context) = list(c, "pending").size
}
