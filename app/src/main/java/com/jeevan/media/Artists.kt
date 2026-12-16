package com.jeevan.media

import android.content.Context

/** Songs often carry several singers in one tag, e.g. "Singer 1, Singer 2". This splits them so each singer gets the song. */
object Artists {
    fun enabled(c: Context) = c.applicationContext.getSharedPreferences("jm", Context.MODE_PRIVATE).getBoolean("split_artists", true)

    fun split(raw: String?, on: Boolean): List<String> {
        val r = raw?.trim().orEmpty()
        if (!on || r.isEmpty()) return listOf(r)
        val parts = r.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return if (parts.isEmpty()) listOf(r) else parts
    }
}
