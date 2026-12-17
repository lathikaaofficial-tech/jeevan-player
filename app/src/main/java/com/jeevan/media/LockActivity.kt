package com.jeevan.media

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** App lock state. The lock uses the same PIN as the private vault. */
object AppLock {
    var unlocked = false
    private var started = 0
    private var leftAt = 0L

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("jm", Context.MODE_PRIVATE)
    fun enabled(c: Context) = prefs(c).getBoolean("app_lock", false)
    fun setEnabled(c: Context, on: Boolean) { prefs(c).edit().putBoolean("app_lock", on).apply() }
    fun delaySec(c: Context) = prefs(c).getInt("lock_delay", 30)

    /** Called by every screen when it becomes visible. Locks again after the app was away for longer than the chosen time. */
    fun onStart(a: Activity) {
        val fresh = started == 0
        started++
        val now = SystemClock.elapsedRealtime()
        if (fresh && unlocked && now - leftAt > delaySec(a) * 1000L) unlocked = false
        if (enabled(a) && !unlocked && a !is LockActivity) {
            a.startActivity(Intent(a, LockActivity::class.java))
            a.overridePendingTransition(0, 0)
        }
    }

    fun onStop() {
        started--
        if (started <= 0) { started = 0; leftAt = SystemClock.elapsedRealtime() }
    }
}

/** PIN pad (with fingerprint if the vault uses it). Shown over the app while it is locked, or to create the PIN when turning the lock on. */
class LockActivity : BaseActivity() {
    private lateinit var root: FrameLayout
    private var wrong = 0
    private var lockedUntil = 0L
    private val setupMode by lazy { intent.getBooleanExtra("setup", false) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        root = FrameLayout(this).apply { background = pal.backdrop() }
        setContentView(root)
        if (setupMode) create() else unlock()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (setupMode) { setResult(RESULT_CANCELED); finish() } else moveTaskToBack(true)
    }

    private fun swap(v: View) { root.removeAllViews(); root.addView(v, FrameLayout.LayoutParams(-1, -1)) }

    private fun done() {
        AppLock.unlocked = true
        finish()
        overridePendingTransition(0, 0)
    }

    private fun create() {
        swap(pad("Create a PIN", "4 to 8 digits. It is also the PIN of your private vault. There is no way to recover it.", false) { first ->
            swap(pad("Confirm your PIN", "Enter the same PIN again.", false) { second ->
                if (first != second) { toast("The PINs didn't match"); create() }
                else {
                    Vault.setPin(this, first)
                    AppLock.setEnabled(this, true)
                    AppLock.unlocked = true
                    setResult(RESULT_OK); finish()
                }
            })
        })
    }

    private fun unlock() {
        val bio = Vault.bioOn(this) && Build.VERSION.SDK_INT >= 28
        swap(pad("Jeevan Ai is locked", "Enter your PIN", bio) { pin ->
            val now = SystemClock.elapsedRealtime()
            if (now < lockedUntil) { toast("Too many tries. Wait ${(lockedUntil - now) / 1000 + 1} seconds"); return@pad }
            if (Vault.check(this, pin)) { wrong = 0; done() }
            else {
                wrong++
                if (wrong >= 5) { lockedUntil = now + 30_000; wrong = 0; toast("Too many tries. Wait 30 seconds") } else toast("Wrong PIN")
            }
        })
        if (bio) biometric()
    }

    private fun biometric() {
        if (Build.VERSION.SDK_INT < 28) return
        try {
            val prompt = android.hardware.biometrics.BiometricPrompt.Builder(this)
                .setTitle("Unlock Jeevan Ai")
                .setNegativeButton("Use PIN", mainExecutor) { _, _ -> }
                .build()
            prompt.authenticate(CancellationSignal(), mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { done() }
            })
        } catch (e: Exception) { }
    }

    private fun pad(title: String, sub: String, bio: Boolean, onDone: (String) -> Unit): View {
        val p = pal
        val pin = StringBuilder()
        val dots = LinearLayout(this).apply { gravity = Gravity.CENTER }
        fun redraw() {
            dots.removeAllViews()
            for (i in 0 until maxOf(4, pin.length)) {
                dots.addView(View(this).apply { background = ovalShape(if (i < pin.length) p.accent else p.surface2) },
                    LinearLayout.LayoutParams(dp(14), dp(14)).apply { setMargins(dp(7), 0, dp(7), 0) })
            }
        }
        fun key(label: String, onTap: () -> Unit): TextView = tv(label, 24f, p.text, 1).apply {
            gravity = Gravity.CENTER; isClickable = true
            background = rbg(p.surface, dpf(36f), p.ripple, p.edge)
            setOnClickListener { onTap() }
        }
        fun lp() = LinearLayout.LayoutParams(dp(72), dp(72)).apply { setMargins(dp(10), dp(6), dp(10), dp(6)) }
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9")).forEach { r ->
            val row = LinearLayout(this)
            r.forEach { dgt -> row.addView(key(dgt) { if (pin.length < 8) { pin.append(dgt); redraw() } }, lp()) }
            grid.addView(row)
        }
        val last = LinearLayout(this)
        last.addView(if (bio) key("Finger") { biometric() }.apply { textSize = 13f } else View(this), lp())
        last.addView(key("0") { if (pin.length < 8) { pin.append("0"); redraw() } }, lp())
        last.addView(key("Del") { if (pin.isNotEmpty()) { pin.deleteCharAt(pin.length - 1); redraw() } }.apply { textSize = 14f }, lp())
        grid.addView(last)
        redraw()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(64), dp(16), dp(16))
            addView(ico(R.drawable.ic_lock, p.accent, 36), LinearLayout.LayoutParams(dp(36), dp(36)))
            addView(tv(title, 22f, p.text, 2).apply { setPadding(0, dp(14), 0, dp(4)) })
            addView(tv(sub, 13.5f, p.dim).apply { gravity = Gravity.CENTER; setPadding(dp(24), 0, dp(24), dp(20)) })
            addView(dots, LinearLayout.LayoutParams(-2, dp(24)))
            addView(grid, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(20) })
            addView(textBtn("OK", p.onAccent, p.ripple, p.accent) {
                if (pin.length < 4) toast("Use at least 4 digits") else { val s = pin.toString(); pin.setLength(0); redraw(); onDone(s) }
            }, LinearLayout.LayoutParams(dp(180), dp(48)).apply { topMargin = dp(18) })
        }
    }
}
