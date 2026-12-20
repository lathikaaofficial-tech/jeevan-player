package com.jeevan.media

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged

private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT

/**
 * Shared skeleton for Music, Gallery and Video:
 *  top row (select + island + settings), big title, search, tab chips, content list/grid,
 *  a selection bar that replaces the title while items are ticked, and an empty state.
 */
abstract class SectionActivity : BaseActivity() {
    abstract val sec: String
    abstract val heading: String
    abstract val kind: Int
    abstract val emptyMsg: String
    open val searchable = true

    /** Set by the Music screen: adds a button that plays what is on screen in random order. */
    protected open val shuffleAction: (() -> Unit)? = null

    // ---- sorting ----
    private var sortIdx: Int
        get() = getSharedPreferences("jm", 0).getInt("sort_$sec", 0)
        set(v) { getSharedPreferences("jm", 0).edit().putInt("sort_$sec", v).apply() }

    private fun sortNames(): List<String> = when (kind) {
        K_IMAGE -> listOf("Newest first", "Oldest first")
        K_VIDEO -> listOf("Default", "Name A–Z", "Name Z–A", "Newest first", "Oldest first", "Longest first", "Largest first")
        else -> listOf("Default", "Name A–Z", "Name Z–A", "Artist A–Z", "Newest first", "Oldest first", "Longest first", "Shortest first")
    }

    protected fun sorted(l: List<Media>): List<Media> {
        val names = sortNames()
        return when (names.getOrElse(sortIdx) { names[0] }) {
            "Oldest first" -> if (kind == K_IMAGE) l.reversed() else l.sortedBy { it.added }
            "Name A–Z" -> l.sortedBy { it.label.lowercase() }
            "Name Z–A" -> l.sortedByDescending { it.label.lowercase() }
            "Artist A–Z" -> l.sortedWith(compareBy({ it.artist.lowercase() }, { it.label.lowercase() }))
            "Newest first" -> if (kind == K_IMAGE) l else l.sortedByDescending { it.added }
            "Longest first" -> l.sortedByDescending { it.dur }
            "Shortest first" -> l.sortedBy { it.dur }
            "Largest first" -> l.sortedByDescending { it.size }
            else -> l
        }
    }

    private fun sortSheet() {
        val names = sortNames()
        choose("Sort by", names, sortIdx.coerceIn(0, names.size - 1)) { i -> sortIdx = i; if (loaded) render() }
    }

    protected lateinit var host: FrameLayout
    protected lateinit var bottom: FrameLayout
    protected lateinit var subtitle: TextView
    private lateinit var chipRow: LinearLayout
    private lateinit var titleRow: LinearLayout
    private lateinit var selRow: LinearLayout
    private lateinit var selCount: TextView
    private lateinit var selIcons: LinearLayout
    private lateinit var searchBar: LinearLayout
    private lateinit var searchBox: EditText
    private lateinit var chipScroll: HorizontalScrollView
    private lateinit var body: FrameLayout
    protected lateinit var list: ListView
    protected lateinit var grid: GridView
    private lateinit var emptyBox: LinearLayout
    private lateinit var emptyText: TextView
    private lateinit var emptyBtn: TextView

    protected val sel = Selection { onSelectionChanged() }
    protected val ld by lazy { loader(this) }
    protected val store by lazy { Store(this) }
    protected var island: IslandHandle? = null
    protected var tab = 0
    protected var tabs: List<String> = emptyList()
    protected var query = ""
    protected var drill: String? = null
    protected var all: List<Media> = emptyList()
    protected var trash: List<Media> = emptyList()
    protected var shown: List<Media> = emptyList()
    private var lastSig = ""
    private var selectable = true
    private var selShown = false
    protected var loaded = false

    // ---- to be provided by each screen ----
    protected abstract fun render()
    protected abstract fun openItem(m: Media, index: Int, items: List<Media>)
    protected abstract fun selectionActions(items: List<Media>): List<Act>
    protected open fun onFrame() {}

    protected fun inTrash() = tabs.getOrNull(tab) == "Trash"

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        host = FrameLayout(this).apply { background = p.backdrop() }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        host.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        // Settings: tap the big title. Switch tabs: swipe left or right. Selecting: long-press any item.
        col.addView(View(this), LinearLayout.LayoutParams(MATCH, dp(10)))

