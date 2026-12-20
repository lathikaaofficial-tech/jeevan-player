package com.jeevan.media

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil.ImageLoader
import coil.decode.VideoFrameDecoder
import coil.load
import java.util.concurrent.Executors

const val K_AUDIO = 0
const val K_VIDEO = 1
const val K_IMAGE = 2

class Media(
    val id: Long, val uri: Uri, val name: String, val bucket: String, val dur: Long,
    val title: String = "", val artist: String = "", val album: String = "", val albumId: Long = 0L,
    val size: Long = 0L, val added: Long = 0L, val folder: String = ""
) {
    val label: String get() = if (title.isNotEmpty()) title else name
}

/** The list that is handed from a gallery / video list to the viewer / player. */
object Shared { var list: List<Media> = emptyList(); var index = 0 }

fun loader(c: Context) = ImageLoader.Builder(c).components { add(VideoFrameDecoder.Factory()) }.build()

fun artUri(albumId: Long): Uri = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)

fun audioUri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

fun queryMedia(c: Context, kind: Int, trashed: Boolean = false): List<Media> {
    if (trashed && Build.VERSION.SDK_INT < 30) return emptyList()
    val base = when (kind) {
        K_AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        K_VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    }
    val cols = when (kind) {
        K_AUDIO -> arrayOf("_id", "_display_name", "title", "artist", "album", "album_id", "duration", "_size", "date_added", if (Build.VERSION.SDK_INT >= 29) "relative_path" else "_data")
        K_VIDEO -> arrayOf("_id", "_display_name", "bucket_display_name", "duration", "_size", "date_added")
        else -> arrayOf("_id", "_display_name", "bucket_display_name", "_size", "date_added")
    }
    val out = ArrayList<Media>()
    val st = Store(c)
    try {
        val cur = if (trashed) {
            val b = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY) }
            c.contentResolver.query(base, cols, b, null)
        } else {
            c.contentResolver.query(
                base, cols, if (kind == K_AUDIO) "is_music != 0" else null, null,
                if (kind == K_AUDIO) "title COLLATE NOCASE" else "date_added DESC"
            )
        }
        cur?.use { q ->
            while (q.moveToNext()) {
                val id = q.getLong(0)
                val name = q.getString(1) ?: ""
                val uri = ContentUris.withAppendedId(base, id)
                when (kind) {
                    K_AUDIO -> {
                        var t = clean(q.getString(2), name.substringBeforeLast('.'))
                        var a = clean(q.getString(3), "Unknown artist")
                        st.meta(id)?.let { t = it.first; a = it.second }
                        val alb = st.metaAlbum(id) ?: clean(q.getString(4), "Unknown album")
                        val raw = q.getString(9) ?: ""
                        val folder = if (Build.VERSION.SDK_INT >= 29) raw.trimEnd('/')
                            else raw.substringBeforeLast('/', "").removePrefix("/storage/emulated/0/").removePrefix("/")
                        out.add(Media(id, uri, name, "", q.getLong(6), t, a, alb, q.getLong(5), q.getLong(7), q.getLong(8), folder))
                    }
                    K_VIDEO -> out.add(Media(id, uri, name, q.getString(2) ?: "Other", q.getLong(3), name.substringBeforeLast('.'), "", "", 0L, q.getLong(4), q.getLong(5)))
                    else -> out.add(Media(id, uri, name, q.getString(2) ?: "Other", 0L, name.substringBeforeLast('.'), "", "", 0L, q.getLong(3), q.getLong(4)))
                }
            }
        }
    } catch (e: SecurityException) {
    } catch (e: IllegalArgumentException) {
    }
    return out
}

/** Playlists, favourites, edited song info and remembered playback positions. */
class Store(c: Context) {
    private val p = c.applicationContext.getSharedPreferences("jm", 0)

    fun names() = (p.getStringSet("pl_names", emptySet()) ?: emptySet()).sorted()
    fun ids(n: String) = (p.getString("pl_$n", "") ?: "").split(",").filter { it.isNotEmpty() }.map { it.toLong() }
    fun create(n: String) { p.edit().putStringSet("pl_names", (names() + n).toSet()).apply() }
    fun add(n: String, id: Long) { if (!ids(n).contains(id)) p.edit().putString("pl_$n", (ids(n) + id).joinToString(",")).apply() }
    fun remove(n: String, rm: Set<Long>) { p.edit().putString("pl_$n", ids(n).filter { !rm.contains(it) }.joinToString(",")).apply() }
    fun deletePlaylist(n: String) { p.edit().putStringSet("pl_names", (names() - n).toSet()).remove("pl_$n").apply() }
    fun rename(old: String, new: String) {
        val l = ids(old)
        p.edit().putStringSet("pl_names", (names() - old + new).toSet()).remove("pl_$old").putString("pl_$new", l.joinToString(",")).apply()
    }

    fun favs(): Set<String> = p.getStringSet("fav", emptySet()) ?: emptySet()
    fun setFavs(ids: Collection<Long>, on: Boolean) {
        val s = favs().toMutableSet()
        ids.forEach { if (on) s.add(it.toString()) else s.remove(it.toString()) }
        p.edit().putStringSet("fav", s).apply()
    }

    fun meta(id: Long): Pair<String, String>? {
        val parts = (p.getString("meta_$id", null) ?: return null).split('\u0001')
        return if (parts.size < 2) null else parts[0] to parts[1]
    }
    fun metaAlbum(id: Long): String? {
        val raw = p.getString("meta_$id", null) ?: return null
        return raw.split('\u0001').getOrNull(2)?.takeIf { it.isNotEmpty() }
    }
    /** Forget the in-app override once the real file carries the tags. */
    fun clearMeta(id: Long) { p.edit().remove("meta_$id").apply() }
    fun setMeta(id: Long, title: String, artist: String, album: String = "") {
        p.edit().putString("meta_$id", title + "\u0001" + artist + "\u0001" + album).apply()
    }

