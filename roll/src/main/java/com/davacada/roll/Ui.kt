package com.davacada.roll

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.random.Random

/** Matt black with grain, warm off-white text, amber for what's active. No boxes around buttons. */
/** The app's colours: set from the chosen theme ([Themes.use]) before any screen is built. */
object C {
    const val BLACK = 0xFF000000.toInt()
    @JvmField var BG = 0xFF000000.toInt()
    @JvmField var TEXT = 0xFFEFE8DF.toInt()
    @JvmField var SUB = 0xFF9A9086.toInt()
    @JvmField var FAINT = 0xFF6B6259.toInt()
    /** The accent (amber in the default theme). */
    @JvmField var AMBER = 0xFFF2A541.toInt()
    /** Ink on top of the accent. */
    @JvmField var ON = 0xFF141008.toInt()
    @JvmField var SURF = 0xFF141414.toInt()
    @JvmField var BAR = 0xFF2A2B2F.toInt()
    @JvmField var PANEL = 0xF20C0C0C.toInt()
    @JvmField var PLAYHEAD = 0xFFE5483B.toInt()
    @JvmField var MONO_ALL = false
    @JvmField var DENSITY = 3f
    @JvmField var SHEET = 0xFF0D0D0D.toInt()
    const val LINE = 0x1FFFFFFF
    const val MONO = "monospace"
}

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
fun Context.dpf(v: Float) = v * resources.displayMetrics.density

/** The background: matt black with a fine grain, one speck per screen pixel. */
fun Context.grain(): Drawable {
    val n = 256
    val r = Random(9)
    val px = IntArray(n * n) {
        val v = r.nextFloat()
        val t = Themes.current
        when { v > 0.8f -> Themes.alpha(t.grain, ((5 + r.nextInt(9)) * t.grainAmount).coerceAtMost(60f) / 255f); else -> 0 }
    }
    val t = Themes.current
    if (t.pattern == "scan") for (y in 0 until n) if (y % 3 == 0) for (x in 0 until n) px[y * n + x] = 0x1A000000.toInt()
    if (t.pattern == "dots") {
        // halftone: a soft dot every 12 px, in the ink of the overprint
        for (y in 0 until n) for (x in 0 until n) { val dx = (x % 12) - 6f; val dy = (y % 12) - 6f; if (dx * dx + dy * dy < 4.2f) px[y * n + x] = Themes.alpha(t.grain, 0.22f) }
    }
    if (t.pattern == "grid") for (y in 0 until n) for (x in 0 until n) {
        // a fine grid every 32 px, brighter every 128
        val major = x % 128 == 0 || y % 128 == 0
        if (x % 32 == 0 || y % 32 == 0) px[y * n + x] = Themes.alpha(t.grain, if (major) 0.14f else 0.06f)
    }
    if (t.pattern == "weave") for (y in 0 until n) for (x in 0 until n) {
        // carbon fibre: 2x2 twill of 8 px strands, each with a soft sheen across it
        val cx = x / 8; val cy = y / 8
        val along = if ((cx + cy) % 2 == 0) (x % 8) / 7f else (y % 8) / 7f
        val sheen = 0.03f + 0.07f * (1f - kotlin.math.abs(along - 0.5f) * 2f)
        px[y * n + x] = Themes.alpha(0xFFFFFFFF.toInt(), sheen)
    }
    if (t.pattern == "hud") for (y in 0 until n) if (y % 4 == 0) for (x in 0 until n) px[y * n + x] = Themes.alpha(t.grain, 0.045f)
    if (t.pattern == "brick") for (y in 0 until n) for (x in 0 until n) {
        // dark bricks 64 x 24 with mortar, every other row shifted
        val row = y / 24; val bx = (x + if (row % 2 == 1) 32 else 0) % 64
        px[y * n + x] = if (y % 24 < 2 || bx < 2) 0x66000000 else Themes.alpha(0xFF2A1F26.toInt(), 0.35f + 0.2f * ((x * 7 + y * 13) % 11) / 11f)
    }
    if (t.pattern == "brushed") { val rr = Random(3); for (y in 0 until n) { val line = rr.nextFloat() * 0.05f; for (x in 0 until n) px[y * n + x] = Themes.alpha(0xFFFFFFFF.toInt(), line + rr.nextFloat() * 0.012f) } }
    if (t.pattern == "paper") { val rr = Random(5); for (i in px.indices) px[i] = if (rr.nextFloat() > 0.93f) Themes.alpha(t.grain, 0.03f + rr.nextFloat() * 0.03f) else 0
        repeat(90) { var x = rr.nextInt(n).toFloat(); var y = rr.nextInt(n).toFloat(); val a = rr.nextFloat() * 6.28f
            repeat(14) { val xi = ((x.toInt() % n) + n) % n; val yi = ((y.toInt() % n) + n) % n; px[yi * n + xi] = Themes.alpha(t.grain, 0.07f); x += kotlin.math.cos(a); y += kotlin.math.sin(a) } } }
    if (t.pattern == "plain") for (i in px.indices) if (px[i] != 0) px[i] = Themes.alpha(t.grain, 0.03f)
    val bm = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888).apply { density = resources.displayMetrics.densityDpi }
    val tile = BitmapDrawable(resources, bm).apply { setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    val layers = arrayListOf<Drawable>(GradientDrawable().apply { setColor(C.BG) })
    fun glow(c: Int, cx: Float, cy: Float, r: Float) = GradientDrawable().apply { gradientType = GradientDrawable.RADIAL_GRADIENT; colors = intArrayOf(c, 0); setGradientCenter(cx, cy); gradientRadius = resources.displayMetrics.widthPixels * r }
    when (t.pattern) {
        "hud" -> layers.add(glow(0x1A5DFFA0, 0.5f, 0.38f, 0.9f))
        "blobs" -> { layers.add(glow(0x803B2A7A.toInt(), 0.1f, 0.08f, 0.75f)); layers.add(glow(0x700F5A6A, 0.95f, 0.7f, 0.7f)); layers.add(glow(0x40FF7AD9, 0.2f, 0.95f, 0.5f)) }
        "brick" -> layers.add(glow(0x22FF4FD8, 0.5f, 0.1f, 0.8f))
    }
    layers.add(tile)
    return LayerDrawable(layers.toTypedArray())
}

