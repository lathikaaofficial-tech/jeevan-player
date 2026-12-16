package com.jeevan.media

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil.load
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Full-screen photo viewer: pinch/double-tap zoom, pan, swipe between photos, favourite, edit, share, delete. */
class ViewerActivity : BaseActivity() {
    private lateinit var iv: ImageView
    private lateinit var touch: View
    private lateinit var top: View
    private lateinit var bottom: View
    private lateinit var countTv: TextView
    private lateinit var favBtn: ImageView
    private var items = ArrayList<Media>()
    private var idx = 0
    private var scale = 1f
    private var barsOn = true
    private var slide = false
    private var dragX = 0f
    private var swiping = false
    private var committed = false
    private val h = Handler(Looper.getMainLooper())
    private val ld by lazy { loader(this) }
    private val store by lazy { Store(this) }
    private val next = object : Runnable {
        override fun run() { if (slide) { step(1); h.postDelayed(this, Theme.slideSec(this@ViewerActivity) * 1000L) } }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        items = ArrayList(Shared.list)
        if (items.isEmpty()) { finish(); return }
        idx = Shared.index.coerceIn(0, items.size - 1)
        // always a dark viewer, whatever the app theme
        window.statusBarColor = Color.BLACK; window.navigationBarColor = Color.BLACK
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = 0

        iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        touch = View(this)
        fun wbtn(res: Int, desc: String, onClick: () -> Unit) = ibtn(res, Color.WHITE, 0x33FFFFFF, desc, 46, 11, 0, onClick)
        fun scrim(topSide: Boolean) = GradientDrawable(
            if (topSide) GradientDrawable.Orientation.TOP_BOTTOM else GradientDrawable.Orientation.BOTTOM_TOP,
            intArrayOf(0xB3000000.toInt(), 0)
        )

        countTv = tv("", 15f, Color.WHITE, 1)
        top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = scrim(true); setPadding(dp(8), dp(6), dp(8), dp(28))
            addView(wbtn(R.drawable.ic_back, "Back") { finish() })
            addView(countTv, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            addView(wbtn(R.drawable.ic_info, "Details") { details() })
        }
        favBtn = wbtn(R.drawable.ic_heart_o, "Favorite") { toggleFav() }
        fun cell(v: View) = LinearLayout(this).apply { gravity = Gravity.CENTER; addView(v) }
        bottom = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = scrim(false); setPadding(dp(8), dp(28), dp(8), dp(10))
            addView(cell(favBtn), LinearLayout.LayoutParams(0, -2, 1f))
            addView(cell(wbtn(R.drawable.ic_edit, "Edit") { edit() }), LinearLayout.LayoutParams(0, -2, 1f))
            addView(cell(wbtn(R.drawable.ic_share, "Share") { shareMedia(listOf(items[idx]), K_IMAGE) }), LinearLayout.LayoutParams(0, -2, 1f))
            addView(cell(wbtn(R.drawable.ic_delete, "Delete") { delete() }), LinearLayout.LayoutParams(0, -2, 1f))
            addView(cell(wbtn(R.drawable.ic_more, "More") { more() }), LinearLayout.LayoutParams(0, -2, 1f))
        }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(iv, FrameLayout.LayoutParams(-1, -1))
        root.addView(touch, FrameLayout.LayoutParams(-1, -1))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)

        val sg = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean { applyScale(scale * d.scaleFactor); return true }
        })
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (scale > 1.02f) {
                    val mx = iv.width * (scale - 1) / 2; val my = iv.height * (scale - 1) / 2
                    iv.translationX = (iv.translationX - dx).coerceIn(-mx, mx)
                    iv.translationY = (iv.translationY - dy).coerceIn(-my, my)
                    return true
                }
                if (swiping || abs(dx) > abs(dy)) {
                    swiping = true
                    dragX -= dx
                    iv.translationX = dragX
                    iv.alpha = 1f - min(abs(dragX) / iv.width, 0.5f)
                }
                return true
            }

            override fun onFling(a: MotionEvent?, b2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (scale > 1.02f || abs(vx) < 900 || abs(vx) < abs(vy)) return false
                committed = true; swiping = false
                commit(if (vx < 0) 1 else -1)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean { zoomTo(if (scale > 1.02f) 1f else 2.5f); return true }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (slide) { stopSlide(); return true }
                bars(!barsOn); return true
            }
        })
        touch.setOnTouchListener { _, e ->
            sg.onTouchEvent(e)
            if (!sg.isInProgress) gd.onTouchEvent(e)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) settle()
            true
        }
        show()
    }

    // ---------- showing photos ----------
    private fun show() {
        scale = 1f; dragX = 0f
        iv.animate().cancel()
        iv.scaleX = 1f; iv.scaleY = 1f; iv.translationX = 0f; iv.translationY = 0f; iv.alpha = 1f
        val m = items[idx]
        iv.load(m.uri, ld) { size(2600) }
        countTv.text = "${idx + 1} / ${items.size}"
        favBtn.setImageResource(if (store.favs().contains(m.id.toString())) R.drawable.ic_heart else R.drawable.ic_heart_o)
        favBtn.setColorFilter(if (store.favs().contains(m.id.toString())) RED else Color.WHITE)
    }

    private fun step(d: Int) {
        if (items.size <= 1) return
        if (slide && Theme.anim(this)) {
            iv.animate().alpha(0f).setDuration(220).withEndAction { idx = (idx + d + items.size) % items.size; show(); iv.alpha = 0f; iv.animate().alpha(1f).setDuration(260).start() }.start()
        } else { idx = (idx + d + items.size) % items.size; show() }
    }

    /** Slide the current photo away and bring the next one in from the other side. */
    private fun commit(d: Int) {
        if (items.size <= 1) { iv.animate().translationX(0f).alpha(1f).setDuration(200).start(); return }
        val w = iv.width.toFloat()
        if (!Theme.anim(this)) { idx = (idx + d + items.size) % items.size; show(); return }
        iv.animate().translationX(-d * w).alpha(0f).setDuration(170).withEndAction {
            idx = (idx + d + items.size) % items.size
            show()
            iv.translationX = d * w; iv.alpha = 0f
            iv.animate().translationX(0f).alpha(1f).setDuration(220).start()
        }.start()
    }

    private fun settle() {
        if (swiping) {
            swiping = false
            if (abs(dragX) > iv.width * 0.22f) commit(if (dragX < 0) 1 else -1)
            else iv.animate().translationX(0f).alpha(1f).setDuration(200).start()
            dragX = 0f
        }
        committed = false
        if (scale < 1f) zoomTo(1f)
    }

    private fun applyScale(s: Float) {
        scale = s.coerceIn(0.9f, 5f)
        iv.scaleX = scale; iv.scaleY = scale
        if (scale <= 1f) { iv.translationX = 0f; iv.translationY = 0f }
    }

    private fun zoomTo(target: Float) {
        scale = target
        if (!Theme.anim(this)) { iv.scaleX = target; iv.scaleY = target; if (target == 1f) { iv.translationX = 0f; iv.translationY = 0f }; return }
        val a = iv.animate().scaleX(target).scaleY(target).setDuration(220)
        if (target == 1f) a.translationX(0f).translationY(0f)
        a.start()
    }

    private fun bars(on: Boolean) {
        barsOn = on
        top.vis(on); bottom.vis(on)
    }

    // ---------- actions ----------
    private fun toggleFav() {
        val m = items[idx]
        val isFav = store.favs().contains(m.id.toString())
        store.setFavs(listOf(m.id), !isFav)
        show2()
        favBtn.bounce()
    }

    private fun show2() {
        val m = items[idx]
        val f = store.favs().contains(m.id.toString())
        favBtn.setImageResource(if (f) R.drawable.ic_heart else R.drawable.ic_heart_o)
        favBtn.setColorFilter(if (f) RED else Color.WHITE)
    }

    private fun edit() { open(Intent(this, EditActivity::class.java).putExtra("uri", items[idx].uri.toString())) }

    private fun delete() {
        val m = items[idx]
        confirmDelete(listOf(m), !hasTrash) {
            trashItems(listOf(m)) {
                toast(if (hasTrash) "Moved to trash" else "Deleted")
                items.removeAt(idx)
                Shared.list = ArrayList(items)
                if (items.isEmpty()) finish() else { idx = min(idx, items.size - 1); show() }
            }
        }
    }

    private fun exifOf(m: Media): android.media.ExifInterface? {
        fun open(u: android.net.Uri) = contentResolver.openInputStream(u)?.use { android.media.ExifInterface(it) }
        return try {
            open(if (Build.VERSION.SDK_INT >= 29) android.provider.MediaStore.setRequireOriginal(m.uri) else m.uri)
        } catch (e: Exception) {
            try { open(m.uri) } catch (x: Exception) { null }
        }
    }

    private fun details() {
        val m = items[idx]
        val date = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(m.added * 1000))
        val sb = StringBuilder("Album: ${m.bucket}\nSize: ${fmtSize(m.size)}\nAdded: $date")
        val ex = exifOf(m)
        if (ex != null) {
            fun s(t: String) = ex.getAttribute(t)?.trim().takeUnless { it.isNullOrEmpty() }
            val w = ex.getAttributeInt(android.media.ExifInterface.TAG_IMAGE_WIDTH, 0)
            val h = ex.getAttributeInt(android.media.ExifInterface.TAG_IMAGE_LENGTH, 0)
            if (w > 0 && h > 0) sb.append("\nResolution: $w × $h  (${"%.1f".format(w * h / 1_000_000f)} MP)")
            s(android.media.ExifInterface.TAG_DATETIME_ORIGINAL)?.let { sb.append("\nTaken: $it") }
            val cam = listOfNotNull(s(android.media.ExifInterface.TAG_MAKE), s(android.media.ExifInterface.TAG_MODEL)).joinToString(" ")
            if (cam.isNotEmpty()) sb.append("\nCamera: $cam")
            val fn = ex.getAttributeDouble(android.media.ExifInterface.TAG_F_NUMBER, 0.0)
            val et = ex.getAttributeDouble(android.media.ExifInterface.TAG_EXPOSURE_TIME, 0.0)
            val iso = ex.getAttributeInt("ISOSpeedRatings", 0)
            val fl = ex.getAttributeDouble(android.media.ExifInterface.TAG_FOCAL_LENGTH, 0.0)
            val parts = ArrayList<String>()
            if (fn > 0) parts.add("f/" + "%.1f".format(fn))
            if (et > 0) parts.add(if (et < 1) "1/" + Math.round(1 / et) + " s" else "%.1f s".format(et))
            if (iso > 0) parts.add("ISO $iso")
            if (fl > 0) parts.add("%.0f mm".format(fl))
            if (parts.isNotEmpty()) sb.append("\nExposure: " + parts.joinToString("  ·  "))
            val ll = FloatArray(2)
            if (ex.getLatLong(ll)) sb.append("\nLocation: %.5f, %.5f".format(ll[0], ll[1]))
        }
        message(m.name, sb.toString())
    }

    private fun showLocation() {
        if (Build.VERSION.SDK_INT >= 29 && checkSelfPermission(android.Manifest.permission.ACCESS_MEDIA_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            confirm("Allow location info?", "Photos hide where they were taken unless you allow this. Jeevan Ai reads it on your phone only.", "Allow") {
                requestPermissions(arrayOf(android.Manifest.permission.ACCESS_MEDIA_LOCATION), 12)
            }
            return
        }
        val ll = FloatArray(2)
        val ex = exifOf(items[idx])
        if (ex != null && ex.getLatLong(ll)) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:${ll[0]},${ll[1]}?q=${ll[0]},${ll[1]}")))
            } catch (e: Exception) { toast("No maps app found") }
        } else toast("This photo has no location saved")
    }

    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) {
        super.onRequestPermissionsResult(r, p, g)
        if (r == 12 && g.isNotEmpty() && g[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) showLocation()
    }

    private fun more() {
        val m = items[idx]
        sheet(m.name, "${idx + 1} of ${items.size}", listOf(
            Act(R.drawable.ic_slideshow, "Start slideshow") { startSlide() },
            Act(R.drawable.ic_photo, "Set as wallpaper or contact photo") {
                try {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(m.uri, "image/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra("mimeType", "image/*"), "Set as"))
                } catch (e: Exception) { toast("No app can do this") }
            },
            Act(R.drawable.ic_share, "Open with another app") {
                try {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(m.uri, "image/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open with"))
                } catch (e: Exception) { toast("No app can open this") }
            },
            Act(R.drawable.ic_info, "Show location on map") { showLocation() },
            Act(R.drawable.ic_copy, "Copy to album") { pickAlbum(m, false) },
            Act(R.drawable.ic_move, "Move to album") { pickAlbum(m, true) },
            Act(R.drawable.ic_rename, "Rename") {
                askText("Rename photo", "File name", m.name.substringBeforeLast('.'), "Rename") { n -> renameItem(m, n) { toast("Renamed") } }
            }
        ))
    }

    private fun pickAlbum(m: Media, move: Boolean) {
        val buckets = items.map { it.bucket }.distinct().sorted()
        val acts = ArrayList<Act>()
        fun doIt(album: String) {
            if (copyToAlbum(this, m, album) == null) { toast("Couldn't copy"); return }
            if (move) trashItems(listOf(m)) { toast("Moved to $album"); items.removeAt(idx); if (items.isEmpty()) finish() else { idx = min(idx, items.size - 1); show() } }
            else toast("Copied to $album")
        }
        acts.add(Act(R.drawable.ic_add, "New album") { askText("New album", "Album name", "", "Create") { n -> doIt(n) } })
        buckets.forEach { b -> acts.add(Act(R.drawable.ic_folder, b) { doIt(b) }) }
        sheet(if (move) "Move to album" else "Copy to album", "", acts)
    }

    private fun startSlide() {
        slide = true; bars(false)
        toast("Slideshow: tap to stop")
        h.postDelayed(next, Theme.slideSec(this) * 1000L)
    }

    private fun stopSlide() { slide = false; h.removeCallbacks(next); bars(true) }

    override fun onDestroy() { slide = false; h.removeCallbacksAndMessages(null); super.onDestroy() }
}
