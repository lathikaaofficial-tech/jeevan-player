package com.jeevan.media

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.AbsListView
import android.widget.ListView

/** A list adapter that can name what is at a position (a date, a letter…), shown in the scroll bubble. */
interface Labeled { fun labelAt(pos: Int): String }

/**
 * A scroll handle for long lists. It sits over the list but only reacts when the finger lands on the handle
 * itself, and the handle only shows while the list is moving. Touching a photo near the right edge always opens that photo.
 * Drag the handle and a bubble names where you are (the date of the photos, or the letter of the songs).
 */
class FastScroller(c: Context, private val list: ListView, private val p: Pal) : View(c) {
    private val den = c.resources.displayMetrics.density
    private fun dp(v: Int) = (v * den).toInt()
    private fun dpf(v: Float) = v * den

    private val handleW = dp(30)
    private val handleH = dp(56)
    private val margin = dp(6)
    private val grabPadX = dp(14)   // extra room around the handle so it is easy to grab
    private val grabPadY = dp(14)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.accent }
    private val grip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.onAccent; style = Paint.Style.STROKE; strokeWidth = dpf(2.2f); strokeCap = Paint.Cap.ROUND }
    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.surface2 or 0xFF000000.toInt() }
    private val bubbleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.accent; style = Paint.Style.STROKE; strokeWidth = dpf(2f) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.text; textSize = dpf(17f); isFakeBoldText = true; textAlign = Paint.Align.CENTER }

    private var handleTop = 0f
    private var dragging = false
    private var showing = false
    private var label = ""
    private val hideTask = Runnable { if (!dragging) fadeTo(false) }

    init {
        alpha = 0f
        list.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(v: AbsListView, state: Int) {
                if (state == AbsListView.OnScrollListener.SCROLL_STATE_IDLE) scheduleHide()
            }
            override fun onScroll(v: AbsListView, first: Int, visible: Int, total: Int) {
                if (dragging) return
                if (total <= visible * 2 || visible == 0) { if (showing) fadeTo(false); return }
                updateFromList()
                fadeTo(true); scheduleHide()
            }
        })
    }

    private fun trackH() = (height - handleH).coerceAtLeast(1)

    private fun updateFromList() {
        val total = list.count; val vis = list.childCount
        if (total <= vis || vis == 0) return
        val first = list.firstVisiblePosition
        val c0 = list.getChildAt(0)
        val part = if (c0 != null && c0.height > 0) (-c0.top).toFloat() / c0.height else 0f
        val frac = ((first + part) / (total - vis)).coerceIn(0f, 1f)
        handleTop = frac * trackH()
        invalidate()
    }

    private fun fadeTo(on: Boolean) {
        if (showing == on) return
        showing = on
        animate().cancel()
        animate().alpha(if (on) 1f else 0f).setDuration(if (on) 120L else 300L).start()
    }

    private fun scheduleHide() { removeCallbacks(hideTask); postDelayed(hideTask, 1400) }

    private fun onHandle(x: Float, y: Float): Boolean {
        val left = width - margin - handleW - grabPadX
        return x >= left && y >= handleTop - grabPadY && y <= handleTop + handleH + grabPadY
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // not showing, or finger is not on the handle: let the photos underneath have the touch
                if (!showing || alpha < 0.5f || !onHandle(e.x, e.y)) return false
                dragging = true
                removeCallbacks(hideTask)
                parent.requestDisallowInterceptTouchEvent(true)
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                dragTo(e.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (dragging) { dragTo(e.y); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false; label = ""; invalidate(); scheduleHide(); return true
            }
        }
        return dragging
    }

    private fun dragTo(y: Float) {
        val total = list.count; val vis = list.childCount
        if (total <= vis || vis == 0) return
        handleTop = (y - handleH / 2f).coerceIn(0f, trackH().toFloat())
        val frac = handleTop / trackH()
        val pos = Math.round(frac * (total - vis)).coerceIn(0, total - 1)
        list.setSelectionFromTop(pos, 0)
        val l = (list.adapter as? Labeled)?.labelAt(pos) ?: ""
        if (l != label) { label = l; if (l.isNotEmpty()) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val r = RectF(width - margin - handleW.toFloat(), handleTop, width - margin.toFloat(), handleTop + handleH)
        val rad = handleW / 2f
        c.drawRoundRect(r, rad, rad, fill)
        // two small arrows, up and down
        val cx = r.centerX(); val cy = r.centerY(); val a = dpf(5f)
        c.drawLine(cx - a, cy - a * 0.9f, cx, cy - a * 1.9f, grip); c.drawLine(cx, cy - a * 1.9f, cx + a, cy - a * 0.9f, grip)
        c.drawLine(cx - a, cy + a * 0.9f, cx, cy + a * 1.9f, grip); c.drawLine(cx, cy + a * 1.9f, cx + a, cy + a * 0.9f, grip)
        if (dragging && label.isNotEmpty()) {
            val w = text.measureText(label) + dpf(36f); val h = dpf(48f)
            val right = r.left - dpf(14f)
            val top = (r.centerY() - h / 2f).coerceIn(dpf(4f), height - h - dpf(4f))
            val b = RectF(right - w, top, right, top + h)
            c.drawRoundRect(b, h / 2f, h / 2f, bubbleFill)
            c.drawRoundRect(b, h / 2f, h / 2f, bubbleStroke)
            c.drawText(label, b.centerX(), b.centerY() - (text.descent() + text.ascent()) / 2f, text)
        }
    }
}