/** A filled shape. Themes decide its corners (square for Brutalist) and whether it gets an ink outline. */
fun pill(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
    val t = Themes.current
    val solid = Color.alpha(color) >= 0xC0 && color != Color.WHITE
    setColor(color); cornerRadius = radius * t.radius
    if (t.skin == "sumi" && radius > 0) { val q = radius * t.radius; cornerRadii = floatArrayOf(q * 1.7f, q * 1.7f, q * 0.35f, q * 0.35f, q * 1.9f, q * 1.9f, q * 0.3f, q * 0.3f) }
    if (solid) when (t.fill) {
        // wireframe / neon tube: a see-through fill with a lit outline
        "outline" -> { setColor(Themes.alpha(color, 0.14f)); setStroke((if (t.skin == "neon") 2f else 1.2f).let { (it * C.DENSITY).toInt() }, color) }
        // mirror metal: light, dark band, light
        "metal" -> { orientation = GradientDrawable.Orientation.TOP_BOTTOM
            colors = intArrayOf(Themes.mix(color, Color.WHITE, 0.75f), Themes.mix(color, Color.BLACK, 0.35f), Themes.mix(color, Color.WHITE, 0.35f), Themes.mix(color, Color.WHITE, 0.85f)) }
        // a hardware key: lit from above, with a dark edge
        "bevel" -> { orientation = GradientDrawable.Orientation.TOP_BOTTOM
            colors = intArrayOf(Themes.mix(color, Color.WHITE, 0.18f), Themes.mix(color, Color.BLACK, 0.22f)); setStroke((1 * C.DENSITY).toInt(), 0xFF000000.toInt()) }
    }
    if (stroke > 0) setStroke(stroke, if (t.border > 0 && strokeColor != 0) C.TEXT else strokeColor)
    else if (t.border > 0 && solid) setStroke((t.border * C.DENSITY).toInt().coerceAtLeast(1), C.TEXT)
}

