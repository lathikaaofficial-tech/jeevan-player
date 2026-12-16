package com.jeevan.media

import android.content.Intent

/** Photos: grid, albums, favourites and trash, with multi-select, delete, edit, copy/move to album. */
class GalleryActivity : SectionActivity() {
    override val sec = "g"
    override val heading = "Gallery"
    override val kind = K_IMAGE
    override val emptyMsg = "No photos found on this phone"

    override fun render() {
        if (!loaded) return
        val names = ArrayList<String>(listOf("Photos", "Albums", "Favorites", "Tools"))
        if (hasTrash) names.add("Trash")
        if (tabs != names) applyTabs(names)
        if (drill != null) {
            val l = all.filter { it.bucket == drill && matches(it) }
            refreshSubtitle("")
            showPhotos(l, "album$drill$query")
            return
        }
        when (tabs[tab]) {
            "Photos" -> {
                refreshSubtitle("${all.size} photos")
                val hideShots = getSharedPreferences("jm", 0).getBoolean("hide_shots", false)
                showPhotos(all.filter { matches(it) && !(hideShots && it.bucket.contains("screenshot", true)) }, "photos$query$hideShots")
            }
            "Albums" -> {
                val names2 = all.map { it.bucket }.distinct().sorted().filter { query.isEmpty() || it.lowercase().contains(query) }
                refreshSubtitle("${names2.size} albums")
                val rows = names2.map { n -> Row(n, "${all.count { it.bucket == n }} items", all.first { it.bucket == n }.uri) }
                showRows(rows, "albums$query", { i -> drill = names2[i]; render() })
            }
            "Tools" -> {
                refreshSubtitle("")
                val rows = listOf(
                    Row("Private vault", "Photos locked with a PIN or fingerprint", icon = R.drawable.ic_lock),
                    Row("Find duplicates and similar photos", "Free up space safely. You choose what to delete", icon = R.drawable.ic_copy)
                )
                showRows(rows, "gtools", { i ->
                    if (i == 0) open(Intent(this, VaultActivity::class.java)) else open(Intent(this, DuplicatesActivity::class.java))
                })
            }
            "Favorites" -> {
                val f = store.favs()
                val l = all.filter { f.contains(it.id.toString()) && matches(it) }
                refreshSubtitle("${l.size} favorites")
                showPhotos(l, "favs$query${l.size}")
            }
            else -> {
                val l = trash.filter { matches(it) }
                refreshSubtitle("${l.size} in trash")
                showPhotos(l, "trash$query")
            }
        }
    }

    override fun openItem(m: Media, index: Int, items: List<Media>) {
        Shared.list = items; Shared.index = index
        open(Intent(this, ViewerActivity::class.java))
    }

    override fun selectionActions(items: List<Media>): List<Act> {
        val a = ArrayList<Act>()
        val f = store.favs()
        val allFav = items.all { f.contains(it.id.toString()) }
        a.add(Act(if (allFav) R.drawable.ic_heart else R.drawable.ic_heart_o, if (allFav) "Remove from favorites" else "Add to favorites") {
            store.setFavs(items.map { it.id }, !allFav); sel.clear(); render()
        })
        if (items.size == 1) a.add(Act(R.drawable.ic_edit, "Edit") { open(Intent(this, EditActivity::class.java).putExtra("uri", items[0].uri.toString())) })
        a.add(Act(R.drawable.ic_filter, "Batch edit (look, size, quality)") {
            open(Intent(this, BatchActivity::class.java)
                .putStringArrayListExtra("uris", ArrayList(items.map { it.uri.toString() }))
                .putStringArrayListExtra("names", ArrayList(items.map { it.name })))
        })
        if (items.size > 1) a.add(Act(R.drawable.ic_rename, "Rename in order") {
            askText("Rename ${items.size} photos", "Name, e.g. Holiday", "", "Rename") { n ->
                val clean = n.trim().replace(Regex("[^A-Za-z0-9 _-]"), "")
                if (clean.isEmpty()) toast("Use letters or numbers") else renameMany(items, clean) { k -> sel.clear(); toast("Renamed $k photos"); reload() }
            }
        })
        a.add(Act(R.drawable.ic_lock, "Move to private vault") { toVault(items) })
        a.add(Act(R.drawable.ic_share, "Share") { shareMedia(items, K_IMAGE) })
        a.add(Act(R.drawable.ic_copy, "Copy or move to album") { albumSheet(items) })
        a.add(Act(R.drawable.ic_delete, "Delete", true) { deleteItems(items) })
        return a
    }

    /** Encrypts the photos into the private vault, then permanently deletes the originals (after the system asks you). */
    private fun toVault(items: List<Media>) {
        if (!Vault.hasPin(this)) {
            confirm("Set up your vault first", "Choose a PIN, then come back and move your photos in.", "Set PIN") { open(Intent(this, VaultActivity::class.java)) }
            return
        }
        confirm("Move ${items.size} to the private vault?",
            "They are encrypted inside Jeevan Ai and removed from your gallery. Android will ask you to confirm the delete. If you uninstall the app, vault photos are lost.", "Move") {
            toast("Encrypting…")
            Thread {
                val moved = items.filter { Vault.add(this, it.uri, it.name) }
                runOnUiThread {
                    if (moved.isEmpty()) toast("Couldn't move these photos")
                    else eraseItems(moved) { sel.clear(); toast("Moved ${moved.size} to the vault"); reload() }
                }
            }.start()
        }
    }

    private fun albumSheet(items: List<Media>) {
        val buckets = all.map { it.bucket }.distinct().sorted()
        val acts = ArrayList<Act>()
        acts.add(Act(R.drawable.ic_add, "New album") { askText("New album", "Album name", "", "Create") { n -> copyMove(items, n) } })
        buckets.forEach { b -> acts.add(Act(R.drawable.ic_folder, b) { copyMove(items, b) }) }
        sheet("Choose album", "${items.size} item" + if (items.size == 1) "" else "s", acts)
    }

    private fun copyMove(items: List<Media>, album: String) {
        sheet(album, "", listOf(
            Act(R.drawable.ic_copy, "Copy here") {
                val n = items.count { copyToAlbum(this, it, album) != null }
                sel.clear(); toast("Copied $n to $album"); reload()
            },
            Act(R.drawable.ic_move, "Move here") {
                val ok = items.filter { copyToAlbum(this, it, album) != null }
                if (ok.isEmpty()) toast("Couldn't copy") else trashItems(ok) { sel.clear(); toast("Moved ${ok.size} to $album"); reload() }
            }
        ))
    }
}
