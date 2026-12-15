package com.jeevan.media

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

const val RED = 0xFFEF4444.toInt()

fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
fun Context.dpf(v: Float) = v * resources.displayMetrics.density

fun shape(fill: Int, r: Float): GradientDrawable = GradientDrawable().apply { setColor(fill); cornerRadius = r }

fun ovalShape(fill: Int): GradientDrawable = GradientDrawable().apply { setShape(GradientDrawable.OVAL); setColor(fill) }

/** Card background: fill plus a 1dp hairline border in dark themes. */
fun card(fill: Int, r: Float, p: Pal): GradientDrawable = shape(fill, r).apply {
    if (p.edge != 0) setStroke(maxOf(1, android.content.res.Resources.getSystem().displayMetrics.density.toInt()), p.edge)
}

/** Rounded background with a ripple on top. Pass fill = 0 for a transparent base. Optional hairline stroke colour. */
fun rbg(fill: Int, r: Float, rc: Int, stroke: Int = 0): Drawable {
    val content: Drawable? = if (fill == 0) null else shape(fill, r).apply {
        if (stroke != 0) setStroke(maxOf(1, android.content.res.Resources.getSystem().displayMetrics.density.toInt()), stroke)
    }
    return RippleDrawable(ColorStateList.valueOf(rc), content, shape(Color.WHITE, r))
}

fun ovalRipple(fill: Int, rc: Int): Drawable {
    val content: Drawable? = if (fill == 0) null else ovalShape(fill)
    return RippleDrawable(ColorStateList.valueOf(rc), content, ovalShape(Color.WHITE))
}

fun View.clipRound(rPx: Float) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, rPx) }
    }
    clipToOutline = true
}

/** Small "press down" squash animation. Respects the animations setting. */
@SuppressLint("ClickableViewAccessibility")
fun View.pressable(scale: Float = 0.9f) {
    setOnTouchListener { v, e ->
        if (Theme.anim(v.context)) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(scale).scaleY(scale).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
                else -> {}
            }
        }
        false
    }
}

/** Fade a view in or out. Falls back to a plain visibility change when animations are off. */
fun View.vis(on: Boolean) {
    animate().cancel()
    if (!Theme.anim(context)) { alpha = 1f; visibility = if (on) View.VISIBLE else View.GONE; return }
    if (on) {
        if (visibility != View.VISIBLE) { alpha = 0f; visibility = View.VISIBLE }
        animate().alpha(1f).setDuration(180).start()
    } else if (visibility == View.VISIBLE) {
        animate().alpha(0f).setDuration(160).withEndAction { visibility = View.GONE }.start()
    }
}

/** Little bounce used on play buttons and favourite hearts. */
fun View.bounce() {
    if (!Theme.anim(context)) return
    scaleX = 0.8f; scaleY = 0.8f
    animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
}

fun Context.tv(s: String, sp: Float, color: Int, weight: Int = 0, lines: Int = 0): TextView = TextView(this).apply {
    text = s; textSize = sp; setTextColor(color)
    typeface = when (weight) {
        1 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        2 -> Typeface.DEFAULT_BOLD
        else -> Typeface.DEFAULT
    }
    if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
}

fun Context.ico(res: Int, tint: Int, sizeDp: Int = 24): ImageView = ImageView(this).apply {
    setImageResource(res); setColorFilter(tint); scaleType = ImageView.ScaleType.FIT_CENTER
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
}

fun Context.ibtn(
    res: Int, tint: Int, rc: Int, desc: String, size: Int = 44, pad: Int = 10, fill: Int = 0, onClick: () -> Unit
): ImageView = ImageView(this).apply {
    setImageResource(res); setColorFilter(tint); scaleType = ImageView.ScaleType.FIT_CENTER
    setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
    background = ovalRipple(fill, rc)
    contentDescription = desc; isClickable = true; isFocusable = true
    layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    setOnClickListener { onClick() }
    pressable()
}

/** A rounded text button (used in dialogs and chips). */
fun Context.textBtn(label: String, color: Int, rc: Int, fill: Int = 0, onClick: () -> Unit): TextView =
    tv(label, 15f, color, 1).apply {
        gravity = Gravity.CENTER
        setPadding(dp(18), dp(10), dp(18), dp(10))
        background = rbg(fill, dpf(22f), rc)
        isClickable = true; isFocusable = true
        setOnClickListener { onClick() }
        pressable(0.95f)
    }

