package mv.fanaaru.bmlalerts

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.provider.MediaStore
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.core.content.FileProvider
import java.io.File
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import android.print.PrintAttributes
import android.print.PrintManager

/** The shop portal, inside the app. The same website as ibrahimmohamed-hub.github.io/fanaaru-shop. */
class MainActivity : Activity() {
    companion object {
        const val PORTAL = "https://ibrahimmohamed-hub.github.io/fanaaru-shop/"
        /** Always fetch the newest portal: a new query string skips GitHub's 10-minute cache. */
        fun fresh(hash: String = "") = PORTAL + "?t=" + System.currentTimeMillis() + hash
        private val OWN_HOSTS = listOf("ibrahimmohamed-hub.github.io", "fanaaru-shop.firebaseapp.com")
    }

    private lateinit var web: WebView
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var cameraUri: Uri? = null
    private var cameraFile: File? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.title = "Fanaaru Shop"
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#fbfaf7"))
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
        }
        web.addJavascriptInterface(Bridge(), "Android")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (u.scheme == "https" && u.host in OWN_HOSTS) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) { }
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = cb
                val pick = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "application/pdf"))
                val extras = mutableListOf<Intent>()
                try {
                    File(cacheDir, "camera").listFiles()?.forEach { it.delete() }
                    val f = File.createTempFile("invoice_", ".jpg", File(cacheDir, "camera").apply { mkdirs() })
                    cameraFile = f
                    cameraUri = FileProvider.getUriForFile(this@MainActivity, "$packageName.files", f)
                    extras += Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, cameraUri)
                        .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) { cameraUri = null }
                val chooser = Intent.createChooser(pick, "Invoice photo or PDF").putExtra(Intent.EXTRA_INITIAL_INTENTS, extras.toTypedArray())
                return try { @Suppress("DEPRECATION") startActivityForResult(chooser, 7); true }
                catch (_: Exception) { fileCallback = null; false }
            }
        }
        setContentView(web)
        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl(fresh(intent.getStringExtra("hash") ?: ""))
        Updater.check(this, intent.getBooleanExtra("update", false))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 7) return
        val cb = fileCallback ?: return
        fileCallback = null
        val picked = data?.data
        val result: Array<Uri>? = when {
            resultCode != RESULT_OK -> null
            picked != null -> arrayOf(picked)
            cameraUri != null && (cameraFile?.length() ?: 0L) > 0L -> arrayOf(cameraUri!!)
            else -> null
        }
        cb.onReceiveValue(result)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra("hash")?.let { web.loadUrl(fresh(it)) }
        if (intent.getBooleanExtra("update", false)) Updater.check(this, true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, "BML alerts setup")
        menu.add(0, 2, 1, "Reload")
        menu.add(0, 3, 2, "Open in browser")
        menu.add(0, 4, 3, "Check for app update")
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            1 -> startActivity(Intent(this, AlertsActivity::class.java))
            2 -> { web.clearCache(true); web.loadUrl(fresh(Uri.parse(web.url ?: PORTAL).fragment?.let { "#$it" } ?: "")) }
            4 -> Updater.check(this, true)
            3 -> try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web.url ?: PORTAL))) } catch (_: Exception) { }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    /** Lets the portal share and copy slips on the phone. */
    private var printView: WebView? = null

    inner class Bridge {
        @JavascriptInterface
        fun share(text: String) {
            runOnUiThread {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                startActivity(Intent.createChooser(send, "Send slip"))
            }
        }

        /** Quotations and invoices: Android's print screen, which can also "Save as PDF". */
        @JavascriptInterface
        fun print(html: String, title: String) {
            runOnUiThread {
                val w = WebView(this@MainActivity)
                printView = w
                w.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        val pm = getSystemService(PRINT_SERVICE) as PrintManager
                        pm.print(title, view.createPrintDocumentAdapter(title),
                            PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
                    }
                }
                w.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
            }
        }

        @JavascriptInterface
        fun copy(text: String) {
            runOnUiThread {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Slip", text))
                Toast.makeText(this@MainActivity, "Copied", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // If Android stopped the BML alert reader, ask it to start again whenever the app is opened.
        if (androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)) BmlListener.rebind(this)
    }
}
