package mv.fanaaru.bmlalerts

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** The pop-up window shown when money arrives. Appears over other apps and on the lock screen. */
class PopupActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
        setFinishOnTouchOutside(false)
        val title = intent.getStringExtra("title") ?: "Money received"
        val text = intent.getStringExtra("text") ?: ""
        val auto = title.contains("→")

        val pad = (24 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = 18 * resources.displayMetrics.density }
        }
        box.addView(TextView(this).apply {
            this.text = if (auto) "BML payment recorded" else "BML payment received"
            textSize = 14f; setTextColor(Color.parseColor("#5B1A46")); setTypeface(typeface, Typeface.BOLD)
        })
        box.addView(TextView(this).apply {
            this.text = title; textSize = 22f; setTextColor(Color.parseColor("#1D1520"))
            setTypeface(typeface, Typeface.BOLD); setPadding(0, pad / 3, 0, pad / 3)
        })
        box.addView(TextView(this).apply { this.text = text; textSize = 16f; setTextColor(Color.parseColor("#4A3F4C")) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, pad, 0, 0) }
        row.addView(Button(this).apply { this.text = "OK"; isAllCaps = false; setOnClickListener { finish() } })
        row.addView(Button(this).apply {
            this.text = if (auto) "Open" else "Match it"; isAllCaps = false
            setOnClickListener {
                startActivity(Intent(this@PopupActivity, MainActivity::class.java).putExtra("hash", "#bml")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                finish()
            }
        })
        box.addView(row)
        setContentView(box)
        window.setLayout((resources.displayMetrics.widthPixels * 0.88).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
    }
}
