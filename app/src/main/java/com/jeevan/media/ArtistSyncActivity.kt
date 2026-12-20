package com.jeevan.media

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.io.IOException

/**
 * "Fix artists online". Songs picked in the Music screen (from songs, albums, artists or folders) are looked up on MusicBrainz.
 * The result is written as "Music director, Singer 1, Singer 2" (or "Music director, BGM" / "Music director, Chorus"),
 * and spellings like "spb", "s.p.bala" and "S. P. Balasubrahmanyam" are brought to one official name.
 * Nothing is saved until the user presses Apply, every row can be corrected by hand, and the last change can be undone.
 */
class ArtistSyncActivity : BaseActivity() {
    private class Item(val m: Media) {
        var md = ""
        var singers: List<String> = emptyList()
        var tail = ""
        var manual: String? = null
        var state = S_WAIT
        var on = false
        fun artist(): String = manual ?: ArtistNames.compose(md, singers, tail)
        fun changes(): Boolean { val a = artist(); return a.isNotBlank() && a != m.artist }
    }

    private companion object {
        const val S_WAIT = 0; const val S_FOUND = 1; const val S_TIDY = 2; const val S_NONE = 3; const val S_EDIT = 4; const val S_ALBUM = 5
        const val UNDO_KEY = "artist_undo"
    }

    private var items = ArrayList<Item>()
    @Volatile private var running = false
    @Volatile private var stopFlag = false
    private lateinit var list: ListView
    private lateinit var subtitle: TextView
    private lateinit var note: TextView
    private lateinit var summary: TextView
    private lateinit var startBtn: TextView
    private lateinit var applyBtn: TextView
    private lateinit var undoBtn: TextView
    private lateinit var busy: FrameLayout
    private lateinit var busyText: TextView