    // ---- favourite songs (separate from photo favourites because ids of different kinds can clash) ----
    fun songFavs(): Set<String> = p.getStringSet("sfav", emptySet()) ?: emptySet()
    fun setSongFavs(ids: Collection<Long>, on: Boolean) {
        val s = songFavs().toMutableSet()
        ids.forEach { if (on) s.add(it.toString()) else s.remove(it.toString()) }
        p.edit().putStringSet("sfav", s).apply()
    }

    // ---- favourite videos ----
    fun videoFavs(): Set<String> = p.getStringSet("vfav", emptySet()) ?: emptySet()
    fun setVideoFavs(ids: Collection<Long>, on: Boolean) {
        val s = videoFavs().toMutableSet()
        ids.forEach { if (on) s.add(it.toString()) else s.remove(it.toString()) }
        p.edit().putStringSet("vfav", s).apply()
    }

    // ---- last played queue (for "Continue listening" on Home) ----
    fun setLast(ids: List<Long>, index: Int, posMs: Long) {
        p.edit().putString("last_q", ids.take(300).joinToString(",")).putInt("last_i", index).putLong("last_pos", posMs).apply()
    }
    fun lastQueue(): List<Long> = (p.getString("last_q", "") ?: "").split(",").filter { it.isNotEmpty() }.mapNotNull { it.toLongOrNull() }
    fun lastIndex() = p.getInt("last_i", 0)
    fun lastPos() = p.getLong("last_pos", 0L)

    fun pos(id: Long) = p.getLong("pos_$id", 0L)

    // ---- video bookmarks ----
    fun marks(id: Long): List<Long> = (p.getString("bm_$id", "") ?: "").split(",").filter { it.isNotEmpty() }.map { it.toLong() }.sorted()
    fun addMark(id: Long, ms: Long) { p.edit().putString("bm_$id", (marks(id) + ms).distinct().sorted().joinToString(",")).apply() }
    fun removeMark(id: Long, ms: Long) { p.edit().putString("bm_$id", marks(id).filter { it != ms }.joinToString(",")).apply() }

    // ---- play counts and history (music) ----
    fun count(id: Long) = p.getInt("pc_$id", 0)
    fun history(): List<Long> = (p.getString("hist", "") ?: "").split(",").filter { it.isNotEmpty() }.map { it.toLong() }
    fun played(id: Long) {
        val h = ArrayList<Long>(history())
        h.remove(id); h.add(0, id)
        p.edit().putInt("pc_$id", count(id) + 1).putString("hist", h.take(150).joinToString(",")).apply()
    }
    fun clearHistory() {
        val e = p.edit().remove("hist")
        p.all.keys.filter { it.startsWith("pc_") }.forEach { e.remove(it) }
        e.apply()
    }
}

/** Which items are ticked in a list. `on` is true while selection mode is showing. */
class Selection(val changed: () -> Unit) {
    val ids = LinkedHashSet<Long>()
    var on = false
    fun has(id: Long) = ids.contains(id)
    fun toggle(id: Long) { if (!ids.remove(id)) ids.add(id); if (ids.isEmpty()) on = false; changed() }
    fun begin(id: Long) { on = true; ids.add(id); changed() }
    fun start() { on = true; changed() }
    fun all(list: List<Media>) { ids.clear(); list.forEach { ids.add(it.id) }; on = true; changed() }
    fun clear() { ids.clear(); on = false; changed() }
    /** Ticks or un-ticks many songs at once (used when whole albums, artists or folders are chosen). */
    fun setMany(list: Collection<Long>, tick: Boolean) {
        if (tick) { ids.addAll(list); on = true } else ids.removeAll(list.toSet())
        if (ids.isEmpty()) on = false
        changed()
    }
}

/** Cover picked by the user for a song (saved inside the app). */
fun customArt(c: Context, songId: Long): java.io.File = java.io.File(java.io.File(c.filesDir, "art"), "$songId.jpg")

/** Album art for songs. Uses the modern thumbnail API on Android 10+ and the old album-art URI before that. */
object Art {
    private val cache = object : LruCache<Long, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }
    private val missing = HashSet<Long>()
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    fun placeholder(iv: ImageView, tint: Int) {
        val pad = iv.context.dp(12)
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        iv.setPadding(pad, pad, pad, pad)
        iv.setColorFilter(tint)
        iv.setImageResource(R.drawable.ic_music)
    }

    private fun show(iv: ImageView, bmp: Bitmap) {
        iv.setPadding(0, 0, 0, 0); iv.clearColorFilter(); iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.setImageBitmap(bmp)
    }

    fun forget(id: Long) { cache.remove(id); cache.remove(-id); missing.remove(id); missing.remove(-id) }

    fun load(c: Context, iv: ImageView, songId: Long, albumId: Long, ld: ImageLoader?, tint: Int, px: Int = 200) {
        val key = if (px > 300) -songId else songId
        iv.tag = key
        val hit = cache.get(key)
        if (hit != null) { show(iv, hit); return }
        val cf = customArt(c, songId)
        if (cf.exists()) {
            val bmp = try { android.graphics.BitmapFactory.decodeFile(cf.absolutePath) } catch (e: Exception) { null }
            if (bmp != null) { cache.put(key, bmp); show(iv, bmp); return }
        }
        placeholder(iv, tint)
        if (missing.contains(key)) return
        if (Build.VERSION.SDK_INT >= 29) {
            val app = c.applicationContext
            pool.execute {
                val bmp: Bitmap? = try { app.contentResolver.loadThumbnail(audioUri(songId), Size(px, px), null) } catch (e: Exception) { null }
                main.post {
                    if (bmp != null) {
                        cache.put(key, bmp)
                        if (iv.tag == key) show(iv, bmp)
                    } else missing.add(key)
                }
            }
        } else if (ld != null && albumId != 0L) {
            iv.setPadding(0, 0, 0, 0); iv.clearColorFilter(); iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.load(artUri(albumId), ld)
        }
    }
}

const val RC_OP = 4242
const val RC_ALLFILES = 4243

/**
 * Base for every screen: applies the theme, handles storage permission, and offers the
 * delete / restore / rename operations (which on Android 10+ need a system confirmation).
 */