fun ripple(mask: Drawable? = null) = RippleDrawable(ColorStateList.valueOf(Themes.alpha(C.TEXT, 0.13f)), null, mask)

fun Context.text(s: CharSequence, sp: Float, color: Int = C.TEXT, bold: Boolean = false, mono: Boolean = false) = TextView(this).apply {
    val th = Themes.current
    val caps = bold && th.caps && sp >= 12f
    text = if (caps) s.toString().uppercase() else s; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * th.scale)
    if (caps) letterSpacing = 0.04f
    val own = if (mono && th.face != "ui_vt323.ttf") null else Themes.face(this@text, bold)
    typeface = when { own != null -> own; mono || C.MONO_ALL -> Typeface.create(C.MONO, if (bold) Typeface.BOLD else Typeface.NORMAL); bold -> Typeface.create("sans-serif-medium", Typeface.BOLD); else -> Typeface.DEFAULT }
}

/** A borderless button: an icon with a small word under it (or just the icon). */
fun Context.bare(icon: Int, label: String?, color: Int = C.TEXT, size: Int = 22, onClick: () -> Unit) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
    minimumWidth = dp(52); setPadding(dp(6), dp(6), dp(6), dp(6))
    background = ripple()
    addView(ImageView(context).apply { setImageResource(icon); setColorFilter(color) }, LinearLayout.LayoutParams(dp(size), dp(size)))
    if (label != null) {
        val tv = context.text(label, 10.5f, color, true).apply { setPadding(0, dp(5), 0, 0); isSingleLine = true }
        // wide enough for the whole word (the row otherwise squeezes long names like "Transform")
        val need = kotlin.math.ceil(tv.paint.measureText(label)).toInt() + dp(2)
        tv.minWidth = need; minimumWidth = maxOf(dp(52), need + dp(12))
        addView(tv)
    }
    contentDescription = label ?: ""
    setOnClickListener { onClick() }
}

/** A word you tap (amber when chosen). */
fun Context.word(label: String, on: Boolean, sp: Float = 16f, onClick: () -> Unit) = text(label, sp, if (on) C.AMBER else C.TEXT, on).apply {
    setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple(); setOnClickListener { onClick() }
}

/** A labelled slider row: name, track, value. */
fun Context.slider(name: String, value: Float, min: Float, max: Float, onMove: (Float) -> Unit): View = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
    val num = context.text("", 11.5f, C.TEXT, mono = true).apply { gravity = Gravity.END }
    fun show(v: Float) { num.text = if (min < 0) "%+d".format((v * 100).toInt()) else "${(v * 100).toInt()}" }
    addView(context.text(name, 12.5f, C.SUB), LinearLayout.LayoutParams(dp(78), -2))
    addView(SeekBar(context).apply {
        this.max = 1000; progress = (((value - min) / (max - min)) * 1000).toInt()
        progressTintList = ColorStateList.valueOf(C.AMBER); thumbTintList = ColorStateList.valueOf(Color.WHITE)
        progressBackgroundTintList = ColorStateList.valueOf(Themes.alpha(C.TEXT, 0x30 / 255f))
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) { val v = min + (max - min) * p / 1000f; show(v); if (fromUser) onMove(v) }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }, LinearLayout.LayoutParams(0, dp(36), 1f))
    addView(num, LinearLayout.LayoutParams(dp(40), -2))
    show(value)
}