fun fmtSize(b: Long): String = when {
    b >= (1L shl 30) -> "%.1f GB".format(b / 1073741824.0)
    b >= (1L shl 20) -> "%.1f MB".format(b / 1048576.0)
    b >= 1024 -> "%d KB".format(b / 1024)
    else -> "$b B"
}

fun fmtDur(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun clean(s: String?, fallback: String): String = if (s.isNullOrBlank() || s == "<unknown>") fallback else s

// ---------------------------------------------------------------------------------------------
// Dialogs: everything is drawn with our own palette so they match the light / dark theme.
// ---------------------------------------------------------------------------------------------

/** One row in a bottom sheet. icon = 0 means no icon. */
class Act(val icon: Int, val label: String, val danger: Boolean = false, val on: Boolean = false, val run: () -> Unit)

fun Activity.sheet(title: String, sub: String, acts: List<Act>) {
    val p = Theme.pal(this)
    val d = Dialog(this, R.style.Sheet)
    val r = dpf(26f)
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(p.surface); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            if (p.edge != 0) setStroke(maxOf(1, resources.displayMetrics.density.toInt()), p.edge)
        }
        setPadding(0, dp(10), 0, dp(12))
    }
    root.addView(View(this).apply { background = shape((p.dim and 0x00FFFFFF) or 0x55000000, dpf(2f)) },
        LinearLayout.LayoutParams(dp(36), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12) })
    if (title.isNotEmpty()) {
        root.addView(tv(title, 17f, p.text, 2, 1).apply { setPadding(dp(24), 0, dp(24), 0) })
        if (sub.isNotEmpty()) root.addView(tv(sub, 13f, p.dim, 0, 1).apply { setPadding(dp(24), dp(2), dp(24), 0) })
        root.addView(View(this), LinearLayout.LayoutParams(1, dp(8)))
    }
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(10), 0) }
    for (a in acts) {
        val color = if (a.danger) RED else p.text
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            background = rbg(0, dpf(14f), p.ripple)
            isClickable = true
            setOnClickListener { d.dismiss(); a.run() }
        }
        if (a.icon != 0) row.addView(ico(a.icon, if (a.danger) RED else p.dim, 22))
        row.addView(tv(a.label, 16f, color).apply { setPadding(if (a.icon != 0) dp(16) else dp(4), 0, 0, 0) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (a.on) row.addView(ico(R.drawable.ic_check, p.accent, 22))
        col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
    }
    val sv = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(col) }
    root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    d.setContentView(root)
    d.window?.apply {
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setGravity(Gravity.BOTTOM)
    }
    d.show()
}

/** Pick one option from a list; the current one gets a tick. */
fun Activity.choose(title: String, options: List<String>, current: Int, cb: (Int) -> Unit) {
    sheet(title, "", options.mapIndexed { i, s -> Act(0, s, false, i == current) { cb(i) } })
}

private fun Activity.cardBox(p: Pal): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    background = card(p.surface, dpf(26f), p)
    setPadding(dp(24), dp(24), dp(24), dp(14))
}

private fun Activity.showCard(d: Dialog, box: View) {
    d.setContentView(box)
    d.window?.setLayout(minOf(resources.displayMetrics.widthPixels - dp(48), dp(360)), WindowManager.LayoutParams.WRAP_CONTENT)
    d.show()
}

fun Activity.message(title: String, msg: String) {
    val p = Theme.pal(this)
    val d = Dialog(this, R.style.Card)
    val box = cardBox(p)
    box.addView(tv(title, 19f, p.text, 2, 2))
    box.addView(tv(msg, 14.5f, p.dim).apply { setPadding(0, dp(10), 0, dp(16)); setLineSpacing(0f, 1.15f) })
    val row = LinearLayout(this).apply { gravity = Gravity.END }
    row.addView(textBtn("OK", p.accent, p.ripple) { d.dismiss() })
    box.addView(row)
    showCard(d, box)
}