abstract class BaseActivity : Activity() {
    lateinit var pal: Pal
    var quiet = false
    private var stamp = ""
    private var pendingOk: (() -> Unit)? = null
    open val needNotif = false
    /** Screens that open Settings when you swipe from left to right. */
    open val swipeToSettings = false
    open fun swipeAllowed(x: Float, y: Float): Boolean = true
    private var swX = 0f
    private var swY = 0f
    private var swT = 0L

    fun insideView(v: View, x: Float, y: Float): Boolean {
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        return x >= loc[0] && x <= loc[0] + v.width && y >= loc[1] && y <= loc[1] + v.height
    }

    /** Screens that want the content to follow the finger while swiping (instead of a one-shot swipe). */
    open val liveSwipe = false
    open fun onDrag(dx: Float) {}
    /** Called once when the finger lifts (or the gesture is cancelled, then dx = 0 and vx = 0). */
    open fun onDragEnd(dx: Float, vx: Float) {}

    private var dragging = false
    private var dragDead = false
    private var vt: android.view.VelocityTracker? = null

    private fun cancelChildren(e: android.view.MotionEvent) {
        val cancel = android.view.MotionEvent.obtain(e)
        cancel.action = android.view.MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    private fun endVt() { vt?.recycle(); vt = null }

    /** Keeps the saved look in step after a change made on this very screen (so it is not recreated needlessly). */
    fun syncStamp() { stamp = Theme.stamp(this) }

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (swipeToSettings && liveSwipe) {
            val w = resources.displayMetrics.widthPixels
            val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    swX = e.rawX; swY = e.rawY; swT = e.eventTime
                    dragging = false
                    // keep clear of the screen edges, where the system back gesture lives
                    dragDead = swX <= dp(24) || swX >= w - dp(24) || !swipeAllowed(swX, swY)
                    endVt(); vt = android.view.VelocityTracker.obtain().also { it.addMovement(e) }
                }
                android.view.MotionEvent.ACTION_POINTER_DOWN -> {
                    dragDead = true
                    if (dragging) { dragging = false; onDragEnd(0f, 0f); endVt() }
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(e)
                    if (!dragging && !dragDead && e.pointerCount == 1) {
                        val dx = e.rawX - swX; val dy = e.rawY - swY
                        if (Math.abs(dx) > slop * 2 && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                            dragging = true; cancelChildren(e)
                        } else if (Math.abs(dy) > slop * 2) dragDead = true   // it is a vertical scroll
                    }
                    if (dragging) { onDrag(e.rawX - swX); return true }
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        vt?.addMovement(e); vt?.computeCurrentVelocity(1000)
                        val vx = vt?.xVelocity ?: 0f
                        dragging = false; endVt()
                        onDragEnd(e.rawX - swX, vx)
                        return true
                    }
                    endVt()
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    if (dragging) { dragging = false; onDragEnd(0f, 0f) }
                    endVt()
                }
            }
            return super.dispatchTouchEvent(e)
        }
        if (swipeToSettings) {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { swX = e.rawX; swY = e.rawY; swT = e.eventTime }
                android.view.MotionEvent.ACTION_UP -> {
                    val dx = e.rawX - swX; val dy = e.rawY - swY
                    val w = resources.displayMetrics.widthPixels
                    if (swX > dp(24) && swX < w - dp(24) && Math.abs(dx) > dp(100) && Math.abs(dy) < Math.abs(dx) * 0.5f &&
                        e.eventTime - swT < 700 && swipeAllowed(swX, swY)) {
                        onSwipe(if (dx > 0) 1 else -1)
                    }
                }
            }
        }
        return super.dispatchTouchEvent(e)
    }

    /** dir = 1 for a left-to-right swipe, -1 for right-to-left. By default a left-to-right swipe opens Settings. */
    open fun onSwipe(dir: Int) { if (dir > 0) openSettings() }

    /** Settings slides in from the left edge (matching the left-to-right swipe) and the screen below nudges right. */
    fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
        if (Theme.anim(this)) overridePendingTransition(R.anim.slide_in_left, R.anim.shift_out_right) else overridePendingTransition(0, 0)
    }

    /** True for screens that came in from the left, so they leave towards the left. */
    open val fromLeft = false

    open fun onReady() {}
    open fun onResult(r: Int, res: Int, d: Intent?) {}

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        pal = Theme.pal(this)
        stamp = Theme.stamp(this)
        applyBars(pal)
        // with the app lock on, hide the app in Recent apps and block screenshots
        if (AppLock.enabled(this)) window.setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE, android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onStart() { super.onStart(); AppLock.onStart(this) }
    override fun onStop() { super.onStop(); AppLock.onStop() }

    override fun onResume() {
        super.onResume()
        if (Theme.stamp(this) != stamp) recreate()
    }

    override fun finish() {
        super.finish()
        when {
            quiet -> overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
            Theme.anim(this) && fromLeft -> overridePendingTransition(R.anim.shift_in_right, R.anim.slide_out_left)
            Theme.anim(this) -> overridePendingTransition(R.anim.shift_in_left, R.anim.slide_out_right)
            else -> overridePendingTransition(0, 0)
        }
    }

    // ---- permissions ----
    private fun mediaPerms(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        else if (Build.VERSION.SDK_INT <= 28) arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    fun hasMediaPerm() = mediaPerms().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun ensurePerms() {
        if (hasMediaPerm()) {
            onReady()
            if (needNotif && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                val sp = getSharedPreferences("jm", 0)
                if (!sp.getBoolean("asked_notif", false)) {
                    sp.edit().putBoolean("asked_notif", true).apply()
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 8)
                }
            }
        } else requestPermissions(mediaPerms(), 7)
    }

    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) {
        if (r == 7) onReady()
    }

    // ---- system confirmation round trip ----
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(r: Int, res: Int, d: Intent?) {
        if (r == RC_ALLFILES) {
            val again = afterAccess; afterAccess = null
            again?.invoke()
            return
        }
        if (r == RC_OP) {
            val ok = pendingOk; pendingOk = null
            if (res == RESULT_OK) ok?.invoke()
            return
        }
        super.onActivityResult(r, res, d)
        onResult(r, res, d)
    }

    private var afterAccess: (() -> Unit)? = null

    /** True when the user allowed "All files access", so media can be deleted, restored and edited without a pop-up each time. */
    fun canManageFiles() = Build.VERSION.SDK_INT >= 30 && android.os.Environment.isExternalStorageManager()

    /**
     * Asks once for "All files access". Returns true when it showed the question (and will run [retry] afterwards),
     * false when there is nothing to ask (already allowed, older Android, or the question was shown before).
     */
    private fun offerAccess(retry: () -> Unit): Boolean {
        val sp = getSharedPreferences("jm", 0)
        if (Build.VERSION.SDK_INT < 30 || canManageFiles() || sp.getBoolean("allfiles_asked", false)) return false
        sp.edit().putBoolean("allfiles_asked", true).apply()
        confirm("Delete without asking every time",
            "Android asks you to confirm every delete. Allow \"All files access\" once, and Jeevan Ai can move to trash, restore and edit your photos, videos and songs directly. You can turn it off any time in Settings.",
            "Allow") {
            afterAccess = retry
            try { startActivityForResult(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")), RC_ALLFILES) }
            catch (e: Exception) { afterAccess = null; retry() }
        }
        return true
    }

    @android.annotation.SuppressLint("NewApi")
    private fun matchAll() = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }

    /** Moves to / restores from trash with no pop-up. False if it didn't work, so the normal way can be used. */
    @android.annotation.SuppressLint("NewApi")
    private fun directTrash(uris: List<Uri>, trash: Boolean): Boolean = try {
        val v = ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, if (trash) 1 else 0) }
        uris.sumOf { contentResolver.update(it, v, matchAll()) } > 0
    } catch (e: Exception) { false }

    @android.annotation.SuppressLint("NewApi")
    private fun directErase(uris: List<Uri>): Boolean = try {
        uris.sumOf { contentResolver.delete(it, matchAll()) } > 0
    } catch (e: Exception) { false }

    private fun launch(pi: PendingIntent?, onOk: () -> Unit) {
        if (pi == null) return
        pendingOk = onOk
        try {
            startIntentSenderForResult(pi.intentSender, RC_OP, null, 0, 0, 0)
        } catch (e: Exception) {
            pendingOk = null; toast("Couldn't complete that action")
        }
    }

    /** Android 11+ moves to Trash (restorable). Older versions delete for good. */
    val hasTrash get() = Build.VERSION.SDK_INT >= 30

    /** Files opened from other apps are not in the media database, so they can't be trashed / renamed here. */
    private fun foreign(items: List<Media>): Boolean {
        val bad = items.any { it.uri.authority != "media" || it.uri.pathSegments.firstOrNull() != "external" }
        if (bad) toast("This file belongs to another app, so it can't be changed here")
        return bad
    }

    fun trashItems(items: List<Media>, done: () -> Unit) {
        if (items.isEmpty() || foreign(items)) return
        val uris = items.map { it.uri }
        if (canManageFiles() && directTrash(uris, true)) { done(); return }
        if (offerAccess { trashItems(items, done) }) return
        if (Build.VERSION.SDK_INT >= 30) launch(MediaStore.createTrashRequest(contentResolver, uris, true), done)
        else legacyDelete(uris, done)
    }

    fun restoreItems(items: List<Media>, done: () -> Unit) {
        if (items.isEmpty() || Build.VERSION.SDK_INT < 30) return
        val uris = items.map { it.uri }
        if (canManageFiles() && directTrash(uris, false)) { done(); return }
        if (offerAccess { restoreItems(items, done) }) return
        launch(MediaStore.createTrashRequest(contentResolver, uris, false), done)
    }

    fun eraseItems(items: List<Media>, done: () -> Unit) {
        if (items.isEmpty() || foreign(items)) return
        val uris = items.map { it.uri }
        if (canManageFiles() && directErase(uris)) { done(); return }
        if (offerAccess { eraseItems(items, done) }) return
        if (Build.VERSION.SDK_INT >= 30) launch(MediaStore.createDeleteRequest(contentResolver, uris), done)
        else legacyDelete(uris, done)
    }

    private fun recoverable(e: SecurityException): PendingIntent? =
        if (Build.VERSION.SDK_INT >= 29 && e is RecoverableSecurityException) e.userAction.actionIntent else null

    private fun legacyDelete(uris: List<Uri>, done: () -> Unit) {
        try {
            uris.forEach { contentResolver.delete(it, null, null) }
            done()
        } catch (e: SecurityException) {
            val ua = recoverable(e)
            if (ua != null) launch(ua) { legacyDelete(uris, done) } else toast("Allow storage access in Settings to delete files")
        }
    }

    /** Change fields of one item in the media database (rename etc). */
    fun updateItem(m: Media, values: ContentValues, done: () -> Unit) {
        if (foreign(listOf(m))) return
        fun doUpdate() {
            try {
                contentResolver.update(m.uri, values, null, null)
                done()
            } catch (e: SecurityException) {
                val ua = recoverable(e)
                if (ua != null) launch(ua) { doUpdate() } else toast("Couldn't change this file")
            }
        }
        if (Build.VERSION.SDK_INT >= 30 && !canManageFiles()) launch(MediaStore.createWriteRequest(contentResolver, listOf(m.uri))) { doUpdate() } else doUpdate()
    }

    /**
     * Writes song info (and cover) into the audio file and the media database, so other apps see it too.
     * [done] gets true when the file itself was changed.
     */
    fun writeAudioTags(m: Media, title: String, artist: String, album: String, cover: android.graphics.Bitmap?, removeCover: Boolean, done: (Boolean) -> Unit) {
        if (m.uri.authority != "media") { done(false); return }
        fun go() {
            Thread {
                var denied: SecurityException? = null
                val ok = try { TagWriter.write(this, m.uri, m.name, title, artist, album, cover, removeCover) }
                    catch (e: SecurityException) { denied = e; false }
                runOnUiThread {
                    val d = denied
                    if (d != null) {
                        val ua = recoverable(d)
                        if (ua != null) launch(ua) { go() } else done(false)
                    } else {
                        if (ok) {
                            try {
                                contentResolver.update(m.uri, ContentValues().apply {
                                    put(MediaStore.Audio.Media.TITLE, title); put(MediaStore.Audio.Media.ARTIST, artist); put(MediaStore.Audio.Media.ALBUM, album)
                                }, null, null)
                            } catch (e: Exception) { }
                            rescan(m)
                        }
                        done(ok)
                    }
                }
            }.start()
        }
        if (Build.VERSION.SDK_INT >= 30 && !canManageFiles()) launch(MediaStore.createWriteRequest(contentResolver, listOf(m.uri))) { go() } else go()
    }

    /** Asks the system to re-read the file so album art and tags refresh everywhere. */
    private fun rescan(m: Media) {
        try {
            contentResolver.query(m.uri, arrayOf("_data"), null, null, null)?.use { q ->
                if (q.moveToFirst()) q.getString(0)?.let { android.media.MediaScannerConnection.scanFile(this, arrayOf(it), null, null) }
            }
        } catch (e: Exception) { }
    }

    /**
     * Writes a new artist text into many songs. The file itself is changed when Android allows it (through a temporary copy,
     * so a failure never damages the original); otherwise the new text is kept inside Jeevan Ai only.
     * [done] gets (songs written into the file, songs kept in the app only).
     */
    fun writeArtists(changes: List<Pair<Media, String>>, onStart: () -> Unit = {}, done: (Int, Int) -> Unit) {
        if (changes.isEmpty()) { done(0, 0); return }
        val store = Store(this)
        fun go() {
            onStart()
            Thread {
                var inFile = 0; var inApp = 0
                for ((m, artist) in changes) {
                    var ok = false
                    if (m.uri.authority == "media") {
                        try { ok = TagWriter.write(this, m.uri, m.name, m.title, artist, m.album, null, false) }
                        catch (e: SecurityException) { ok = false }
                    }
                    if (ok) {
                        inFile++
                        try {
                            contentResolver.update(m.uri, ContentValues().apply { put(MediaStore.Audio.Media.ARTIST, artist) }, null, null)
                        } catch (e: Exception) { }
                        store.clearMeta(m.id)
                        rescan(m)
                    } else {
                        inApp++
                        if (artist.isEmpty()) store.clearMeta(m.id) else store.setMeta(m.id, m.title, artist, m.album)
                    }
                }
                runOnUiThread { done(inFile, inApp) }
            }.start()
        }
        if (Build.VERSION.SDK_INT >= 30 && !canManageFiles()) {
            val uris = changes.map { it.first.uri }.filter { it.authority == "media" }
            if (uris.isEmpty()) go() else launch(MediaStore.createWriteRequest(contentResolver, uris)) { go() }
        } else go()
    }

    /** Renames many items to "prefix_001.ext", "prefix_002.ext"… with a single permission prompt. */
    fun renameMany(items: List<Media>, prefix: String, done: (Int) -> Unit) {
        fun go() {
            var n = 0
            items.forEachIndexed { i, m ->
                val ext = if (m.name.contains('.')) "." + m.name.substringAfterLast('.') else ""
                try {
                    contentResolver.update(m.uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "%s_%03d%s".format(prefix, i + 1, ext)) }, null, null)
                    n++
                } catch (e: Exception) { }
            }
            done(n)
        }
        if (items.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 30 && !canManageFiles()) launch(MediaStore.createWriteRequest(contentResolver, items.map { it.uri })) { go() } else go()
    }

    fun renameItem(m: Media, newName: String, done: () -> Unit) {
        val ext = if (m.name.contains('.')) "." + m.name.substringAfterLast('.') else ""
        val full = if (newName.contains('.')) newName else newName + ext
        val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, full) }
        updateItem(m, v, done)
    }
}

