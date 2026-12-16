package com.jeevan.media

import android.app.Dialog
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.MediaStore
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.Executors

/** Encrypted photo storage inside the app. Files use AES-256-GCM with a key held in the Android Keystore. */
object Vault {
    class Entry(val id: String, val name: String)

    private fun prefs(c: Context) = c.getSharedPreferences("vault", 0)
    fun hasPin(c: Context) = prefs(c).getString("hash", null) != null
    fun bioOn(c: Context) = prefs(c).getBoolean("bio", false)
    fun setBio(c: Context, on: Boolean) { prefs(c).edit().putBoolean("bio", on).apply() }

    private fun hash(salt: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray()).joinToString("") { "%02x".format(it) }

    fun setPin(c: Context, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        prefs(c).edit().putString("salt", salt).putString("hash", hash(salt, pin)).apply()
    }

    fun check(c: Context, pin: String): Boolean {
        val p = prefs(c)
        return hash(p.getString("salt", "") ?: "", pin) == p.getString("hash", null)
    }

    private fun dir(c: Context) = File(c.filesDir, "vault").apply { mkdirs() }
    /** AES-256 key that lives in the Android Keystore and never leaves it. */
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("jm_vault", null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(KeyGenParameterSpec.Builder("jm_vault", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return kg.generateKey()
    }

    /** File layout: 12-byte IV, then AES-GCM ciphertext. */
    private fun encOut(f: File): OutputStream {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key())
        val fos = FileOutputStream(f); fos.write(c.iv)
        return CipherOutputStream(fos, c)
    }

    private fun encIn(f: File): InputStream {
        val fis = FileInputStream(f)
        val iv = ByteArray(12); DataInputStream(fis).readFully(iv)
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return CipherInputStream(fis, c)
    }
    private fun file(c: Context, e: Entry) = File(dir(c), e.id + ".enc")

    fun list(c: Context): List<Entry> = (prefs(c).getString("idx", "") ?: "").lines().filter { it.contains("|") }
        .map { Entry(it.substringBefore('|'), it.substringAfter('|')) }

    private fun saveList(c: Context, l: List<Entry>) { prefs(c).edit().putString("idx", l.joinToString("\n") { it.id + "|" + it.name }).apply() }

    fun add(c: Context, uri: android.net.Uri, name: String): Boolean {
        val e = Entry(UUID.randomUUID().toString(), name.replace("|", "_").replace("\n", " "))
        val f = file(c, e)
        return try {
            c.contentResolver.openInputStream(uri)?.use { input -> encOut(f).use { out -> input.copyTo(out) } } ?: return false
            saveList(c, list(c) + e)
            true
        } catch (x: Exception) { f.delete(); false }
    }

    fun bitmap(c: Context, e: Entry, maxSide: Int): Bitmap? {
        val f = file(c, e)
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            encIn(f).use { BitmapFactory.decodeStream(it, null, o) }
            var s = 1
            while (o.outWidth / (s * 2) >= maxSide || o.outHeight / (s * 2) >= maxSide) s *= 2
            encIn(f).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
        } catch (x: Throwable) { null }
    }

    fun remove(c: Context, e: Entry) { file(c, e).delete(); saveList(c, list(c).filter { it.id != e.id }) }

    /** Decrypts back into Pictures/JeevanMedia, then deletes the vault copy. */
    fun restore(c: Context, e: Entry): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val lower = e.name.lowercase()
        val mime = when { lower.endsWith(".png") -> "image/png"; lower.endsWith(".webp") -> "image/webp"; lower.endsWith(".gif") -> "image/gif"; else -> "image/jpeg" }
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, e.name); put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/JeevanMedia"); put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val u = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
        return try {
            encIn(file(c, e)).use { input -> c.contentResolver.openOutputStream(u)?.use { input.copyTo(it) } ?: throw IllegalStateException() }
            c.contentResolver.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            remove(c, e)
            true
        } catch (x: Exception) { try { c.contentResolver.delete(u, null, null) } catch (y: Exception) { }; false }
    }
}