fun Activity.confirm(title: String, msg: String, ok: String, danger: Boolean = false, run: () -> Unit) {
    val p = Theme.pal(this)
    val d = Dialog(this, R.style.Card)
    val box = cardBox(p)
    box.addView(tv(title, 19f, p.text, 2, 2))
    box.addView(tv(msg, 14.5f, p.dim).apply { setPadding(0, dp(10), 0, dp(18)); setLineSpacing(0f, 1.15f) })
    val row = LinearLayout(this).apply { gravity = Gravity.END }
    row.addView(textBtn("Cancel", p.dim, p.ripple) { d.dismiss() })
    row.addView(textBtn(ok, if (danger) RED else p.accent, p.ripple) { d.dismiss(); run() })
    box.addView(row)
    showCard(d, box)
}

/** A dialog with one or more text boxes. fields = list of (hint, initial value). */
fun Activity.form(title: String, fields: List<Pair<String, String>>, ok: String = "Save", cb: (List<String>) -> Unit) {
    val p = Theme.pal(this)
    val d = Dialog(this, R.style.Card)
    val box = cardBox(p)
    box.addView(tv(title, 19f, p.text, 2, 2))
    val edits = ArrayList<EditText>()
    for ((hint, initial) in fields) {
        val e = EditText(this).apply {
            setText(initial); this.hint = hint
            setTextColor(p.text); setHintTextColor(p.dim); textSize = 16f
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            setSelectAllOnFocus(true)
            background = shape(p.surface2, dpf(14f))
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        edits.add(e)
        box.addView(e, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
    }
    val row = LinearLayout(this).apply { gravity = Gravity.END; setPadding(0, dp(18), 0, 0) }
    row.addView(textBtn("Cancel", p.dim, p.ripple) { d.dismiss() })
    row.addView(textBtn(ok, p.accent, p.ripple) {
        val vals = edits.map { it.text.toString().trim() }
        if (vals.all { it.isEmpty() }) return@textBtn
        d.dismiss(); cb(vals)
    })
    box.addView(row)
    d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    showCard(d, box)
    edits.firstOrNull()?.requestFocus()
}

fun Activity.askText(title: String, hint: String = "", initial: String = "", ok: String = "OK", cb: (String) -> Unit) {
    form(title, listOf(hint to initial), ok) { cb(it[0]) }
}

fun Activity.shareMedia(items: List<Media>, kind: Int) {
    if (items.isEmpty()) return
    val mime = when (kind) { K_AUDIO -> "audio/*"; K_VIDEO -> "video/*"; else -> "image/*" }
    val i = if (items.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, items[0].uri)
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(items.map { it.uri }))
    i.type = mime
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try { startActivity(Intent.createChooser(i, "Share")) } catch (e: Exception) { toast("Nothing can share this") }
}

/** Open another screen with the slide animation. */
fun Activity.open(i: Intent) {
    startActivity(i)
    if (Theme.anim(this)) overridePendingTransition(R.anim.slide_in_right, R.anim.shift_out_left) else overridePendingTransition(0, 0)
}

/** Three little bars that dance while music plays. */
class EqBars(c: Context, private val barColor: Int) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 900; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }
    var playing = false
        set(v) {
            field = v
            if (v && Theme.anim(context)) { if (!anim.isStarted) anim.start() } else { anim.cancel(); phase = 0f }
            invalidate()
        }

    init { paint.color = barColor }

    override fun onDraw(c: Canvas) {
        val w = width / 5f
        for (i in 0..2) {
            val f = if (playing) 0.35f + 0.65f * (0.5f + 0.5f * Math.sin(phase * 2 * Math.PI + i * 2.1).toFloat()) else 0.3f
            val h = height * f
            val l = w * (i * 2)
            c.drawRoundRect(l, height - h, l + w, height.toFloat(), w / 2, w / 2, paint)
        }
    }

    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
}

/** A frame that is always as tall as it is wide (photo grid cells). */
class SquareFrame(c: Context) : FrameLayout(c) {
    override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, w) }
}

/** Colours a SeekBar with the accent colour. */
fun android.widget.SeekBar.style(p: Pal) {
    progressTintList = ColorStateList.valueOf(p.accent)
    thumbTintList = ColorStateList.valueOf(p.accent)
    progressBackgroundTintList = ColorStateList.valueOf((p.dim and 0x00FFFFFF) or 0x55000000)
}