fun copyToAlbum(c: Context, m: Media, album: String, kind: Int = K_IMAGE): Uri? {
    if (Build.VERSION.SDK_INT < 29) { c.toast("Needs Android 10 or newer"); return null }
    return try {
        val v = ContentValues().apply {
            put("_display_name", m.name); put("mime_type", c.contentResolver.getType(m.uri) ?: "image/jpeg")
            put("relative_path", "Pictures/$album")
        }
        val out = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return null
        c.contentResolver.openInputStream(m.uri)?.use { i -> c.contentResolver.openOutputStream(out)?.use { o -> i.copyTo(o) } }
        out
    } catch (e: Exception) { null }
}

fun parseLrc(s: String): List<Pair<Long, String>> {
    val r = Regex("\\[(\\d+):(\\d+)(?:[.:](\\d+))?]")
    val out = ArrayList<Pair<Long, String>>()
    for (line in s.lines()) {
        val ms = r.findAll(line).toList()
        if (ms.isEmpty()) continue
        val text = line.substring(ms.last().range.last + 1).trim()
        for (m in ms) {
            val f = m.groupValues[3]
            val frac = if (f.isEmpty()) 0L else f.padEnd(3, '0').take(3).toLong()
            out.add(((m.groupValues[1].toLong() * 60 + m.groupValues[2].toLong()) * 1000 + frac) to text)
        }
    }
    return out.sortedBy { it.first }
}

