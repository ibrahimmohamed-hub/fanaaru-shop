package mv.fanaaru.bmlalerts

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Checks GitHub for a newer build of the app, downloads it and opens Android's Install screen. */
object Updater {
    private const val LATEST = "https://api.github.com/repos/ibrahimmohamed-hub/fanaaru-shop/releases/latest"
    private const val CH = "updates"
    data class Release(val build: Int, val url: String)

    fun installed(c: Context): Int = try {
        val pi = c.packageManager.getPackageInfo(c.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode
    } catch (_: Exception) { 0 }

    /** Network call: run off the main thread. Null if no newer build or no internet. */
    fun newer(c: Context): Release? = try {
        val con = URL(LATEST).openConnection() as HttpURLConnection
        con.connectTimeout = 10000; con.readTimeout = 10000
        con.setRequestProperty("Accept", "application/vnd.github+json")
        val j = JSONObject(con.inputStream.bufferedReader().use { it.readText() })
        val build = j.getString("tag_name").removePrefix("app-v").toIntOrNull() ?: 0
        val assets = j.getJSONArray("assets")
        var url = ""
        for (i in 0 until assets.length()) { val a = assets.getJSONObject(i); if (a.getString("name").endsWith(".apk")) url = a.getString("browser_download_url") }
        c.getSharedPreferences("bml", Context.MODE_PRIVATE).edit().putLong("upd_checked", System.currentTimeMillis()).apply()
        if (build > installed(c) && url.isNotEmpty()) Release(build, url) else null
    } catch (_: Exception) { null }

    private fun due(c: Context, hours: Int) =
        System.currentTimeMillis() - c.getSharedPreferences("bml", Context.MODE_PRIVATE).getLong("upd_checked", 0L) > hours * 3600_000L

    /** Called when the app opens (quietly) or from the menu (manual: says when it is up to date). */
    fun check(a: Activity, manual: Boolean) {
        if (!manual && !due(a, 3)) return
        Thread {
            val r = newer(a)
            a.runOnUiThread {
                if (a.isFinishing) return@runOnUiThread
                if (r == null) { if (manual) Toast.makeText(a, "The app is up to date (build ${installed(a)})", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                AlertDialog.Builder(a).setTitle("Update available")
                    .setMessage("A new version of Fanaaru Shop is ready (build ${r.build}; this phone has build ${installed(a)}).\n\nDownload it now? Android will then ask you to tap Install.")
                    .setPositiveButton("Update") { _, _ -> start(a, r) }
                    .setNegativeButton("Later", null).show()
            }
        }.start()
    }

    private fun start(a: Activity, r: Release) {
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(a).setTitle("Allow updates")
                .setMessage("Android needs your OK once so this app can install its own updates.\n\nOn the next screen turn on \"Allow from this source\", then come back and tap Update again.")
                .setPositiveButton("Open setting") { _, _ ->
                    try { a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}"))) } catch (_: Exception) { }
                }.setNegativeButton("Cancel", null).show()
            return
        }
        val wait = AlertDialog.Builder(a).setTitle("Downloading update…").setMessage("Starting…").setCancelable(false).show()
        Thread {
            val f = File(File(a.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }, "fanaaru-shop-${r.build}.apk")
            val ok = try {
                val con = URL(r.url).openConnection() as HttpURLConnection
                con.instanceFollowRedirects = true; con.connectTimeout = 15000; con.readTimeout = 30000
                val total = con.contentLengthLong
                con.inputStream.use { inp -> f.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024); var n: Int; var done = 0L; var last = 0L
                    while (inp.read(buf).also { n = it } > 0) {
                        out.write(buf, 0, n); done += n
                        if (done - last > 300_000) { last = done
                            val msg = if (total > 0) "${done * 100 / total}% of ${total / 1_000_000} MB" else "${done / 1_000_000} MB"
                            a.runOnUiThread { wait.setMessage(msg) } }
                    }
                } }
                total <= 0 || f.length() == total
            } catch (_: Exception) { false }
            a.runOnUiThread {
                wait.dismiss()
                if (!ok) { Toast.makeText(a, "Download failed. Check the internet and try again.", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                val uri = FileProvider.getUriForFile(a, "${a.packageName}.files", f)
                try {
                    a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) { Toast.makeText(a, "Could not open the installer.", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    /** For the staff phone's background service: a notification instead of a dialog. */
    fun notifyIfNewer(c: Context) {
        if (!due(c, 12)) return
        Thread {
            val r = newer(c) ?: return@Thread
            val nm = c.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CH) == null) nm.createNotificationChannel(NotificationChannel(CH, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(c, 11, Intent(c, MainActivity::class.java).putExtra("update", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(11, NotificationCompat.Builder(c, CH).setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Fanaaru Shop update available").setContentText("Tap to update to build ${r.build}")
                .setAutoCancel(true).setContentIntent(open).build())
        }.start()
    }
}