        // Row 2: title + subtitle + search, replaced by the selection bar while selecting
        subtitle = tv("", 13f, p.dim, 0, 1)
        val tcol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(tv(heading, 28f, p.text, 2, 1).apply { isClickable = true; setOnClickListener { openSettings() } })
            addView(subtitle)
        }
        titleRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), 0, dp(8), 0)
            addView(tcol, LinearLayout.LayoutParams(0, WRAP, 1f))
            shuffleAction?.let { act -> addView(ibtn(R.drawable.ic_shuffle, p.text, p.ripple, "Shuffle play") { act() }) }
            if (searchable) addView(ibtn(R.drawable.ic_tune, p.text, p.ripple, "Sort") { sortSheet() })
            if (searchable) addView(ibtn(R.drawable.ic_search, p.text, p.ripple, "Search") { toggleSearch() })
        }
        selCount = tv("", 16f, p.text, 2, 1)
        selIcons = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        selRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), 0, dp(6), 0)
            background = card(p.surface2, dpf(26f), p); visibility = View.GONE
            addView(ibtn(R.drawable.ic_close, p.text, p.ripple, "Cancel selection") { sel.clear() })
            addView(selCount, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(4) })
            addView(selIcons)
        }
        val head2 = FrameLayout(this)
        head2.addView(titleRow, FrameLayout.LayoutParams(MATCH, MATCH))
        head2.addView(selRow, FrameLayout.LayoutParams(MATCH, dp(52), Gravity.CENTER_VERTICAL).apply { setMargins(dp(12), 0, dp(12), 0) })
        col.addView(head2, LinearLayout.LayoutParams(MATCH, dp(60)))

        // Search box (hidden until the search icon is tapped)
        searchBox = EditText(this).apply {
            hint = "Search"; setHintTextColor(p.dim); setTextColor(p.text); textSize = 15f
            background = null; isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            doAfterTextChanged { t -> query = t?.toString()?.trim()?.lowercase() ?: ""; if (loaded) render() }
        }
        searchBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = card(p.surface, dpf(24f), p)
            setPadding(dp(16), 0, dp(6), 0); visibility = View.GONE
            addView(ico(R.drawable.ic_search, p.dim, 20))
            addView(searchBox, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(10) })
            addView(ibtn(R.drawable.ic_close, p.dim, p.ripple, "Close search", 36, 8) { searchBox.setText(""); toggleSearch() })
        }
        col.addView(searchBar, LinearLayout.LayoutParams(MATCH, dp(46)).apply { setMargins(dp(16), dp(2), dp(16), dp(6)) })

        // Tab chips
        chipRow = LinearLayout(this).apply { setPadding(dp(14), dp(4), dp(14), dp(4)); gravity = Gravity.CENTER_VERTICAL }
        chipScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(chipRow) }
        col.addView(chipScroll, LinearLayout.LayoutParams(MATCH, dp(50)))

        // Content
        body = FrameLayout(this)
        list = ListView(this).apply {
            divider = null; dividerHeight = 0; selector = ColorDrawable(Color.TRANSPARENT)
            overScrollMode = View.OVER_SCROLL_NEVER; isFastScrollEnabled = false; visibility = View.GONE
        }
        grid = GridView(this).apply {
            numColumns = Theme.cols(this@SectionActivity); horizontalSpacing = dp(3); verticalSpacing = dp(3)
            setPadding(dp(4), dp(2), dp(4), dp(2)); clipToPadding = false
            selector = ColorDrawable(Color.TRANSPARENT)
            overScrollMode = View.OVER_SCROLL_NEVER; isFastScrollEnabled = false; visibility = View.GONE
        }
        emptyText = tv("", 16f, p.dim).apply { gravity = Gravity.CENTER; setPadding(dp(32), dp(12), dp(32), dp(12)) }
        emptyBtn = textBtn("Open settings", p.onAccent, p.ripple, p.accent) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        emptyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; visibility = View.GONE
            addView(ico(when (sec) { "g" -> R.drawable.ic_photo; "v" -> R.drawable.ic_movie; else -> R.drawable.ic_music }, p.dim, 64))
            addView(emptyText); addView(emptyBtn)
        }
        body.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
        body.addView(grid, FrameLayout.LayoutParams(MATCH, MATCH))
        body.addView(FastScroller(this, list, p), FrameLayout.LayoutParams(MATCH, MATCH))
        body.addView(emptyBox, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        col.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        bottom = FrameLayout(this).apply { setPadding(0, 0, 0, dp(64)) }  // room for the island
        col.addView(bottom, LinearLayout.LayoutParams(MATCH, WRAP))

        onFrame()
        setContentView(host)
        island = Island.attach(this, sec, host)
        ensurePerms()
    }

    override val swipeToSettings = true
    override val liveSwipe = true
    override fun swipeAllowed(x: Float, y: Float) = !sel.on && !insideView(chipScroll, x, y) && !zooming

    private var switching = false

    private fun tabValid(target: Int) = tabs.isNotEmpty() && target in tabs.indices

    /** The page follows the finger. At the first or last tab it resists, like a stretched rubber band. */
    override fun onDrag(dx: Float) {
        if (switching) return
        body.animate().cancel()
        val w = resources.displayMetrics.widthPixels.toFloat()
        val dir = if (dx > 0) 1 else -1
        val shift = if (tabValid(tab - dir)) dx else dx * 0.22f
        body.translationX = shift
        body.alpha = 1f - minOf(Math.abs(shift) / w, 1f) * 0.55f
    }

    override fun onDragEnd(dx: Float, vx: Float) {
        if (switching) return
        val w = resources.displayMetrics.widthPixels.toFloat()
        val dir = if (dx > 0) 1 else -1
        val target = tab - dir
        val fling = Math.abs(vx) > dpf(600f) && (vx > 0) == (dx > 0) && Math.abs(dx) > dpf(28f)
        val commit = dx != 0f && tabValid(target) && (Math.abs(dx) > w * 0.28f || fling)
        if (commit) slideToTab(target, dir, Math.abs(dx))
        else body.animate().translationX(0f).alpha(1f).setDuration(220).setInterpolator(DecelerateInterpolator(1.6f)).start()
    }

    /** Current page slides off in the swipe direction, then the new one glides in from the other side. */
    private fun slideToTab(target: Int, dir: Int, from: Float) {
        val w = resources.displayMetrics.widthPixels.toFloat()
        switching = true
        body.animate().cancel()
        body.animate().translationX(dir * w * 0.45f).alpha(0f).setDuration(130)
            .setInterpolator(AccelerateInterpolator(1.4f)).withEndAction {
                applyTabNow(target)
                body.translationX = -dir * w * 0.3f; body.alpha = 0f
                body.animate().translationX(0f).alpha(1f).setDuration(260)
                    .setInterpolator(DecelerateInterpolator(1.8f)).withEndAction { switching = false }.start()
            }.start()
        chipRow.getChildAt(target)?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Swipe right to go to the previous tab (All, Folders, Favorites…), swipe left for the next one. */
    override fun onSwipe(dir: Int) {
        val n = tab - dir
        if (tabValid(n)) selectTab(n, dir)
    }

    // ---- pinch the photo grid: spread = bigger photos (fewer columns), pinch = smaller photos (more columns) ----
    private var zooming = false
    private val zoom by lazy {
        ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            private var startCols = 3
            private var applied = 3
            private var cum = 1f
            override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
                if (!zoomable()) return false
                startCols = Theme.cols(this@SectionActivity); applied = startCols; cum = 1f
                zooming = true
                return true
            }
            override fun onScale(d: ScaleGestureDetector): Boolean {
                cum *= d.scaleFactor
                val target = Math.round(startCols / cum).coerceIn(1, 5)
                if (target != applied) { applied = target; setCols(target) }
                return true
            }
            override fun onScaleEnd(d: ScaleGestureDetector) { }
        })
    }

    private fun zoomable() = sec == "g" && list.visibility == View.VISIBLE && list.adapter is PhotoSectionAdapter

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (zoomable() || zooming) {
            val was = zooming
            zoom.onTouchEvent(e)
            if (zooming && !was) {
                // two fingers: stop the grid taps / scroll and the page swipe
                val c = MotionEvent.obtain(e); c.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(c); c.recycle()
                return true
            }
            if (zooming) {
                if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) zooming = false
                return true
            }
        }
        return super.dispatchTouchEvent(e)
    }

    private fun setCols(n: Int) {
        if (n == Theme.cols(this)) return
        Theme.set(this, "cols", n); syncStamp()
        val old = list.adapter as? PhotoSectionAdapter
        val first = old?.mediaIndexAt(list.firstVisiblePosition) ?: 0
        render()
        (list.adapter as? PhotoSectionAdapter)?.let { ad -> val pos = ad.positionOfMedia(first); list.post { list.setSelection(pos) } }
        list.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        if (Theme.anim(this)) {
            list.alpha = 0.55f; list.scaleX = 0.97f; list.scaleY = 0.97f
            list.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    override fun onResume() {
        super.onResume()
        if (loaded) {
            val ad = list.adapter as? PhotoSectionAdapter
            if (ad != null && ad.cols != Theme.cols(this)) render()
            refreshIfChanged()
        }
    }

    override fun onPause() { island?.collapse?.invoke(); super.onPause() }

    override fun onDestroy() { island?.release?.invoke(); super.onDestroy() }

    override fun onReady() { reload() }

    // ---- data ----
    fun reload() {
        all = queryMedia(this, kind)
        trash = if (hasTrash) queryMedia(this, kind, true) else emptyList()
        loaded = true
        render()
    }

    private fun same(x: List<Media>, y: List<Media>) =
        x.size == y.size && x.indices.all { x[it].id == y[it].id && x[it].label == y[it].label && x[it].name == y[it].name && x[it].artist == y[it].artist }

    private fun refreshIfChanged() {
        val a = queryMedia(this, kind)
        val t = if (hasTrash) queryMedia(this, kind, true) else emptyList()
        if (same(a, all) && same(t, trash)) return
        all = a; trash = t
        render()
    }

    protected fun matches(m: Media): Boolean =
        query.isEmpty() || m.label.lowercase().contains(query) || m.artist.lowercase().contains(query) ||
            m.album.lowercase().contains(query) || m.bucket.lowercase().contains(query) || m.name.lowercase().contains(query)

    // ---- tabs ----
    protected fun applyTabs(names: List<String>) {
        tabs = names
        if (tab >= names.size) tab = 0
        chipRow.removeAllViews()
        names.forEachIndexed { i, n ->
            val on = i == tab
            val chip = tv(n, 14f, if (on) pal.onAccent else pal.dim, 1).apply {
                gravity = Gravity.CENTER; setPadding(dp(18), 0, dp(18), 0)
                background = rbg(if (on) pal.accent else pal.surface, dpf(20f), pal.ripple)
                isClickable = true
                setOnClickListener { selectTab(i) }
            }
            chipRow.addView(chip, LinearLayout.LayoutParams(WRAP, dp(38)).apply { marginEnd = dp(8) })
            if (on) chip.post { chipScroll.smoothScrollTo(maxOf(0, chip.left - dp(60)), 0) }
        }
    }

    private fun applyTabNow(i: Int) {
        tab = i; drill = null
        sel.clear()
        applyTabs(tabs)
        render()
    }

    protected fun selectTab(i: Int, dir: Int = 0) {
        if (i == tab || switching) return
        if (!Theme.anim(this)) { applyTabNow(i); return }
        // tapping a chip slides the same way a swipe would: a later tab arrives from the right
        slideToTab(i, if (dir != 0) dir else if (i > tab) -1 else 1, 0f)
    }

    protected fun refreshSubtitle(default: String) {
        val d = drill
        if (d != null) {
            subtitle.text = "‹  $d"; subtitle.setTextColor(pal.accent)
            subtitle.setOnClickListener { onBackPressed() }
        } else {
            subtitle.text = default; subtitle.setTextColor(pal.dim)
            subtitle.setOnClickListener(null); subtitle.isClickable = false
        }
    }

    // ---- showing content ----
    private fun showEmpty(isEmpty: Boolean) {
        if (isEmpty) {
            val noPerm = !hasMediaPerm()
            emptyText.text = when {
                noPerm -> "Allow access to your media so Jeevan Ai can show it."
                query.isNotEmpty() -> "No matches for \"$query\""
                inTrash() -> "Trash is empty"
                else -> emptyMsg
            }
            emptyBtn.visibility = if (noPerm) View.VISIBLE else View.GONE
            emptyBox.visibility = View.VISIBLE
        } else emptyBox.visibility = View.GONE
    }

    protected fun showMedia(raw: List<Media>, sig0: String, more: ((Media) -> Unit)?) {
        val inTrashTab = sig0.startsWith("trash")
        val items = if (inTrashTab) raw else sorted(raw)
        val sig = if (inTrashTab) sig0 else "$sig0|s$sortIdx"
        shown = items; selectable = true; poolFn = null
        val ad = list.adapter as? MediaRowAdapter
        if (ad != null && sig == lastSig) { ad.items = items; ad.notifyDataSetChanged() }
        else { list.adapter = MediaRowAdapter(this, items, kind, sel, ld, more, ::tapItem, ::longItem); lastSig = sig }
        (list.adapter as? MediaRowAdapter)?.labelMode = when (sortNames().getOrElse(sortIdx) { "Default" }) {
            "Name A–Z", "Name Z–A" -> 1
            "Default" -> if (kind == K_AUDIO) 1 else 0
            "Artist A–Z" -> 2
            else -> 0
        }
        list.onItemClickListener = null; list.onItemLongClickListener = null
        list.visibility = View.VISIBLE; grid.visibility = View.GONE
        showEmpty(items.isEmpty())
        onSelectionChanged()
    }

    protected fun showPhotos(raw: List<Media>, sig0: String) {
        val inTrashTab = sig0.startsWith("trash")
        val items = if (inTrashTab) raw else sorted(raw)
        val sig = if (inTrashTab) sig0 else "$sig0|s$sortIdx"
        shown = items; selectable = true; poolFn = null
        val ad = (list.adapter as? PhotoSectionAdapter)?.takeIf { it.cols == Theme.cols(this) }
        if (ad != null && sig == lastSig) { ad.items = items; ad.notifyDataSetChanged() }
        else { list.adapter = PhotoSectionAdapter(this, items, Theme.cols(this), sel, ld, { store.favs() }, ::tapItem, ::longItem); lastSig = sig }
        list.onItemClickListener = null; list.onItemLongClickListener = null
        list.visibility = View.VISIBLE; grid.visibility = View.GONE
        showEmpty(items.isEmpty())
        onSelectionChanged()
    }

    /** Gives the songs behind a row when rows can be ticked (albums, artists, folders). Null on other lists. */
    private var poolFn: (() -> List<Media>)? = null

    private fun toggleGroup(songs: List<Media>) {
        if (songs.isEmpty()) return
        val ids = songs.map { it.id }
        sel.setMany(ids, !ids.all { sel.has(it) })
    }

    /**
     * [group] makes the rows tickable: long-press a row to start choosing, tap more rows, and every song behind
     * the chosen albums / artists / folders is selected, so the usual actions work on them.
     */
    protected fun showRows(
        rows: List<Row>, sig: String, onClick: (Int) -> Unit, onMore: ((Int) -> Unit)? = null,
        group: ((Int) -> List<Media>)? = null
    ) {
        shown = emptyList(); selectable = group != null
        if (sel.on && group == null) sel.clear()
        poolFn = if (group == null) null else ({ rows.indices.flatMap { group(it) }.distinctBy { it.id } })
        val click: (Int) -> Unit = if (group == null) onClick else { i -> if (sel.on) toggleGroup(group(i)) else onClick(i) }
        val ad = list.adapter as? RowAdapter
        val target: RowAdapter
        if (ad != null && sig == lastSig) { ad.rows = rows; ad.onClick = click; ad.onMore = onMore; target = ad; ad.notifyDataSetChanged() }
        else { target = RowAdapter(this, rows, ld, onMore, click); list.adapter = target; lastSig = sig }
        target.onLongPick = if (group == null) null else { i -> toggleGroup(group(i)) }
        target.isChecked = if (group == null) null else { i -> val g = group(i); g.isNotEmpty() && g.all { sel.has(it.id) } }
        list.onItemClickListener = null; list.onItemLongClickListener = null
        list.visibility = View.VISIBLE; grid.visibility = View.GONE
        showEmpty(rows.isEmpty())
        if (group != null) onSelectionChanged()
    }

    private fun tapItem(m: Media, i: Int) {
        when {
            sel.on -> sel.toggle(m.id)
            else -> openItem(m, i, shown)   // also in Trash: you can look at it before deciding
        }
    }

    private fun longItem(m: Media) { if (!sel.on) sel.begin(m.id) else sel.toggle(m.id) }

    // ---- selection bar ----
    protected fun selectedItems(): List<Media> = (all + trash).filter { sel.has(it.id) }

    private fun onSelectionChanged() {
        if (!::selRow.isInitialized) return
        val on = sel.on
        if (on) {
            selCount.text = if (sel.ids.isEmpty()) "Select items" else if (poolFn != null) "${sel.ids.size} songs selected" else "${sel.ids.size} selected"
            selIcons.removeAllViews()
            val items = selectedItems()
            val selectAll = Act(R.drawable.ic_select_all, "Select all") {
                val pool = poolFn?.invoke() ?: shown
                if (sel.ids.size >= pool.size) sel.clear() else sel.all(pool)
            }
            val rest = if (items.isNotEmpty()) (if (inTrash()) trashActions(items) else selectionActions(items)) else emptyList()
            // Select all and the danger action (Delete) always stay on screen; the other actions go behind "More" when there are many
            val del = rest.lastOrNull { it.danger }
            val others = rest.filter { it !== del }
            val acts = ArrayList<Act>()
            acts.add(selectAll)
            if (others.size <= 2) acts.addAll(others)
            else acts.add(Act(R.drawable.ic_more, "More") { sheet("${sel.ids.size} selected", "", others) })
            if (del != null) acts.add(del)
            for (a in acts) {
                selIcons.addView(ibtn(a.icon, if (a.danger) RED else pal.text, pal.ripple, a.label, 38, 9) { a.run() })
            }
        }
        if (selShown != on) { selShown = on; selRow.vis(on); titleRow.vis(!on) }
        (list.adapter as? BaseAdapter)?.notifyDataSetChanged()
        (grid.adapter as? BaseAdapter)?.notifyDataSetChanged()
    }

    // ---- trash + delete shared by every screen ----
    private fun trashActions(items: List<Media>) = listOf(
        Act(R.drawable.ic_restore, "Restore") { restore(items) },
        Act(R.drawable.ic_delete, "Delete forever", true) { eraseForever(items) }
    )

    protected fun trashSheet(m: Media) {
        sheet(m.label, "In trash", trashActions(listOf(m)))
    }

    protected fun deleteItems(items: List<Media>) {
        if (items.isEmpty()) return
        val n = items.size
        confirmDelete(items, !hasTrash) {
            trashItems(items) { sel.clear(); toast(if (hasTrash) "Moved $n to trash" else "Deleted $n"); reload() }
        }
    }

    private fun restore(items: List<Media>) {
        restoreItems(items) { sel.clear(); toast("Restored"); reload() }
    }

    private fun eraseForever(items: List<Media>) {
        confirmDelete(items, true) {
            eraseItems(items) { sel.clear(); reload() }
        }
    }

    protected fun renameDialog(m: Media) {
        askText("Rename file", "File name", m.name.substringBeforeLast('.'), "Rename") { n ->
            renameItem(m, n) { sel.clear(); toast("Renamed"); reload() }
        }
    }

    // ---- search ----
    private fun toggleSearch() {
        val show = searchBar.visibility != View.VISIBLE
        searchBar.vis(show)
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (show) {
            searchBox.requestFocus(); imm.showSoftInput(searchBox, 0)
        } else {
            query = ""; imm.hideSoftInputFromWindow(searchBox.windowToken, 0)
            if (loaded) render()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            sel.on -> sel.clear()
            searchBar.visibility == View.VISIBLE -> { searchBox.setText(""); toggleSearch() }
            drill != null -> { drill = null; render() }
            else -> super.onBackPressed()
        }
    }
}