// ---------------------------------------------------------------------------------------------
// List adapters
// ---------------------------------------------------------------------------------------------

/** Rows for songs and videos: thumbnail, title, details, a "more" button and a tick when selecting. */
class MediaRowAdapter(
    val a: BaseActivity, var items: List<Media>, val kind: Int, val sel: Selection, val ld: ImageLoader,
    val onMore: ((Media) -> Unit)?,
    val onTap: (Media, Int) -> Unit = { _, _ -> },
    val onLong: (Media) -> Unit = {}
) : BaseAdapter(), Labeled {
    private val p = a.pal
    private val st = Store(a)

    /** 0 = position ("12 / 840"), 1 = first letter of the title, 2 = first letter of the singer. */
    var labelMode = 0
    override fun labelAt(pos: Int): String {
        val m = items.getOrNull(pos) ?: return ""
        fun letter(s: String): String { val ch = s.trim().firstOrNull()?.uppercaseChar() ?: return "#"; return if (ch.isLetter()) ch.toString() else "#" }
        return when (labelMode) { 1 -> letter(m.label); 2 -> letter(m.artist); else -> "${pos + 1} / ${items.size}" }
    }

    private class H(
        val row: LinearLayout, val frame: FrameLayout, val thumb: ImageView, val dur: TextView?, val prog: View?,
        val t: TextView, val s: TextView, val more: ImageView, val chk: ImageView
    ) { var wasSel = false; var id = -1L }

    override fun getCount() = items.size
    override fun getItem(i: Int): Any = items[i]
    override fun getItemId(i: Int) = items[i].id
    override fun hasStableIds() = true

    private fun build(): H {
        val tw = if (kind == K_VIDEO) 112 else 54
        val th = if (kind == K_VIDEO) 68 else 54
        val thumb = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(p.surface2) }
        val frame = FrameLayout(a).apply {
            clipRound(a.dpf(12f))
            addView(thumb, FrameLayout.LayoutParams(-1, -1))
        }
        var dur: TextView? = null
        var prog: View? = null
        if (kind == K_VIDEO) {
            dur = a.tv("", 10.5f, Color.WHITE, 1, 1).apply {
                background = shape(0x99000000.toInt(), a.dpf(6f)); setPadding(a.dp(5), a.dp(1), a.dp(5), a.dp(1))
            }
            frame.addView(dur, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM).apply { setMargins(0, 0, a.dp(5), a.dp(7)) })
            prog = View(a).apply { setBackgroundColor(p.accent) }
            frame.addView(prog, FrameLayout.LayoutParams(0, a.dp(3), Gravity.BOTTOM or Gravity.START))
        }
        val t = a.tv("", 15.5f, p.text, 1, 1)
        val s = a.tv("", 12.5f, p.dim, 0, 1).apply { setPadding(0, a.dp(3), 0, 0) }
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; addView(t); addView(s) }
        val more = a.ibtn(R.drawable.ic_more, p.dim, p.ripple, "More options", 40, 8) {}
        val chk = a.ico(R.drawable.ic_circle, p.dim, 26)
        (chk.layoutParams as LinearLayout.LayoutParams).apply { marginEnd = a.dp(8); marginStart = a.dp(4) }
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            // The "more" button is focusable; without this a ListView row can swallow its own taps.
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            isClickable = true; isLongClickable = true
            setPadding(a.dp(16), a.dp(7), a.dp(8), a.dp(7))
            addView(frame, LinearLayout.LayoutParams(a.dp(tw), a.dp(th)))
            addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(a.dp(14), 0, a.dp(4), 0) })
            addView(more); addView(chk)
        }
        return H(row, frame, thumb, dur, prog, t, s, more, chk)
    }

    override fun getView(i: Int, v: View?, g: ViewGroup): View {
        val fresh = v == null
        val h = (v?.tag as? H) ?: build().also { it.row.tag = it }
        val m = items[i]
        val isSel = sel.has(m.id)
        h.t.text = m.label
        if (kind == K_AUDIO) {
            h.s.text = m.artist + "  ·  " + fmtDur(m.dur)
            Art.load(a, h.thumb, m.id, m.albumId, ld, p.dim)
        } else {
            h.s.text = m.bucket + "  ·  " + fmtSize(m.size)
            h.dur?.text = fmtDur(m.dur)
            val ct = customThumb(a, m.id)
            if (ct.exists()) h.thumb.load(ct, ld) else h.thumb.load(m.uri, ld)
            val frac = if (m.dur > 0) st.pos(m.id).toFloat() / m.dur else 0f
            h.prog?.let { pv ->
                if (frac in 0.02f..0.96f) {
                    pv.visibility = View.VISIBLE
                    pv.layoutParams = (pv.layoutParams as FrameLayout.LayoutParams).apply { width = (a.dp(112) * frac).toInt() }
                } else pv.visibility = View.GONE
            }
        }
        h.more.setOnClickListener { onMore?.invoke(m) }
        // Tap and long-press are handled on the row itself so they always fire.
        h.row.setOnClickListener { items.getOrNull(i)?.let { onTap(it, i) } }
        h.row.setOnLongClickListener {
            it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            items.getOrNull(i)?.let { x -> onLong(x) }; true
        }
        h.more.visibility = if (sel.on || onMore == null) View.GONE else View.VISIBLE
        h.chk.visibility = if (sel.on) View.VISIBLE else View.GONE
        h.chk.setImageResource(if (isSel) R.drawable.ic_check_circle else R.drawable.ic_circle)
        h.chk.setColorFilter(if (isSel) p.accent else p.dim)
        h.row.background = rbg(if (isSel) p.tint(0x26) else 0, 0f, p.ripple)
        val target = if (isSel) 0.88f else 1f
        if (!fresh && h.id == m.id && h.wasSel != isSel && Theme.anim(a)) {
            h.frame.animate().scaleX(target).scaleY(target).setDuration(160).start()
            if (isSel) h.chk.bounce()
        } else {
            h.frame.animate().cancel(); h.frame.scaleX = target; h.frame.scaleY = target
        }
        h.id = m.id; h.wasSel = isSel
        if (fresh && Theme.anim(a)) {
            h.row.alpha = 0f
            h.row.animate().alpha(1f).setStartDelay((minOf(i, 8) * 25).toLong()).setDuration(220).start()
        }
        return h.row
    }
}