fun fmt(ms: Long, tenths: Boolean = false): String {
    val s = ms / 1000
    return if (tenths) "%02d:%02d.%d".format(s / 60, s % 60, (ms % 1000) / 100) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * A Lightroom-style slider: name on the left, value on the right, a thin track underneath (optionally a colour
 * gradient, e.g. blue to yellow for Temp), the zero point marked. Double-tap to reset.
 */
class LrSlider(ctx: Context, val name: String, var value: Float, private val min: Float, private val max: Float,
               private val gradient: IntArray?, private val format: (Float) -> String, private val onMove: (Float) -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val label = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = C.TEXT; textSize = 13.5f * d * Themes.current.scale; Themes.face(ctx, false)?.let { typeface = it } }
    private val num = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = C.TEXT; textSize = 12.5f * d; typeface = Typeface.MONOSPACE; textAlign = android.graphics.Paint.Align.RIGHT }
    private val track = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Themes.alpha(C.TEXT, 0.2f); strokeWidth = (if (Themes.current.border > 0) 4f else 2.5f) * d; strokeCap = android.graphics.Paint.Cap.ROUND }
    private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = C.AMBER; strokeWidth = 2.5f * d; strokeCap = android.graphics.Paint.Cap.ROUND }
    private val knob = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = if (Themes.current.light) C.TEXT else Color.WHITE; setShadowLayer(3f * d, 0f, 1f * d, 0x80000000.toInt()) }
    private val zero = android.graphics.Paint().apply { color = Themes.alpha(C.TEXT, 0.4f) }
    private val pad = 4f * d
    private var lastTap = 0L

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (54 * d).toInt())

    private fun xOf(v: Float) = pad + (width - 2 * pad) * (v - min) / (max - min)

    override fun onDraw(c: android.graphics.Canvas) {
        val changed = value != (if (min < 0) 0f else min)
        label.color = if (changed) C.TEXT else C.SUB
        c.drawText(name, pad, 18 * d, label)
        num.color = if (changed) C.AMBER else C.SUB
        c.drawText(format(value), width - pad, 18 * d, num)
        val y = 38 * d
        if (gradient != null) {
            track.shader = android.graphics.LinearGradient(pad, 0f, width - pad, 0f, gradient, null, Shader.TileMode.CLAMP)
            c.drawLine(pad, y, width - pad, y, track); track.shader = null
        } else {
            c.drawLine(pad, y, width - pad, y, track)
            val from = if (min < 0) xOf(0f) else xOf(min)
            c.drawLine(from, y, xOf(value), y, fill)
        }
        if (min < 0) c.drawRect(xOf(0f) - 0.75f * d, y - 6 * d, xOf(0f) + 0.75f * d, y - 3.5f * d, zero)
        c.drawCircle(xOf(value), y, 8 * d, knob)
    }

    private var dragging = false
    private var startX = 0f; private var startV = 0f

    /** Only a touch on the knob grabs the slider; anywhere else the list scrolls as normal. */
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                val kx = xOf(value); val ky = 38 * d
                if (kotlin.math.abs(e.x - kx) > 26 * d || kotlin.math.abs(e.y - ky) > 24 * d) { dragging = false; return false }
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastTap < 300) { value = if (min < 0) 0f else min; onMove(value); invalidate(); lastTap = 0; dragging = false; return true }
                lastTap = now
                dragging = true; startX = e.x; startV = value
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            android.view.MotionEvent.ACTION_MOVE -> if (dragging) {
                val v = (startV + (e.x - startX) / (width - 2 * pad) * (max - min)).coerceIn(min, max)
                value = if (min < 0 && kotlin.math.abs(v) < (max - min) * 0.012f) 0f else v   // snaps to zero
                onMove(value); invalidate()
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> { dragging = false; parent?.requestDisallowInterceptTouchEvent(false) }
        }
        return dragging
    }
}

/** Big centred value with a title above (sheets: speed, volume). */
fun Context.headline(title: String, sub: String? = null): View = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    addView(context.text(title, 22f, C.TEXT, true))
    if (sub != null) addView(context.text(sub, 12.5f, C.SUB).apply { setPadding(0, dp(3), 0, 0) })
    setPadding(dp(4), 0, dp(4), dp(16))
}