    private val adapter = object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(i: Int): Any = items[i]
        override fun getItemId(i: Int) = items[i].m.id
        override fun getView(i: Int, convert: View?, parent: ViewGroup?): View {
            val p = pal
            val it = items[i]
            val a = this@ArtistSyncActivity
            val shownNew = it.artist()
            val change = it.changes()
            val chip = when (it.state) {
                S_WAIT -> if (running) "Waiting…" else ""
                S_FOUND -> "Found online"
                S_TIDY -> "Names tidied"
                S_NONE -> "Not found online"
                S_EDIT -> "Edited by you"
                else -> "Music director taken from the album"
            }
            return LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(20), a.dp(10), a.dp(16), a.dp(10))
                if (it.on) setBackgroundColor(p.tint(0x2A))
                addView(a.ico(if (it.on) R.drawable.ic_check else R.drawable.ic_person, if (it.on) p.accent else p.dim, 24), LinearLayout.LayoutParams(a.dp(24), a.dp(24)))
                addView(LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(a.tv(it.m.label, 15f, p.text, 1, 1))
                    addView(a.tv(if (change) "Now:  ${it.m.artist}" else it.m.artist, 12.5f, p.dim, 0, 1))
                    if (change) addView(a.tv("New:  $shownNew", 13.5f, p.accent, 1, 2))
                    if (chip.isNotEmpty()) addView(a.tv(chip, 11.5f, p.dim, 0, 1))
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = a.dp(16) })
                addView(a.ibtn(R.drawable.ic_edit, p.dim, p.ripple, "Change this song's artist text", 40, 9) { editRow(it) })
            }
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        val ids = intent.getLongArrayExtra("ids")?.toSet() ?: emptySet()
        if (ids.isEmpty()) { finish(); return }

        subtitle = tv("Loading…", 13f, p.dim, 0, 1)
        undoBtn = textBtn("Undo last", p.accent, p.ripple, p.surface2) { undoLast() }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(16), dp(4))
            addView(ibtn(R.drawable.ic_back, p.text, p.ripple, "Back") { finish() })
            addView(LinearLayout(this@ArtistSyncActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(tv("Fix artists online", 22f, p.text, 2, 1))
                addView(subtitle)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            addView(undoBtn, LinearLayout.LayoutParams(-2, dp(36)))
        }
        note = tv(
            "Looks each song up on MusicBrainz.org and writes the artist as \"Music director, Singer 1, Singer 2\" " +
                "(or \"Music director, BGM\" / \"Music director, Chorus\"). Only the song title, album and artist text are sent. " +
                "About 3 seconds per song. Nothing is changed until you press Apply, and you can fix any row with the pencil.",
            13f, p.dim
        ).apply { setPadding(dp(20), dp(4), dp(20), dp(10)) }
        startBtn = textBtn("Start lookup", p.onAccent, p.ripple, p.accent) {
            if (running) { stopFlag = true } else { startLookup() }
        }

        list = ListView(this).apply {
            divider = null; selector = android.graphics.drawable.ColorDrawable(p.ripple); adapter = this@ArtistSyncActivity.adapter
            setOnItemClickListener { _, _, i, _ ->
                val it = items[i]
                if (it.changes()) { it.on = !it.on; this@ArtistSyncActivity.adapter.notifyDataSetChanged(); updateBar() }
                else toast("Nothing to change for this song yet")
            }
            setOnItemLongClickListener { _, _, i, _ -> editRow(items[i]); true }
        }
        summary = tv("", 13.5f, p.text, 1)
        val mdBtn = textBtn("Music director…", p.accent, p.ripple, p.surface2) { setAllMd() }
        applyBtn = textBtn("Apply", p.onAccent, p.ripple, p.accent) { confirmApply() }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(16), dp(14))
            background = shape(p.surface, 0f)
            addView(summary, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            addView(LinearLayout(this@ArtistSyncActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(mdBtn, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(10) })
                addView(applyBtn, LinearLayout.LayoutParams(0, dp(46), 1f))
            })
        }
        busyText = tv("Saving…", 15f, Color.WHITE, 1).apply { gravity = Gravity.CENTER }
        busy = FrameLayout(this).apply {
            setBackgroundColor(0xE6000000.toInt()); visibility = View.GONE; isClickable = true
            addView(busyText, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop(); setPadding(0, dp(28), 0, 0)
            addView(top, LinearLayout.LayoutParams(-1, -2))
            addView(note, LinearLayout.LayoutParams(-1, -2))
            addView(startBtn, LinearLayout.LayoutParams(-1, dp(46)).apply { setMargins(dp(20), 0, dp(20), dp(10)) })
            addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bar, LinearLayout.LayoutParams(-1, -2))
        }
        setContentView(FrameLayout(this).apply { addView(col, FrameLayout.LayoutParams(-1, -1)); addView(busy, FrameLayout.LayoutParams(-1, -1)) })
        refreshUndo()
        loadSongs(ids)
    }

    private fun loadSongs(ids: Set<Long>) {
        Thread {
            val songs = queryMedia(applicationContext, K_AUDIO).filter { ids.contains(it.id) }.sortedWith(compareBy({ it.album }, { it.title }))
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                items = ArrayList(songs.map { Item(it) })
                subtitle.text = "${items.size} song" + if (items.size == 1) "" else "s"
                adapter.notifyDataSetChanged(); updateBar()
            }
        }.start()
    }

    // ---------------- the online lookup ----------------
    private fun startLookup() {
        if (items.isEmpty() || running) return
        running = true; stopFlag = false
        startBtn.text = "Stop"
        adapter.notifyDataSetChanged()
        val work = ArrayList(items)
        Thread {
            var failures = 0
            var done = 0
            for (it in work) {
                if (stopFlag || isFinishing) break
                try {
                    val c = MusicBrainz.lookup(it.m.title, it.m.album, it.m.artist)
                    failures = 0
                    if (c != null) {
                        it.md = c.composers.joinToString(", ")
                        it.singers = c.singers
                        it.tail = when {
                            c.singers.isNotEmpty() -> ""
                            c.choir -> ArtistNames.CHORUS
                            c.instrumental -> ArtistNames.BGM
                            else -> ArtistNames.guessTail(it.m.title)
                        }
                        it.state = S_FOUND
                    } else tidyNames(it)
                } catch (e: IOException) {
                    failures++
                    if (failures >= 3) {
                        runOnUiThread { if (!isFinishing) message("Can't reach MusicBrainz", "Check the internet connection and try again. Songs already looked up are kept on the screen.") }
                        break
                    }
                    it.state = S_NONE
                } catch (e: Exception) {
                    it.state = S_NONE
                }
                it.on = it.state != S_NONE && it.changes()
                done++
                runOnUiThread { if (!isFinishing) { subtitle.text = "Looked up $done of ${work.size}"; adapter.notifyDataSetChanged(); updateBar() } }
            }
            shareAlbumDirectors(work)
            running = false
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                startBtn.text = "Look up again"
                subtitle.text = "${work.size} songs  ·  ${work.count { it.state == S_FOUND || it.state == S_TIDY || it.state == S_ALBUM }} matched"
                adapter.notifyDataSetChanged(); updateBar()
            }
        }.start()
    }

    /** Not found as a song: still bring each name in the current artist text to its official spelling. */
    private fun tidyNames(it: Item) {
        val parts = ArtistNames.parts(it.m.artist).filter { n -> !n.equals("Unknown artist", true) }
        if (parts.isEmpty()) { it.state = S_NONE; return }
        val fixed = parts.map { n -> (try { MusicBrainz.canonical(n) } catch (e: IOException) { null }) ?: n }
        it.singers = fixed
        it.state = if (ArtistNames.compose("", fixed, "") != it.m.artist) S_TIDY else S_NONE
    }

    /** When every matched song of an album agrees on one music director, songs of that album that were not found get it too (left un-ticked). */
    private fun shareAlbumDirectors(work: List<Item>) {
        for ((_, group) in work.groupBy { it.m.album }) {
            val mds = group.filter { it.state == S_FOUND && it.md.isNotEmpty() }.map { it.md }.distinct()
            if (mds.size != 1) continue
            for (it in group) if (it.state == S_NONE || it.state == S_TIDY) {
                it.md = mds[0]
                if (it.singers.isEmpty()) it.singers = ArtistNames.parts(it.m.artist).filter { n -> !n.equals("Unknown artist", true) }
                if (it.singers.isEmpty()) it.tail = ArtistNames.guessTail(it.m.title)
                it.state = S_ALBUM; it.on = false
            }
        }
    }

    // ---------------- editing a row ----------------
    private fun editRow(it: Item) {
        fun touched() { it.manual = null; it.state = S_EDIT; it.on = it.changes(); adapter.notifyDataSetChanged(); updateBar() }
        fun needMd(then: () -> Unit) {
            if (it.md.isNotBlank()) then() else askText("Music director", "Name of the music director", "", "OK") { n -> it.md = n.trim(); then() }
        }
        val acts = ArrayList<Act>()
        acts.add(Act(R.drawable.ic_edit, "Type the artist text yourself") {
            askText("Artist text", "Music director, Singer 1, Singer 2", it.artist(), "OK") { t ->
                val v = t.trim()
                if (v.isNotEmpty()) { it.manual = v; it.state = S_EDIT; it.on = it.changes(); adapter.notifyDataSetChanged(); updateBar() }
            }
        })
        acts.add(Act(R.drawable.ic_person, "Change the music director") {
            askText("Music director", "Name of the music director", it.md, "OK") { n -> it.md = n.trim(); touched() }
        })
        if (it.singers.isNotEmpty()) acts.add(Act(R.drawable.ic_music, "Music director + singers") { needMd { it.tail = ""; touched() } })
        acts.add(Act(R.drawable.ic_equalizer, "Music director + BGM") { needMd { it.tail = ArtistNames.BGM; touched() } })
        acts.add(Act(R.drawable.ic_headphones, "Music director + Chorus") { needMd { it.tail = ArtistNames.CHORUS; touched() } })
        acts.add(Act(R.drawable.ic_close, "Leave this song as it is") { it.on = false; adapter.notifyDataSetChanged(); updateBar() })
        sheet(it.m.label, "Now: ${it.m.artist}", acts)
    }

    private fun setAllMd() {
        if (items.isEmpty()) return
        askText("Music director for all", "Name used for every song here", "", "Use for all") { n ->
            val v = n.trim()
            if (v.isEmpty()) return@askText
            for (it in items) {
                if (it.manual != null) continue
                it.md = v
                if (it.singers.isEmpty() && it.tail.isEmpty()) it.singers = ArtistNames.parts(it.m.artist).filter { x -> !x.equals("Unknown artist", true) }
                if (it.state == S_WAIT || it.state == S_NONE) it.state = S_EDIT
                it.on = it.changes()
            }
            adapter.notifyDataSetChanged(); updateBar()
        }
    }

    private fun updateBar() {
        val n = items.count { it.on && it.changes() }
        summary.text = when {
            items.isEmpty() -> "Loading songs…"
            n == 0 -> "No changes chosen yet"
            else -> "$n of ${items.size} songs will change"
        }
        applyBtn.alpha = if (n == 0) 0.4f else 1f
        applyBtn.isEnabled = n > 0
    }

    // ---------------- saving and undo ----------------
    private fun confirmApply() {
        val chosen = items.filter { it.on && it.changes() }
        if (chosen.isEmpty()) return
        confirm(
            "Change artist of ${chosen.size} song" + if (chosen.size == 1) "?" else "s?",
            "The artist text is written into each song file, using a temporary copy first so a failed write never damages the original. " +
                "Songs Android won't let us change are updated inside Jeevan Ai only. You can undo this afterwards with \"Undo last\".",
            "Apply"
        ) { apply(chosen) }
    }

    private fun apply(chosen: List<Item>) {
        val sp = getSharedPreferences("jm", 0)
        // remember how every song looked, before anything is touched
        sp.edit().putString(UNDO_KEY, chosen.joinToString("\n") { "${it.m.id}\u0001${it.m.artist.replace('\n', ' ')}" }).apply()
        writeArtists(chosen.map { it.m to it.artist() }, onStart = { busyText.text = "Saving ${chosen.size} songs…"; busy.visibility = View.VISIBLE }) { inFile, inApp ->
            busy.visibility = View.GONE
            toast(if (inApp == 0) "Updated $inFile songs" else "Updated $inFile in the files, $inApp inside Jeevan Ai only")
            refreshUndo()
            loadSongs(items.map { it.m.id }.toSet())
        }
    }

    private fun refreshUndo() {
        val has = !getSharedPreferences("jm", 0).getString(UNDO_KEY, null).isNullOrEmpty()
        undoBtn.visibility = if (has) View.VISIBLE else View.GONE
    }

    private fun undoLast() {
        val sp = getSharedPreferences("jm", 0)
        val saved = sp.getString(UNDO_KEY, null) ?: return
        val old = saved.split('\n').mapNotNull { l -> l.split('\u0001').let { if (it.size == 2) it[0].toLongOrNull()?.let { id -> id to it[1] } else null } }.toMap()
        if (old.isEmpty()) return
        confirm("Undo the last artist change?", "Puts the old artist text back on ${old.size} song" + if (old.size == 1) "." else "s.", "Undo") {
            Thread {
                val songs = queryMedia(applicationContext, K_AUDIO).filter { old.containsKey(it.id) }
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    writeArtists(songs.map { it to (old[it.id]?.takeIf { a -> !a.equals("Unknown artist", true) } ?: "") }, onStart = { busyText.text = "Restoring…"; busy.visibility = View.VISIBLE }) { f, a ->
                        busy.visibility = View.GONE
                        sp.edit().remove(UNDO_KEY).apply()
                        toast("Restored ${f + a} songs")
                        refreshUndo()
                        loadSongs(items.map { it.m.id }.toSet())
                    }
                }
            }.start()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (running) stopFlag = true; super.onBackPressed() }
    override fun onDestroy() { stopFlag = true; super.onDestroy() }
}