/** Square photo cells with a tick circle while selecting and a small heart on favourites. */
class PhotoAdapter(
    val a: BaseActivity, var items: List<Media>, val sel: Selection, val ld: ImageLoader, val favs: () -> Set<String>,
    val onTap: (Media, Int) -> Unit = { _, _ -> },
    val onLong: (Media) -> Unit = {}
) : BaseAdapter() {
    private val p = a.pal

    private class H(val cell: SquareFrame, val img: ImageView, val chk: ImageView, val heart: ImageView) { var wasSel = false; var id = -1L }

    override fun getCount() = items.size
    override fun getItem(i: Int): Any = items[i]
    override fun getItemId(i: Int) = items[i].id
    override fun hasStableIds() = true

    private fun build(): H {
        val img = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(p.surface2); clipRound(a.dpf(8f)) }
        val chk = a.ico(R.drawable.ic_circle, Color.WHITE, 24)
        val heart = a.ico(R.drawable.ic_heart, Color.WHITE, 16)
        val cell = SquareFrame(a).apply {
            isClickable = true; isLongClickable = true
            addView(img, FrameLayout.LayoutParams(-1, -1))
            addView(heart, FrameLayout.LayoutParams(a.dp(16), a.dp(16), Gravity.START or Gravity.BOTTOM).apply { setMargins(a.dp(7), 0, 0, a.dp(7)) })
            addView(chk, FrameLayout.LayoutParams(a.dp(24), a.dp(24), Gravity.START or Gravity.TOP).apply { setMargins(a.dp(7), a.dp(7), 0, 0) })
        }
        return H(cell, img, chk, heart)
    }

    override fun getView(i: Int, v: View?, g: ViewGroup): View {
        val fresh = v == null
        val h = (v?.tag as? H) ?: build().also { it.cell.tag = it }
        val m = items[i]
        val isSel = sel.has(m.id)
        h.img.load(m.uri, ld)
        h.cell.setOnClickListener { items.getOrNull(i)?.let { onTap(it, i) } }
        h.cell.setOnLongClickListener {
            it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            items.getOrNull(i)?.let { x -> onLong(x) }; true
        }
        h.heart.visibility = if (favs().contains(m.id.toString())) View.VISIBLE else View.GONE
        h.chk.visibility = if (sel.on) View.VISIBLE else View.GONE
        h.chk.setImageResource(if (isSel) R.drawable.ic_check_circle else R.drawable.ic_circle)
        h.chk.setColorFilter(if (isSel) p.accent else Color.WHITE)
        h.cell.setBackgroundColor(if (isSel) p.tint(0x40) else 0)
        val target = if (isSel) 0.84f else 1f
        if (!fresh && h.id == m.id && h.wasSel != isSel && Theme.anim(a)) {
            h.img.animate().scaleX(target).scaleY(target).setDuration(160).start()
            if (isSel) h.chk.bounce()
        } else {
            h.img.animate().cancel(); h.img.scaleX = target; h.img.scaleY = target
        }
        h.id = m.id; h.wasSel = isSel
        if (fresh && Theme.anim(a)) {
            h.cell.alpha = 0f
            h.cell.animate().alpha(1f).setStartDelay((minOf(i, 12) * 18).toLong()).setDuration(220).start()
        }
        return h.cell
    }
}

