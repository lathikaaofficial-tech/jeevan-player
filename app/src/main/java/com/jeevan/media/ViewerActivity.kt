package com.jeevan.media

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.*
import android.widget.*
import coil.load
import kotlin.math.abs

class ViewerActivity : Activity() {
    private lateinit var iv: ImageView
    private lateinit var favBtn: Button
    private var idx = 0
    private var scale = 1f
    private var slide = false
    private val h = Handler(Looper.getMainLooper())
    private val ld by lazy { loader(this) }
    private val next = object : Runnable { override fun run() { if (slide) { go(1); h.postDelayed(this, 3000) } } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        idx = Shared.index
        iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        favBtn = tbtn("♡") { toggleFav() }
        val bar = hrow(favBtn, tbtn("Share") { share() }, tbtn("▶") { slide = !slide; if (slide) h.postDelayed(next, 3000) }, tbtn("⋮") { more() }, tbtn("✕") { finish() })
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(iv, FrameLayout.LayoutParams(-1, -1))
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = dp(16) })
        setContentView(root)
        val sg = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                scale = (scale * d.scaleFactor).coerceIn(1f, 4f); iv.scaleX = scale; iv.scaleY = scale; return true
            }
        })
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float): Boolean {
                if (scale > 1f || abs(vx) < 800) return false
                go(if (vx < 0) 1 else -1); return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean { scale = if (scale > 1f) 1f else 2f; iv.scaleX = scale; iv.scaleY = scale; return true }
        })
        iv.setOnTouchListener { _, e -> sg.onTouchEvent(e); if (!sg.isInProgress) gd.onTouchEvent(e); true }
        show()
    }

    private fun favs() = (getSharedPreferences("jm", 0).getStringSet("fav", emptySet()) ?: emptySet()).toMutableSet()
    private fun go(d: Int) { idx = (idx + d + Shared.list.size) % Shared.list.size; show() }
    private fun show() {
        scale = 1f; iv.scaleX = 1f; iv.scaleY = 1f
        iv.load(Shared.list[idx].uri, ld)
        favBtn.text = if (favs().contains(Shared.list[idx].id.toString())) "♥" else "♡"
    }
    private fun toggleFav() {
        val f = favs(); val k = Shared.list[idx].id.toString()
        if (!f.remove(k)) f.add(k)
        getSharedPreferences("jm", 0).edit().putStringSet("fav", f).apply(); show()
    }
    private fun more() {
        val m = Shared.list[idx]
        AlertDialog.Builder(this).setItems(arrayOf("Edit", "Copy to album", "Move to album", "Move to trash")) { _, w ->
            when (w) {
                0 -> startActivity(Intent(this, EditActivity::class.java).putExtra("uri", m.uri.toString()))
                1 -> askText("Copy to album") { copyToAlbum(this, m, it) }
                2 -> askText("Move to album") { if (copyToAlbum(this, m, it) != null) trashRequest(listOf(m.uri), true, 9) }
                else -> trashRequest(listOf(m.uri), true, 9)
            }
        }.show()
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(r: Int, res: Int, d: Intent?) { if (r == 9 && res == RESULT_OK) finish() }

    private fun share() {
        val i = Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, Shared.list[idx].uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "Share photo"))
    }
    override fun onDestroy() { slide = false; h.removeCallbacksAndMessages(null); super.onDestroy() }
}
