package com.jeevan.media

import android.content.Intent

/** Videos: all, folders and trash, with multi-select, rename, trim, share and delete. */
class VideoActivity : SectionActivity() {
    override val sec = "v"
    override val heading = "Video"
    override val kind = K_VIDEO
    override val emptyMsg = "No videos found on this phone"

    private fun favAct(items: List<Media>): Act {
        val f = store.videoFavs()
        val allFav = items.isNotEmpty() && items.all { f.contains(it.id.toString()) }
        return Act(if (allFav) R.drawable.ic_heart else R.drawable.ic_heart_o, if (allFav) "Remove from favorites" else "Add to favorites") {
            store.setVideoFavs(items.map { it.id }, !allFav); sel.clear(); toast(if (allFav) "Removed from favorites" else "Added to favorites"); render()
        }
    }

    override fun render() {
        if (!loaded) return
        val names = ArrayList<String>(listOf("All videos", "Folders", "Favorites"))
        if (hasTrash) names.add("Trash")
        if (tabs != names) applyTabs(names)
        if (drill != null) {
            val l = all.filter { it.bucket == drill && matches(it) }
            refreshSubtitle("")
            showMedia(l, "f$drill$query", ::videoMore)
            return
        }
        when (tabs[tab]) {
            "All videos" -> {
                refreshSubtitle("${all.size} videos")
                showMedia(all.filter { matches(it) }, "all$query", ::videoMore)
            }
            "Folders" -> {
                val fs = all.map { it.bucket }.distinct().sorted().filter { query.isEmpty() || it.lowercase().contains(query) }
                refreshSubtitle("${fs.size} folders")
                val rows = fs.map { n -> Row(n, "${all.count { it.bucket == n }} videos", icon = R.drawable.ic_folder) }
                showRows(rows, "folders$query", { i -> drill = fs[i]; render() })
            }
            "Favorites" -> {
                val f = store.videoFavs()
                val l = all.filter { f.contains(it.id.toString()) && matches(it) }
                refreshSubtitle("${l.size} favorite videos")
                showMedia(l, "vfav$query${l.size}", ::videoMore)
            }
            else -> {
                val l = trash.filter { matches(it) }
                refreshSubtitle("${l.size} in trash")
                showMedia(l, "trash$query", ::trashSheet)
            }
        }
    }

    override fun openItem(m: Media, index: Int, items: List<Media>) {
        Shared.list = items; Shared.index = index
        open(Intent(this, PlayerActivity::class.java))
    }

    private fun trim(m: Media) { open(Intent(this, TrimActivity::class.java).putExtra("uri", m.uri.toString()).putExtra("name", m.name)) }

    /** Opens the tools screen. Items are passed in the order given (merge uses the selection order). */
    private fun tools(mode: String, items: List<Media>) {
        open(Intent(this, ToolsActivity::class.java).putExtra("mode", mode)
            .putStringArrayListExtra("uris", ArrayList(items.map { it.uri.toString() }))
            .putStringArrayListExtra("names", ArrayList(items.map { it.name })))
    }

    private fun fx(m: Media) {
        open(Intent(this, VideoFxActivity::class.java).putExtra("uri", m.uri.toString()).putExtra("name", m.name))
    }

    private fun frames(m: Media) {
        open(Intent(this, FramesActivity::class.java).putExtra("uri", m.uri.toString()).putExtra("name", m.name).putExtra("id", m.id))
    }

    private fun toolsSheet(items: List<Media>) {
        val a = ArrayList<Act>()
        a.add(Act(R.drawable.ic_tune, "Compress / convert") { tools("compress", items) })
        a.add(Act(R.drawable.ic_music, "Extract audio") { tools("audio", items) })
        a.add(Act(R.drawable.ic_volume, "Remove sound") { tools("mute", items) })
        if (items.size >= 2) a.add(Act(R.drawable.ic_queue, "Merge into one video") {
            tools("merge", sel.ids.mapNotNull { id -> items.find { it.id == id } }.ifEmpty { items })
        })
        if (items.size == 1) {
            a.add(Act(R.drawable.ic_slideshow, "Create GIF") { tools("gif", items) })
            a.add(Act(R.drawable.ic_tune, "Rotate, flip, speed, colour") { fx(items[0]) })
            a.add(Act(R.drawable.ic_slideshow, "Frames, stills, PDF, collage") { frames(items[0]) })
        }
        sheet("Video tools", if (items.size == 1) items[0].label else "${items.size} videos", a)
    }

    private fun videoMore(m: Media) {
        sheet(m.label, m.bucket + "  ·  " + fmtSize(m.size), listOf(
            Act(R.drawable.ic_play, "Play") { openItem(m, shown.indexOf(m).coerceAtLeast(0), shown) },
            Act(R.drawable.ic_content_cut, "Trim video") { trim(m) },
            Act(R.drawable.ic_tune, "Compress, audio, GIF…") { toolsSheet(listOf(m)) },
            Act(R.drawable.ic_tune, "Effects: rotate, flip, speed, colour") { fx(m) },
            Act(R.drawable.ic_slideshow, "Frames, stills, PDF, collage") { frames(m) },
            favAct(listOf(m)),
            Act(R.drawable.ic_rename, "Rename") { renameDialog(m) },
            Act(R.drawable.ic_share, "Share") { shareMedia(listOf(m), K_VIDEO) },
            Act(R.drawable.ic_delete, "Delete", true) { deleteItems(listOf(m)) }
        ))
    }

    override fun selectionActions(items: List<Media>): List<Act> {
        val a = ArrayList<Act>()
        if (items.size == 1) {
            a.add(Act(R.drawable.ic_content_cut, "Trim") { trim(items[0]) })
            a.add(Act(R.drawable.ic_rename, "Rename") { renameDialog(items[0]) })
        }
        a.add(Act(R.drawable.ic_tune, "Video tools") { toolsSheet(items) })
        a.add(favAct(items))
        a.add(Act(R.drawable.ic_share, "Share") { shareMedia(items, K_VIDEO) })
        a.add(Act(R.drawable.ic_delete, "Delete", true) { deleteItems(items) })
        return a
    }
}
