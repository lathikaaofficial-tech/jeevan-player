package com.jeevan.media

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Home-screen widget: current song, previous / play-pause / next. Tapping the card opens the app. */
class MusicWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        for (id in ids) mgr.updateAppWidget(id, build(ctx))
    }

    companion object {
        const val ACT_TOGGLE = "com.jeevan.media.TOGGLE"
        const val ACT_NEXT = "com.jeevan.media.NEXT"
        const val ACT_PREV = "com.jeevan.media.PREV"

        private fun svc(ctx: Context, action: String, code: Int): PendingIntent =
            PendingIntent.getService(ctx, code, Intent(ctx, PlaybackService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        fun build(ctx: Context): RemoteViews {
            val p = ctx.getSharedPreferences("jm", 0)
            val rv = RemoteViews(ctx.packageName, R.layout.widget_music)
            rv.setTextViewText(R.id.w_title, p.getString("w_title", null) ?: "Jeevan Media")
            rv.setTextViewText(R.id.w_artist, p.getString("w_artist", null) ?: "Tap play to start your music")
            rv.setImageViewResource(R.id.w_play, if (p.getBoolean("w_play", false)) R.drawable.ic_pause else R.drawable.ic_play)
            rv.setOnClickPendingIntent(R.id.w_prev, svc(ctx, ACT_PREV, 1))
            rv.setOnClickPendingIntent(R.id.w_play, svc(ctx, ACT_TOGGLE, 2))
            rv.setOnClickPendingIntent(R.id.w_next, svc(ctx, ACT_NEXT, 3))
            rv.setOnClickPendingIntent(
                R.id.w_root,
                PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
            return rv
        }

        /** Called by the playback service whenever the song or play state changes. */
        fun push(ctx: Context, title: String, artist: String, playing: Boolean) {
            ctx.getSharedPreferences("jm", 0).edit().putString("w_title", title).putString("w_artist", artist).putBoolean("w_play", playing).apply()
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, MusicWidget::class.java))
            if (ids.isNotEmpty()) mgr.updateAppWidget(ids, build(ctx))
        }
    }
}