/** Photos grouped under date headers (This week, This month, Last month, then month by month). */
class PhotoSectionAdapter(
    val a: BaseActivity, items: List<Media>, val cols: Int, val sel: Selection, val ld: ImageLoader, val favs: () -> Set<String>,
    val onTap: (Media, Int) -> Unit, val onLong: (Media) -> Unit
) : BaseAdapter(), Labeled {
    private val p = a.pal
    private class Entry(val header: String?, val from: Int, val to: Int)

    /** The date heading above the row at [pos]. */
    override fun labelAt(pos: Int): String {
        var i = pos.coerceIn(0, (entries.size - 1).coerceAtLeast(0))
        while (i >= 0) { entries.getOrNull(i)?.header?.let { return it }; i-- }
        return ""
    }
    private class Cell(val cell: SquareFrame, val img: ImageView, val chk: ImageView, val heart: ImageView)
    private class RowH(val row: LinearLayout, val cells: List<Cell>)

    private var entries: List<Entry> = emptyList()
    var items: List<Media> = items
        set(v) { field = v; rebuild() }

    private val gap = a.dp(3)
    private val cellPx = (a.resources.displayMetrics.widthPixels - a.dp(8) - gap * (cols - 1)) / cols

    init { rebuild() }

    private fun rebuild() {
        val cal = java.util.Calendar.getInstance().apply { firstDayOfWeek = java.util.Calendar.MONDAY }
        fun startOfDay(c: java.util.Calendar) = c.apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
        val weekStart = startOfDay(cal.clone() as java.util.Calendar).apply { set(java.util.Calendar.DAY_OF_WEEK, java.util.Calendar.MONDAY) }.timeInMillis
        val monthStart = startOfDay(cal.clone() as java.util.Calendar).apply { set(java.util.Calendar.DAY_OF_MONTH, 1) }
        val monthMs = monthStart.timeInMillis
        val lastMonthMs = (monthStart.clone() as java.util.Calendar).apply { add(java.util.Calendar.MONTH, -1) }.timeInMillis
        val fmt = java.text.SimpleDateFormat("MMMM yyyy", java.util.Locale.getDefault())
        fun label(m: Media): String {
            val t = m.added * 1000L
            return when {
                t >= weekStart -> "This week"
                t >= monthMs -> "This month"
                t >= lastMonthMs -> "Last month"
                else -> fmt.format(java.util.Date(t))
            }
        }
        val out = ArrayList<Entry>()
        var i = 0
        while (i < items.size) {
            val l = label(items[i])
            var j = i
            while (j < items.size && label(items[j]) == l) j++
            out.add(Entry(l, i, i))
            var k = i
            while (k < j) { out.add(Entry(null, k, minOf(k + cols, j))); k += cols }
            i = j
        }
        entries = out
    }

    /** Index (in [items]) of the first photo shown at list position [pos]. */
    fun mediaIndexAt(pos: Int): Int = entries.getOrNull(pos)?.from ?: 0

    /** List position of the row that holds photo number [idx]; used to keep the scroll place when the column count changes. */
    fun positionOfMedia(idx: Int): Int {
        val p = entries.indexOfFirst { it.header == null && idx >= it.from && idx < it.to }
        return if (p >= 0) p else 0
    }

    override fun getCount() = entries.size
    override fun getItem(i: Int): Any = entries[i]
    override fun getItemId(i: Int) = i.toLong()
    override fun getViewTypeCount() = 2
    override fun getItemViewType(i: Int) = if (entries[i].header != null) 0 else 1
    override fun isEnabled(position: Int) = false

    private fun buildRow(): RowH {
        val cells = ArrayList<Cell>()
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(a.dp(4), 0, a.dp(4), gap) }
        for (k in 0 until cols) {
            val img = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(p.surface2); clipRound(a.dpf(8f)) }
            val chk = a.ico(R.drawable.ic_circle, Color.WHITE, 24)
            val heart = a.ico(R.drawable.ic_heart, Color.WHITE, 16)
            val cell = SquareFrame(a).apply {
                isClickable = true; isLongClickable = true
                addView(img, FrameLayout.LayoutParams(-1, -1))
                addView(heart, FrameLayout.LayoutParams(a.dp(16), a.dp(16), Gravity.START or Gravity.BOTTOM).apply { setMargins(a.dp(7), 0, 0, a.dp(7)) })
                addView(chk, FrameLayout.LayoutParams(a.dp(24), a.dp(24), Gravity.START or Gravity.TOP).apply { setMargins(a.dp(7), a.dp(7), 0, 0) })
            }
            cells.add(Cell(cell, img, chk, heart))
            row.addView(cell, LinearLayout.LayoutParams(cellPx, cellPx).apply { if (k < cols - 1) marginEnd = gap })
        }
        return RowH(row, cells)
    }

    override fun getView(i: Int, v: View?, g: ViewGroup): View {
        val e = entries[i]
        if (e.header != null) {
            val t = (v as? TextView) ?: a.tv("", 15f, p.text, 2, 1).apply { setPadding(a.dp(16), a.dp(18), a.dp(16), a.dp(8)) }
            t.text = e.header
            return t
        }
        val h = (v?.tag as? RowH) ?: buildRow().also { it.row.tag = it }
        val f = favs()
        for (k in 0 until cols) {
            val idx = e.from + k
            val cl = h.cells[k]
            if (idx >= e.to) { cl.cell.visibility = View.INVISIBLE; continue }
            cl.cell.visibility = View.VISIBLE
            val m = items[idx]
            val isSel = sel.has(m.id)
            cl.img.load(m.uri, ld)
            cl.heart.visibility = if (f.contains(m.id.toString())) View.VISIBLE else View.GONE
            cl.chk.visibility = if (sel.on) View.VISIBLE else View.GONE
            cl.chk.setImageResource(if (isSel) R.drawable.ic_check_circle else R.drawable.ic_circle)
            cl.chk.setColorFilter(if (isSel) p.accent else Color.WHITE)
            cl.cell.setBackgroundColor(if (isSel) p.tint(0x40) else 0)
            val target = if (isSel) 0.84f else 1f
            cl.img.scaleX = target; cl.img.scaleY = target
            cl.cell.setOnClickListener { items.getOrNull(idx)?.let { onTap(it, idx) } }
            cl.cell.setOnLongClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                items.getOrNull(idx)?.let { x -> onLong(x) }; true
            }
        }
        return h.row
    }
}

