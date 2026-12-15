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
import android.view.View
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
    private lateinit var selectBtn: ImageView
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
        host = FrameLayout(this).apply { setBackgroundColor(p.bg) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        host.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        // Row 1: select button | (island floats here) | settings
        selectBtn = ibtn(R.drawable.ic_checklist, p.text, p.ripple, "Select items") {
            if (selectable) sel.start() else toast("Open a list of items to select them")
        }
        val settingsBtn = ibtn(R.drawable.ic_settings, p.text, p.ripple, "Settings") { open(Intent(this, SettingsActivity::class.java)) }
        val row1 = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(8), 0)
            addView(selectBtn)
            addView(View(this@SectionActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(settingsBtn)
        }
        col.addView(row1, LinearLayout.LayoutParams(MATCH, dp(54)))

        // Row 2: title + subtitle + search, replaced by the selection bar while selecting
        subtitle = tv("", 13f, p.dim, 0, 1)
        val tcol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(tv(heading, 28f, p.text, 2, 1))
            addView(subtitle)
        }
        titleRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), 0, dp(8), 0)
            addView(tcol, LinearLayout.LayoutParams(0, WRAP, 1f))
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
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(chipRow) }
        col.addView(hs, LinearLayout.LayoutParams(MATCH, dp(50)))

        // Content
        body = FrameLayout(this)
        list = ListView(this).apply {
            divider = null; dividerHeight = 0; selector = ColorDrawable(Color.TRANSPARENT)
            overScrollMode = View.OVER_SCROLL_NEVER; isFastScrollEnabled = true; visibility = View.GONE
        }
        grid = GridView(this).apply {
            numColumns = Theme.cols(this@SectionActivity); horizontalSpacing = dp(3); verticalSpacing = dp(3)
            setPadding(dp(4), dp(2), dp(4), dp(2)); clipToPadding = false
            selector = ColorDrawable(Color.TRANSPARENT)
            overScrollMode = View.OVER_SCROLL_NEVER; isFastScrollEnabled = true; visibility = View.GONE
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
        body.addView(emptyBox, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        col.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        bottom = FrameLayout(this)
        col.addView(bottom, LinearLayout.LayoutParams(MATCH, WRAP))

        onFrame()
        setContentView(host)
        island = Island.attach(this, sec, host)
        ensurePerms()
    }

    override fun onResume() {
        super.onResume()
        if (loaded) refreshIfChanged()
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
        }
    }

    protected fun selectTab(i: Int) {
        if (i == tab) return
        tab = i; drill = null
        sel.clear()
        applyTabs(tabs)
        if (Theme.anim(this)) { body.alpha = 0f; body.animate().alpha(1f).setDuration(220).start() }
        render()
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
                noPerm -> "Allow access to your media so Jeevan Media can show it."
                query.isNotEmpty() -> "No matches for \"$query\""
                inTrash() -> "Trash is empty"
                else -> emptyMsg
            }
            emptyBtn.visibility = if (noPerm) View.VISIBLE else View.GONE
            emptyBox.visibility = View.VISIBLE
        } else emptyBox.visibility = View.GONE
    }

    protected fun showMedia(items: List<Media>, sig: String, more: ((Media) -> Unit)?) {
        shown = items; selectable = true; selectBtn.alpha = 1f
        val ad = list.adapter as? MediaRowAdapter
        if (ad != null && sig == lastSig) { ad.items = items; ad.notifyDataSetChanged() }
        else { list.adapter = MediaRowAdapter(this, items, kind, sel, ld, more); lastSig = sig }
        list.setOnItemClickListener { _, _, i, _ -> (list.adapter as? MediaRowAdapter)?.items?.getOrNull(i)?.let { tapItem(it, i) } }
        list.setOnItemLongClickListener { _, _, i, _ -> (list.adapter as? MediaRowAdapter)?.items?.getOrNull(i)?.let { longItem(it) }; true }
        list.visibility = View.VISIBLE; grid.visibility = View.GONE
        showEmpty(items.isEmpty())
        onSelectionChanged()
    }

    protected fun showPhotos(items: List<Media>, sig: String) {
        shown = items; selectable = true; selectBtn.alpha = 1f
        val ad = grid.adapter as? PhotoAdapter
        if (ad != null && sig == lastSig) { ad.items = items; ad.notifyDataSetChanged() }
        else { grid.adapter = PhotoAdapter(this, items, sel, ld) { store.favs() }; lastSig = sig }
        grid.setOnItemClickListener { _, _, i, _ -> (grid.adapter as? PhotoAdapter)?.items?.getOrNull(i)?.let { tapItem(it, i) } }
        grid.setOnItemLongClickListener { _, _, i, _ -> (grid.adapter as? PhotoAdapter)?.items?.getOrNull(i)?.let { longItem(it) }; true }
        grid.visibility = View.VISIBLE; list.visibility = View.GONE
        showEmpty(items.isEmpty())
        onSelectionChanged()
    }

    protected fun showRows(
        rows: List<Row>, sig: String, onClick: (Int) -> Unit, onMore: ((Int) -> Unit)? = null
    ) {
        shown = emptyList(); selectable = false; selectBtn.alpha = 0.35f
        if (sel.on) sel.clear()
        val ad = list.adapter as? RowAdapter
        if (ad != null && sig == lastSig) { ad.rows = rows; ad.notifyDataSetChanged() }
        else { list.adapter = RowAdapter(this, rows, ld, onMore); lastSig = sig }
        list.setOnItemClickListener { _, _, i, _ -> onClick(i) }
        list.setOnItemLongClickListener { _, _, i, _ -> onMore?.invoke(i); onMore != null }
        list.visibility = View.VISIBLE; grid.visibility = View.GONE
        showEmpty(rows.isEmpty())
    }

    private fun tapItem(m: Media, i: Int) {
        when {
            sel.on -> sel.toggle(m.id)
            inTrash() -> trashSheet(m)
            else -> openItem(m, i, shown)
        }
    }

    private fun longItem(m: Media) { if (!sel.on) sel.begin(m.id) else sel.toggle(m.id) }

    // ---- selection bar ----
    protected fun selectedItems(): List<Media> = (all + trash).filter { sel.has(it.id) }

    private fun onSelectionChanged() {
        if (!::selRow.isInitialized) return
        val on = sel.on
        if (on) {
            selCount.text = if (sel.ids.isEmpty()) "Select items" else "${sel.ids.size} selected"
            selIcons.removeAllViews()
            val items = selectedItems()
            val acts = ArrayList<Act>()
            acts.add(Act(R.drawable.ic_select_all, "Select all") { if (sel.ids.size >= shown.size) sel.clear() else sel.all(shown) })
            if (items.isNotEmpty()) acts.addAll(if (inTrash()) trashActions(items) else selectionActions(items))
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

    private fun trashSheet(m: Media) {
        sheet(m.label, "In trash", trashActions(listOf(m)))
    }

    protected fun deleteItems(items: List<Media>) {
        if (items.isEmpty()) return
        val n = items.size
        val run = { trashItems(items) { sel.clear(); toast(if (hasTrash) "Moved $n to trash" else "Deleted $n"); reload() } }
        if (hasTrash) run()
        else confirm("Delete ${if (n == 1) "this item" else "$n items"}?", "This removes the file from your phone for good.", "Delete", true) { run() }
    }

    private fun restore(items: List<Media>) {
        restoreItems(items) { sel.clear(); toast("Restored"); reload() }
    }

    private fun eraseForever(items: List<Media>) {
        confirm("Delete forever?", "This can't be undone.", "Delete", true) {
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
