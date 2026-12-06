package mv.fanaaru.bmlalerts

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AlertsActivity : Activity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val ui = CoroutineScope(Dispatchers.Main)
    private lateinit var status: TextView
    private lateinit var email: EditText
    private lateinit var pw: EditText
    private lateinit var signBtn: Button
    private lateinit var log: TextView
    private lateinit var pendingBtn: Button
    private lateinit var testOut: TextView
    private lateinit var watchBtn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 40, 40, 80) }
        fun text(s: String, size: Float = 16f, bold: Boolean = false) = TextView(this).apply {
            text = s; textSize = size; if (bold) setTypeface(typeface, Typeface.BOLD); setPadding(0, 18, 0, 6)
        }
        fun button(s: String, f: () -> Unit) = Button(this).apply { text = s; isAllCaps = false; setOnClickListener { f() } }

        col.addView(text("BML alerts setup", 24f, true))
        col.addView(text("Watches BML notifications on this phone and records money received straight onto the tailor job in the shop portal."))
        status = text("", 15f); col.addView(status)

        col.addView(text("1. Shop account", 18f, true))
        email = EditText(this).apply { hint = "Shop email"; inputType = InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        pw = EditText(this).apply { hint = "Password"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        signBtn = button("Sign in") { signInOrOut() }
        col.addView(email); col.addView(pw); col.addView(signBtn)

        col.addView(text("Staff phone", 18f, true))
        col.addView(text("Turn this on for a phone WITHOUT the BML app. It shows a pop-up for every transfer the shop receives.", 13f))
        watchBtn = button("") { TransferWatch.setEnabled(this, !TransferWatch.enabled(this)); refresh() }
        col.addView(watchBtn)

        col.addView(text("2. Permissions", 18f, true))
        col.addView(button("Allow notification access") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        col.addView(button("Allow this app's alerts") {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        })
        col.addView(button("Allow pop-up over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
        })
        if (Build.VERSION.SDK_INT >= 34) col.addView(button("Allow pop-up on the lock screen") {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:$packageName")))
        })
        col.addView(button("Test pop-up") {
            Alerts.show(this, "Fanaaru Tailors: 1.00 Rf received → NOL-012", "Test only, nothing was recorded. This is how a BML payment alert will look.")
        })
        col.addView(button("Keep running in the background (battery)") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        })

        col.addView(text("3. Apps to watch", 18f, true))
        col.addView(text("BML Mobile Banking is mv.com.bml.mib. Add more app IDs separated by commas, for example your SMS app.", 13f))
        val watch = EditText(this).apply { setText(Store.watchedText(this@AlertsActivity)) }
        col.addView(watch)
        col.addView(button("Save apps") { Store.setWatched(this, watch.text.toString()); refresh() })

        col.addView(text("Test the reader", 18f, true))
        col.addView(text("Paste a real BML alert to see what the app reads. Nothing is recorded.", 13f))
        val sample = EditText(this).apply { hint = "Paste alert text"; minLines = 3 }
        col.addView(sample)
        testOut = text("", 14f)
        col.addView(button("Check") {
            val p = Parser.parse(sample.text.toString())
            testOut.text = "Amount: ${Recorder.money(p.amount)}\nMoney in: ${if (p.credit) "yes" else "no"}\nSender: ${p.sender.ifEmpty { "—" }}\nReference: ${p.ref.ifEmpty { "—" }}\nJob number: ${p.jobNo.ifEmpty { "—" }}"
        })
        col.addView(testOut)

        pendingBtn = button("") { ui.launch { withContext(Dispatchers.IO) { Recorder.retryPending(this@AlertsActivity) }; refresh() } }
        col.addView(pendingBtn)

        col.addView(text("What the app saw", 18f, true))
        log = text("", 13f); col.addView(log)

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun signInOrOut() {
        if (auth.currentUser != null) { auth.signOut(); refresh(); return }
        val e = email.text.toString().trim(); val p = pw.text.toString()
        if (e.isEmpty() || p.isEmpty()) { status.text = "Enter the shop email and password."; return }
        signBtn.isEnabled = false
        auth.signInWithEmailAndPassword(e, p).addOnCompleteListener {
            signBtn.isEnabled = true; pw.setText("")
            if (!it.isSuccessful) status.text = "Sign-in failed: ${it.exception?.message}"
            else ui.launch { withContext(Dispatchers.IO) { Recorder.retryPending(this@AlertsActivity) }; refresh() }
            if (it.isSuccessful) { if (TransferWatch.enabled(this)) TransferWatch.setEnabled(this, true); refresh() }
        }
    }

    private fun refresh() {
        val user = auth.currentUser
        val listening = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        val alertsOk = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        status.text = listOf(
            if (user != null) "✓ Signed in as ${user.email}" else "✗ Not signed in",
            if (listening) "✓ Reading BML notifications" else "· Not reading BML notifications (fine on a staff phone)",
            if (alertsOk) "✓ Alerts allowed" else "✗ Alerts are blocked",
            if (Settings.canDrawOverlays(this)) "✓ Pop-up over other apps allowed" else "✗ Pop-up over other apps is off",
            if (TransferWatch.enabled(this)) "✓ Staff pop-ups on (this phone shows every transfer)" else "· Staff pop-ups off",
        ).joinToString("\n")
        email.visibility = if (user == null) View.VISIBLE else View.GONE
        pw.visibility = email.visibility
        signBtn.text = if (user == null) "Sign in" else "Sign out"
        watchBtn.text = if (TransferWatch.enabled(this)) "Transfer pop-ups ON (tap to turn off)" else "Turn on transfer pop-ups"
        val n = Store.pendingCount(this)
        pendingBtn.visibility = if (n > 0) View.VISIBLE else View.GONE
        pendingBtn.text = "Send $n waiting alert(s) now"
        log.text = Store.logs(this).joinToString("\n\n").ifEmpty { "Nothing yet." }
    }
}