/** Simple rows: albums, artists, folders, playlists. */
class Row(val t: String, val s: String, val art: Uri? = null, val icon: Int = 0, val songId: Long = 0L, val albumId: Long = 0L)

class RowAdapter(
    val a: BaseActivity, var rows: List<Row>, val ld: ImageLoader, var onMore: ((Int) -> Unit)? = null,
    var onClick: (Int) -> Unit = {}
) : BaseAdapter() {
    /** Set for lists whose rows can be ticked (albums, artists, folders). */
    var onLongPick: ((Int) -> Unit)? = null
    var isChecked: ((Int) -> Boolean)? = null
    var picking: () -> Boolean = { false }
    private val p = a.pal

    private class H(val row: LinearLayout, val img: ImageView, val t: TextView, val s: TextView, val more: ImageView)

    override fun getCount() = rows.size
    override fun getItem(i: Int): Any = rows[i]
    override fun getItemId(i: Int) = i.toLong()

    private fun build(): H {
        val img = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = shape(p.surface2, a.dpf(14f)); clipRound(a.dpf(14f)) }
        val t = a.tv("", 15.5f, p.text, 1, 1)
        val s = a.tv("", 12.5f, p.dim, 0, 1).apply { setPadding(0, a.dp(3), 0, 0) }
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; addView(t); addView(s) }
        val more = a.ibtn(R.drawable.ic_more, p.dim, p.ripple, "More options", 40, 8) {}
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            isClickable = true; isLongClickable = true
            setPadding(a.dp(16), a.dp(7), a.dp(8), a.dp(7))
            background = rbg(0, 0f, p.ripple)
            addView(img, LinearLayout.LayoutParams(a.dp(54), a.dp(54)))
            addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(a.dp(14), 0, a.dp(4), 0) })
            addView(more)
        }
        return H(row, img, t, s, more)
    }

    override fun getView(i: Int, v: View?, g: ViewGroup): View {
        val fresh = v == null
        val h = (v?.tag as? H) ?: build().also { it.row.tag = it }
        val r = rows[i]
        h.t.text = r.t
        h.s.text = r.s
        h.s.visibility = if (r.s.isEmpty()) View.GONE else View.VISIBLE
        h.more.visibility = if (onMore == null) View.GONE else View.VISIBLE
        h.more.setOnClickListener { onMore?.invoke(i) }
        h.row.setOnClickListener { onClick(i) }
        h.row.setOnLongClickListener {
            val om = onMore
            val lp = onLongPick
            if (lp != null) { it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); lp(i); true }
            else if (om != null) { it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); om(i); true } else false
        }
        val checked = isChecked?.invoke(i) == true
        h.row.background = rbg(if (checked) p.tint(0x33) else 0, 0f, p.ripple)
        when {
            r.songId != 0L -> Art.load(a, h.img, r.songId, r.albumId, ld, p.dim)
            r.art != null -> { h.img.setPadding(0, 0, 0, 0); h.img.clearColorFilter(); h.img.scaleType = ImageView.ScaleType.CENTER_CROP; h.img.load(r.art, ld) }
            else -> {
                val pad = a.dp(14)
                h.img.tag = null
                h.img.setPadding(pad, pad, pad, pad); h.img.scaleType = ImageView.ScaleType.FIT_CENTER
                h.img.setColorFilter(p.accent); h.img.setImageResource(if (r.icon != 0) r.icon else R.drawable.ic_folder)
            }
        }
        if (fresh && Theme.anim(a)) {
            h.row.alpha = 0f
            h.row.animate().alpha(1f).setStartDelay((minOf(i, 8) * 25).toLong()).setDuration(220).start()
        }
        return h.row
    }
}