/** PIN pad, optional fingerprint, then a grid of the encrypted photos. Locks again whenever you leave. */
class VaultActivity : BaseActivity() {
    private lateinit var root: FrameLayout
    private val pool = Executors.newFixedThreadPool(2)
    private val cache = object : LruCache<String, Bitmap>(80) {}
    private var wrong = 0
    private var lockedUntil = 0L
    private var authBusy = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        root = FrameLayout(this).apply { background = pal.backdrop() }
        setContentView(root)
        if (!Vault.hasPin(this)) setup() else lock()
    }

    override fun onStop() { super.onStop(); if (!authBusy && !isChangingConfigurations) finish() }
    override fun onDestroy() { pool.shutdownNow(); super.onDestroy() }

    private fun swap(v: View) { root.removeAllViews(); root.addView(v, FrameLayout.LayoutParams(-1, -1)) }

    // ---------- PIN pad ----------
    private fun pinScreen(title: String, sub: String, bio: Boolean, onDone: (String) -> Unit): View {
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
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val labels = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"))
        labels.forEach { r ->
            val row = LinearLayout(this)
            r.forEach { d -> row.addView(key(d) { if (pin.length < 8) { pin.append(d); redraw() } }, LinearLayout.LayoutParams(dp(72), dp(72)).apply { setMargins(dp(10), dp(6), dp(10), dp(6)) }) }
            grid.addView(row)
        }
        val last = LinearLayout(this)
        last.addView(if (bio) key("Finger") { biometric() }.apply { textSize = 13f } else View(this), LinearLayout.LayoutParams(dp(72), dp(72)).apply { setMargins(dp(10), dp(6), dp(10), dp(6)) })
        last.addView(key("0") { if (pin.length < 8) { pin.append("0"); redraw() } }, LinearLayout.LayoutParams(dp(72), dp(72)).apply { setMargins(dp(10), dp(6), dp(10), dp(6)) })
        last.addView(key("Del") { if (pin.isNotEmpty()) { pin.deleteCharAt(pin.length - 1); redraw() } }.apply { textSize = 14f },
            LinearLayout.LayoutParams(dp(72), dp(72)).apply { setMargins(dp(10), dp(6), dp(10), dp(6)) })
        grid.addView(last)
        redraw()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(24), dp(16), dp(16))
            addView(LinearLayout(this@VaultActivity).apply { addView(ibtn(R.drawable.ic_back, p.text, p.ripple, "Back") { finish() }) }, LinearLayout.LayoutParams(-1, -2))
            addView(ico(R.drawable.ic_lock, p.accent, 36), LinearLayout.LayoutParams(dp(36), dp(36)).apply { topMargin = dp(24) })
            addView(tv(title, 22f, p.text, 2).apply { setPadding(0, dp(14), 0, dp(4)) })
            addView(tv(sub, 13.5f, p.dim).apply { gravity = Gravity.CENTER; setPadding(dp(24), 0, dp(24), dp(20)) })
            addView(dots, LinearLayout.LayoutParams(-2, dp(24)))
            addView(grid, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(20) })
            addView(textBtn("OK", p.onAccent, p.ripple, p.accent) {
                if (pin.length < 4) toast("Use at least 4 digits") else { val s = pin.toString(); pin.setLength(0); redraw(); onDone(s) }
            }, LinearLayout.LayoutParams(dp(180), dp(48)).apply { topMargin = dp(18) })
        }
    }

    private fun setup() {
        swap(pinScreen("Create a PIN", "4 to 8 digits. You'll need it to open the vault. There is no way to recover it.", false) { first ->
            swap(pinScreen("Confirm your PIN", "Enter the same PIN again.", false) { second ->
                if (first != second) { toast("The PINs didn't match"); setup() }
                else {
                    Vault.setPin(this, first)
                    content()
                    if (Build.VERSION.SDK_INT >= 28) confirm("Use fingerprint too?", "You can unlock with your fingerprint or face instead of typing the PIN. The PIN always works.", "Turn on") {
                        Vault.setBio(this, true)
                    }
                }
            })
        })
    }

    private fun lock() {
        val bio = Vault.bioOn(this) && Build.VERSION.SDK_INT >= 28
        swap(pinScreen("Private vault", "Enter your PIN", bio) { pin ->
            val now = System.currentTimeMillis()
            if (now < lockedUntil) { toast("Too many tries. Wait ${(lockedUntil - now) / 1000 + 1} seconds"); return@pinScreen }
            if (Vault.check(this, pin)) { wrong = 0; content() }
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
            authBusy = true
            val prompt = android.hardware.biometrics.BiometricPrompt.Builder(this)
                .setTitle("Unlock vault")
                .setNegativeButton("Use PIN", mainExecutor) { _, _ -> authBusy = false }
                .build()
            prompt.authenticate(CancellationSignal(), mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { authBusy = false; content() }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) { authBusy = false }
            })
        } catch (e: Exception) { authBusy = false }
    }

    // ---------- contents ----------
    private fun content() {
        val p = pal
        val items = Vault.list(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, dp(8), dp(24)) }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(4))
            addView(ibtn(R.drawable.ic_back, p.text, p.ripple, "Back") { finish() })
            addView(tv("Private vault", 22f, p.text, 2), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            addView(ibtn(R.drawable.ic_more, p.text, p.ripple, "More") { vaultMenu() })
        }
        if (items.isEmpty()) {
            col.addView(tv("Nothing here yet.\nIn Gallery, select photos and choose \"Move to private vault\".", 15f, p.dim).apply {
                gravity = Gravity.CENTER; setPadding(dp(32), dp(80), dp(32), 0); setLineSpacing(0f, 1.2f)
            })
        } else {
            val cols = 3
            val cell = (resources.displayMetrics.widthPixels - dp(16) - dp(6) * cols * 2) / cols
            items.chunked(cols).forEach { rowItems ->
                val row = LinearLayout(this)
                rowItems.forEach { e ->
                    val iv = ImageView(this).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(p.surface2); clipRound(dpf(14f)); tag = e.id
                        isClickable = true; setOnClickListener { open(e) }
                    }
                    row.addView(iv, LinearLayout.LayoutParams(cell, cell).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) })
                    val hit = cache.get(e.id)
                    if (hit != null) iv.setImageBitmap(hit) else pool.execute {
                        val bmp = Vault.bitmap(this, e, 320)
                        if (bmp != null) { cache.put(e.id, bmp); runOnUiThread { if (iv.tag == e.id) iv.setImageBitmap(bmp) } }
                    }
                }
                col.addView(row)
            }
        }
        swap(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop()
            addView(top, LinearLayout.LayoutParams(-1, dp(56)))
            addView(ScrollView(this@VaultActivity).apply { isVerticalScrollBarEnabled = false; addView(col) }, LinearLayout.LayoutParams(-1, 0, 1f))
        })
    }

    private fun vaultMenu() {
        val acts = ArrayList<Act>()
        acts.add(Act(R.drawable.ic_lock, "Change PIN") { setupChange() })
        if (Build.VERSION.SDK_INT >= 28) acts.add(Act(R.drawable.ic_check_circle, "Fingerprint unlock", false, Vault.bioOn(this)) {
            Vault.setBio(this, !Vault.bioOn(this)); toast(if (Vault.bioOn(this)) "Fingerprint unlock on" else "Fingerprint unlock off")
        })
        sheet("Vault settings", "", acts)
    }

    private fun setupChange() {
        swap(pinScreen("New PIN", "Choose a new 4 to 8 digit PIN.", false) { first ->
            swap(pinScreen("Confirm new PIN", "Enter it again.", false) { second ->
                if (first != second) { toast("The PINs didn't match"); content() } else { Vault.setPin(this, first); toast("PIN changed"); content() }
            })
        })
    }

    private fun open(e: Vault.Entry) {
        val p = pal
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(Color.BLACK) }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER; setBackgroundColor(0xCC000000.toInt()); setPadding(dp(8), dp(8), dp(8), dp(16))
            addView(textBtn("Close", Color.WHITE, 0x33FFFFFF, 0x22FFFFFF) { d.dismiss() }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(6), 0, dp(6), 0) })
            addView(textBtn("Restore", p.onAccent, p.ripple, p.accent) {
                Thread {
                    val ok = Vault.restore(this@VaultActivity, e)
                    runOnUiThread { if (ok) { toast("Restored to Pictures/JeevanMedia"); d.dismiss(); content() } else toast("Couldn't restore") }
                }.start()
            }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(6), 0, dp(6), 0) })
            addView(textBtn("Delete", 0xFFFF6B6B.toInt(), 0x33FF6B6B, 0x22FF6B6B) {
                confirm("Delete this photo forever?", "It's only stored in the vault, so it can't be recovered.", "Delete", true) {
                    Vault.remove(this@VaultActivity, e); d.dismiss(); content()
                }
            }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(6), 0, dp(6), 0) })
        }
        d.setContentView(FrameLayout(this).apply {
            addView(iv, FrameLayout.LayoutParams(-1, -1)); addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        })
        d.show()
        pool.execute { val bmp = Vault.bitmap(this, e, 2048); runOnUiThread { if (bmp != null) iv.setImageBitmap(bmp) else toast("Couldn't open this photo") } }
    }
}
