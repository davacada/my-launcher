package com.davacada.foco

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** The current look, shared by every control. */
object Look {
    var t: Theme = Themes.all[0]
    lateinit var face: Typeface
    lateinit var bold: Typeface
    var d = 1f
    fun mix(a: Int, b: Int, k: Float): Int {
        fun ch(s: Int) = (((a shr s) and 255) * (1 - k) + ((b shr s) and 255) * k).toInt() shl s
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }
    fun alpha(c: Int, a: Float) = (c and 0xFFFFFF) or ((255 * a).toInt().coerceIn(0, 255) shl 24)
}

/** Draws a key-shaped surface in the current theme's style. Used by keys, fader caps and panels. */
object Paintwork {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun surface(c: Canvas, r: RectF, fill: Int, pressed: Boolean, on: Boolean, rad: Float = Look.t.radius * Look.d, raised: Boolean = true) {
        val t = Look.t; val d = Look.d
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.FILL
        when (t.style) {
            KeyStyle.CLAY -> {
                if (raised && !pressed) {
                    p.color = fill
                    p.setShadowLayer(9 * d, 4 * d, 6 * d, t.shadow); c.drawRoundRect(r, rad, rad, p)
                    p.setShadowLayer(8 * d, -3 * d, -4 * d, t.light); c.drawRoundRect(r, rad, rad, p)
                    p.clearShadowLayer()
                    // soft dome: lighter at the top
                    p.shader = LinearGradient(0f, r.top, 0f, r.bottom, Look.alpha(Color.WHITE, if (t.dark) 0.06f else 0.35f), 0x00FFFFFF, Shader.TileMode.CLAMP)
                    c.drawRoundRect(r, rad, rad, p); p.shader = null
                } else {
                    // pressed in: darker, with the shadow inside
                    p.color = if (pressed) Look.mix(fill, if (t.dark) Color.BLACK else 0xFF8C735F.toInt(), 0.10f) else fill
                    c.drawRoundRect(r, rad, rad, p)
                    c.save(); val clip = Path().apply { addRoundRect(r, rad, rad, Path.Direction.CW) }; c.clipPath(clip)
                    p.color = t.shadow; p.style = Paint.Style.STROKE; p.strokeWidth = 7 * d
                    p.maskFilter = BlurMaskFilter(6 * d, BlurMaskFilter.Blur.NORMAL)
                    c.drawRoundRect(RectF(r.left + 1 * d, r.top + 2 * d, r.right + 3 * d, r.bottom + 3 * d), rad, rad, p)
                    p.maskFilter = null; p.style = Paint.Style.FILL
                    c.restore()
                }
            }
            KeyStyle.FLAT -> {
                p.color = if (pressed) Look.mix(fill, t.ink, 0.12f) else fill
                c.drawRoundRect(r, rad, rad, p)
                if (!on) {
                    p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f * d
                    p.color = Look.alpha(if (t.id == "stage") t.sub else t.ink, if (t.id == "stage") 0.9f else 0.18f)
                    c.drawRoundRect(r, rad, rad, p)
                }
            }
            KeyStyle.GLOW -> {
                p.color = if (pressed) Look.mix(fill, t.accent, 0.15f) else fill
                c.drawRoundRect(r, rad, rad, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d
                val edge = if (on) fill else Look.alpha(t.sub, 0.55f)
                if (on || pressed) p.setShadowLayer(10 * d, 0f, 0f, if (on) fill else t.accent)
                p.color = if (pressed && !on) t.accent else edge
                c.drawRoundRect(r, rad, rad, p); p.clearShadowLayer()
            }
            KeyStyle.BEVEL -> {
                val top = Look.mix(fill, Color.WHITE, if (pressed) 0.0f else 0.12f)
                val bot = Look.mix(fill, Color.BLACK, if (pressed) 0.05f else 0.25f)
                p.shader = LinearGradient(0f, r.top, 0f, r.bottom, if (pressed) bot else top, if (pressed) top else bot, Shader.TileMode.CLAMP)
                c.drawRoundRect(r, rad, rad, p); p.shader = null
                p.style = Paint.Style.STROKE; p.strokeWidth = 1f * d
                p.color = Look.alpha(Color.BLACK, 0.6f); c.drawRoundRect(r, rad, rad, p)
                if (!pressed) { p.color = t.light; c.drawLine(r.left + rad, r.top + 1.2f * d, r.right - rad, r.top + 1.2f * d, p) }
            }
        }
    }

    /** A sunken area: fader tracks, the pan/tilt pad. */
    fun well(c: Canvas, r: RectF, rad: Float) {
        val t = Look.t; val d = Look.d
        p.reset(); p.isAntiAlias = true
        p.color = t.track; c.drawRoundRect(r, rad, rad, p)
        when (t.style) {
            KeyStyle.CLAY -> {
                c.save(); c.clipPath(Path().apply { addRoundRect(r, rad, rad, Path.Direction.CW) })
                p.style = Paint.Style.STROKE; p.strokeWidth = 8 * d; p.color = t.shadow
                p.maskFilter = BlurMaskFilter(7 * d, BlurMaskFilter.Blur.NORMAL)
                c.drawRoundRect(RectF(r.left + 2 * d, r.top + 3 * d, r.right + 4 * d, r.bottom + 4 * d), rad, rad, p)
                p.color = t.light; c.drawRoundRect(RectF(r.left - 4 * d, r.top - 4 * d, r.right - 2 * d, r.bottom - 3 * d), rad, rad, p)
                p.maskFilter = null; c.restore()
            }
            else -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d
                p.color = if (t.style == KeyStyle.GLOW) Look.alpha(t.accent, 0.25f) else Look.alpha(if (t.dark) Color.WHITE else Color.BLACK, 0.10f)
                if (t.id == "stage") p.color = t.sub
                c.drawRoundRect(r, rad, rad, p)
            }
        }
    }

    fun needsSoftware() = Look.t.style == KeyStyle.CLAY || Look.t.style == KeyStyle.GLOW
}

/**
 * A key. Momentary keys send "down" and "up" like the real buttons on the desk;
 * [onTap] fires on release; a long press calls [onLong] instead.
 */
@SuppressLint("ViewConstructor")
class Key(c: Context, var label: String, var sub: String? = null, var role: Role = Role.NORMAL, var size: Float = 16f) : View(c) {
    enum class Role { NORMAL, ACCENT, GO, QUIET }
    var on = false; set(v) { field = v; invalidate() }
    var onDown: (() -> Unit)? = null
    var onUp: (() -> Unit)? = null
    var onTap: (() -> Unit)? = null
    var onLong: (() -> Unit)? = null
    var swatch: Int? = null     // a colour chip
    private var down = false
    private var longFired = false
    /** Inside a scrolling list: wait this long before "down", so a swipe across the key doesn't press it. */
    var pressDelay = 0L
    private var downSent = false
    private val sendDown = Runnable { if (down && !downSent) { downSent = true; onDown?.invoke() } }
    private val r = RectF()
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val longRun = Runnable { if (down && onLong != null) { longFired = true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); onLong?.invoke() } }

    init {
        if (Paintwork.needsSoftware()) setLayerType(LAYER_TYPE_SOFTWARE, null)
        isClickable = true; contentDescription = label
    }

    override fun onDraw(cv: Canvas) {
        val t = Look.t; val d = Look.d
        val m = if (t.style == KeyStyle.CLAY) 7 * d else 2.5f * d
        r.set(m, m, width - m, height - m)
        val fill = when {
            swatch != null -> swatch!!
            on || role == Role.ACCENT -> t.accent
            role == Role.GO -> t.go
            role == Role.QUIET -> t.surface
            else -> t.key
        }
        Paintwork.surface(cv, r, fill, down, on || role == Role.ACCENT || role == Role.GO || swatch != null, min(t.radius * d, r.height() / 2))
        val ink = when {
            swatch != null -> if (lum(swatch!!) > 0.6f) 0xFF222222.toInt() else Color.WHITE
            on || role == Role.ACCENT || role == Role.GO -> t.onAccent
            else -> t.ink
        }
        tp.color = ink; tp.typeface = Look.bold; tp.textAlign = Paint.Align.CENTER
        tp.textSize = size * resources.displayMetrics.scaledDensity
        // shrink long labels to fit
        val maxW = r.width() - 8 * d
        while (tp.measureText(label) > maxW && tp.textSize > 8 * d) tp.textSize *= 0.92f
        val cy = r.centerY() - (tp.descent() + tp.ascent()) / 2
        if (sub.isNullOrEmpty()) cv.drawText(label, r.centerX(), cy, tp)
        else {
            cv.drawText(label, r.centerX(), cy - 7 * d, tp)
            tp.typeface = Look.face; tp.textSize = 11 * resources.displayMetrics.scaledDensity
            tp.color = if (on || role == Role.ACCENT || role == Role.GO) Look.alpha(ink, 0.8f) else t.sub
            val s = sub!!.let { var x = it; while (tp.measureText(x) > maxW && x.length > 2) x = x.dropLast(2) + "…"; x }
            cv.drawText(s, r.centerX(), cy + 11 * d, tp)
        }
    }

    private fun lum(c: Int) = (0.3f * Color.red(c) + 0.59f * Color.green(c) + 0.11f * Color.blue(c)) / 255f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down = true; longFired = false; downSent = false; invalidate()
                if (pressDelay <= 0) { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); downSent = true; onDown?.invoke() }
                else postDelayed({ if (down) { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); sendDown.run() } }, pressDelay)
                if (onLong != null) postDelayed(longRun, 550)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!down) return true
                val up = e.actionMasked == MotionEvent.ACTION_UP
                removeCallbacks(longRun)
                // a quick tap inside a list: press it now, then let go
                if (up && !downSent && pressDelay > 0) { downSent = true; onDown?.invoke() }
                down = false; invalidate()
                if (downSent) onUp?.invoke()
                if (up && !longFired) { onTap?.invoke(); performClick() }
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

/** A fader. Drags move it relative to where you touched, so touching it never jumps the level. */
class Fader(c: Context, private val vertical: Boolean = true, private val slim: Boolean = false) : View(c) {
    var value = 0f; set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var onChange: ((Float) -> Unit)? = null
    var showValue = true
    private var startV = 0f; private var start = 0f
    private val r = RectF(); private val cap = RectF()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init { if (Paintwork.needsSoftware()) setLayerType(LAYER_TYPE_SOFTWARE, null) }

    private val capLen get() = 34 * Look.d

    override fun onDraw(cv: Canvas) {
        val t = Look.t; val d = Look.d
        val m = 8 * d
        if (vertical) {
            val w = min(width - 2 * m, (if (slim) 30 else 46) * d)
            r.set(width / 2f - w / 2, m, width / 2f + w / 2, height - m)
        } else {
            val h = min(height - 2 * m, 46 * d)
            r.set(m, height / 2f - h / 2, width - m, height / 2f + h / 2)
        }
        val rad = min(t.radius * d, min(r.width(), r.height()) / 2)
        Paintwork.well(cv, r, rad)
        // the level
        p.reset(); p.isAntiAlias = true; p.color = Look.alpha(t.accent, if (t.style == KeyStyle.CLAY) 0.85f else 0.9f)
        if (t.style == KeyStyle.GLOW) p.setShadowLayer(10 * d, 0f, 0f, t.accent)
        val travel = (if (vertical) r.height() else r.width()) - capLen
        val pos = travel * value
        val fill = RectF(r)
        if (vertical) fill.top = r.bottom - pos - capLen / 2 else fill.right = r.left + pos + capLen / 2
        if (value > 0.001f) { fill.inset(3 * d, 3 * d); cv.drawRoundRect(fill, rad, rad, p) }
        p.clearShadowLayer()
        // the cap
        if (vertical) cap.set(r.left - (if (slim) 7 else 4) * d, r.bottom - pos - capLen, r.right + (if (slim) 7 else 4) * d, r.bottom - pos)
        else cap.set(r.left + pos, r.top - 4 * d, r.left + pos + capLen, r.bottom + 4 * d)
        Paintwork.surface(cv, cap, t.key, false, false, min(t.radius * d, 12 * d))
        p.color = t.sub; p.strokeWidth = 2 * d
        if (vertical) cv.drawLine(cap.left + 10 * d, cap.centerY(), cap.right - 10 * d, cap.centerY(), p)
        else cv.drawLine(cap.centerX(), cap.top + 10 * d, cap.centerX(), cap.bottom - 10 * d, p)
    }

    private var dragging = false
    private var downX = 0f; private var downY = 0f
    private val slop = android.view.ViewConfiguration.get(c).scaledTouchSlop

    /**
     * Only a drag along the fader moves it. A sideways swipe is left to the page,
     * so the row of masters can scroll without nudging a level.
     */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val pos = if (vertical) e.y else e.x
        val travel = ((if (vertical) height else width) - 16 * Look.d - capLen).coerceAtLeast(1f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dragging = false; downX = e.x; downY = e.y }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    val dx = kotlin.math.abs(e.x - downX); val dy = kotlin.math.abs(e.y - downY)
                    val along = if (vertical) dy else dx; val across = if (vertical) dx else dy
                    if (along > slop && along > across * 1.2f) {
                        dragging = true; parent?.requestDisallowInterceptTouchEvent(true)
                        startV = value; start = pos
                    }
                    return true
                }
                val nv = (startV + (if (vertical) start - pos else pos - start) / travel).coerceIn(0f, 1f)
                if (nv != value) {
                    if ((nv == 0f || nv == 1f) && value != nv) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    value = nv; onChange?.invoke(nv)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }
}

/** Pan (left–right) and tilt (up–down). "Fine" makes a drag move the head ten times slower. */
class XYPad(c: Context) : View(c) {
    var pan = 0.5f; var tilt = 0.5f
    var fine = false; set(v) { field = v; invalidate() }
    /** 0 = free, 1 = only up/down (back–front), 2 = only left/right — for straight lines. */
    var lock = 0; set(v) { field = v; invalidate() }
    var onChange: ((Float, Float) -> Unit)? = null
    private var sx = 0f; private var sy = 0f; private var sp = 0f; private var st = 0f
    private val r = RectF(); private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init { if (Paintwork.needsSoftware()) setLayerType(LAYER_TYPE_SOFTWARE, null) }

    /** Move, keeping the locked axis where it was when the finger went down. */
    private fun place(pn: Float, tl: Float) = set(if (lock == 1) sp else pn, if (lock == 2) st else tl)

    fun set(pn: Float, tl: Float) { pan = pn.coerceIn(0f, 1f); tilt = tl.coerceIn(0f, 1f); invalidate() }

    override fun onDraw(cv: Canvas) {
        val t = Look.t; val d = Look.d
        r.set(8 * d, 8 * d, width - 8 * d, height - 8 * d)
        Paintwork.well(cv, r, t.radius * d)
        p.reset(); p.isAntiAlias = true; p.strokeWidth = 1 * d
        p.color = Look.alpha(t.sub, 0.35f)
        for (i in 1..3) {
            val x = r.left + r.width() * i / 4; val y = r.top + r.height() * i / 4
            if (i == 2) { p.color = Look.alpha(t.sub, 0.7f) } else p.color = Look.alpha(t.sub, 0.28f)
            cv.drawLine(x, r.top + 6 * d, x, r.bottom - 6 * d, p); cv.drawLine(r.left + 6 * d, y, r.right - 6 * d, y, p)
        }
        val x = r.left + r.width() * pan; val y = r.bottom - r.height() * tilt
        // the stage seen from above: back at the top, audience at the bottom
        p.style = Paint.Style.FILL; p.textSize = 11 * resources.displayMetrics.scaledDensity; p.typeface = Look.bold
        p.color = Look.alpha(t.sub, 0.9f); p.textAlign = Paint.Align.CENTER
        cv.drawText("BACK OF STAGE", r.centerX(), r.top + 20 * d, p)
        cv.drawText("FRONT · AUDIENCE", r.centerX(), r.bottom - 10 * d, p)
        p.textAlign = Paint.Align.LEFT
        // a guide line along the locked direction
        if (lock != 0) {
            p.color = Look.alpha(t.accent, 0.35f); p.strokeWidth = 3 * d
            if (lock == 1) cv.drawLine(x, r.top + 8 * d, x, r.bottom - 8 * d, p) else cv.drawLine(r.left + 8 * d, y, r.right - 8 * d, y, p)
        }
        p.color = t.accent
        if (t.style == KeyStyle.GLOW) p.setShadowLayer(14 * d, 0f, 0f, t.accent)
        cv.drawCircle(x, y, 14 * d, p); p.clearShadowLayer()
        p.color = t.onAccent; cv.drawCircle(x, y, 5 * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Look.alpha(t.accent, 0.5f)
        cv.drawCircle(x, y, (if (fine) 30 else 22) * d, p)
        p.style = Paint.Style.FILL
        p.textSize = 12 * resources.displayMetrics.scaledDensity; p.typeface = Look.face; p.color = t.sub
        cv.drawText("%d · %d".format((pan * 100).toInt(), (tilt * 100).toInt()) + (if (fine) "  · Fine" else "") + (when (lock) { 1 -> "  · ↕ only"; 2 -> "  · ↔ only"; else -> "" }), r.left + 12 * d, r.top + 40 * d, p)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val w = width - 16 * Look.d; val h = height - 16 * Look.d
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                sx = e.x; sy = e.y; sp = pan; st = tilt
                if (!fine) { place((e.x - 8 * Look.d) / w, 1 - (e.y - 8 * Look.d) / h); onChange?.invoke(pan, tilt) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (fine) place(sp + (e.x - sx) / w * 0.1f, st - (e.y - sy) / h * 0.1f)
                else place((e.x - 8 * Look.d) / w, 1 - (e.y - 8 * Look.d) / h)
                onChange?.invoke(pan, tilt)
            }
        }
        return true
    }
}

/** Hue around the circle, saturation from the centre (white) out. */
class ColorWheel(c: Context) : View(c) {
    var hue = 0f; var sat = 0f
    var onChange: ((Float, Float) -> Unit)? = null
    private var bmp: Bitmap? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init { if (Paintwork.needsSoftware()) setLayerType(LAYER_TYPE_SOFTWARE, null) }

    fun set(h: Float, s: Float) { hue = ((h % 1f) + 1f) % 1f; sat = s.coerceIn(0f, 1f); invalidate() }

    private val radius get() = min(width, height) / 2f - 14 * Look.d

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { bmp = null }

    private fun wheel(): Bitmap {
        bmp?.let { return it }
        val rr = radius.toInt().coerceAtLeast(10); val size = rr * 2
        val px = IntArray(size * size); val hsv = FloatArray(3)
        for (y in 0 until size) for (x in 0 until size) {
            val dx = x - rr + 0.5f; val dy = y - rr + 0.5f; val dist = hypot(dx, dy)
            if (dist > rr) continue
            var a = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble())).toFloat(); if (a < 0) a += 360f
            hsv[0] = a; hsv[1] = dist / rr; hsv[2] = 1f
            val edge = (rr - dist).coerceIn(0f, 1f)
            px[y * size + x] = (Color.HSVToColor(hsv) and 0xFFFFFF) or ((255 * edge).toInt() shl 24)
        }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).also { bmp = it }
    }

    override fun onDraw(cv: Canvas) {
        val t = Look.t; val d = Look.d
        val cx = width / 2f; val cy = height / 2f; val rr = radius
        // the dish it sits in
        Paintwork.surface(cv, RectF(cx - rr - 8 * d, cy - rr - 8 * d, cx + rr + 8 * d, cy + rr + 8 * d), t.key, false, false, rr + 8 * d)
        cv.drawBitmap(wheel(), cx - rr.toInt(), cy - rr.toInt(), null)
        val a = Math.toRadians((hue * 360).toDouble())
        val x = cx + cos(a).toFloat() * rr * sat; val y = cy - sin(a).toFloat() * rr * sat
        p.style = Paint.Style.FILL; p.color = Color.HSVToColor(floatArrayOf(hue * 360, sat, 1f))
        p.setShadowLayer(6 * d, 0f, 2 * d, 0x66000000); cv.drawCircle(x, y, 15 * d, p); p.clearShadowLayer()
        p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f * d; p.color = Color.WHITE; cv.drawCircle(x, y, 15 * d, p)
        p.style = Paint.Style.FILL
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE) {
            val dx = e.x - width / 2f; val dy = e.y - height / 2f
            var a = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble())).toFloat(); if (a < 0) a += 360f
            set(a / 360f, hypot(dx, dy) / radius)
            onChange?.invoke(hue, sat)
        }
        return true
    }
}

/** Small drawn icons for the tab bar. */
class TabIcon(c: Context, private val kind: String) : View(c) {
    var on = false; set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(cv: Canvas) {
        val t = Look.t; val d = Look.d
        p.color = if (on) t.accent else t.sub; p.strokeWidth = 2.2f * d; p.strokeCap = Paint.Cap.ROUND
        p.style = Paint.Style.STROKE
        val cx = width / 2f; val cy = height / 2f; val s = min(width, height) / 2f - 2 * d
        when (kind) {
            "faders" -> for ((i, k) in listOf(0.3f, -0.4f, 0.1f).withIndex()) {
                val x = cx + (i - 1) * s * 0.7f
                cv.drawLine(x, cy - s, x, cy + s, p)
                p.style = Paint.Style.FILL; cv.drawRoundRect(x - 4.5f * d, cy + k * s - 3 * d, x + 4.5f * d, cy + k * s + 3 * d, 2 * d, 2 * d, p); p.style = Paint.Style.STROKE
            }
            "cues" -> {
                val path = Path().apply { moveTo(cx - s * 0.55f, cy - s * 0.8f); lineTo(cx + s * 0.75f, cy); lineTo(cx - s * 0.55f, cy + s * 0.8f); close() }
                p.style = if (on) Paint.Style.FILL else Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; cv.drawPath(path, p)
            }
            "select" -> { val g = s * 0.42f; for (i in 0..1) for (j in 0..1) {
                val x = cx + (i - 0.5f) * g * 2.2f; val y = cy + (j - 0.5f) * g * 2.2f
                if (i == 0 && j == 0) p.style = Paint.Style.FILL; cv.drawRoundRect(x - g, y - g, x + g, y + g, 3 * d, 3 * d, p); p.style = Paint.Style.STROKE } }
            "colour" -> {
                val cols = intArrayOf(0xFFFF5A5A.toInt(), 0xFF5AE07A.toInt(), 0xFF5A8BFF.toInt())
                for (i in 0..2) { val a = Math.toRadians(90.0 + i * 120); p.style = Paint.Style.FILL; p.color = if (on) cols[i] else Look.alpha(cols[i], 0.55f)
                    cv.drawCircle(cx + cos(a).toFloat() * s * 0.38f, cy - sin(a).toFloat() * s * 0.38f, s * 0.5f, p) }
            }
            "stage" -> {
                // a stage with lights hanging over it
                cv.drawRoundRect(cx - s, cy - s * 0.2f, cx + s, cy + s * 0.9f, 3 * d, 3 * d, p)
                p.style = Paint.Style.FILL
                for (i in -1..1) cv.drawCircle(cx + i * s * 0.6f, cy - s * 0.65f, 2.6f * d, p)
                p.style = Paint.Style.STROKE
            }
            "move" -> {
                cv.drawCircle(cx, cy, s * 0.8f, p); cv.drawLine(cx, cy - s, cx, cy - s * 0.4f, p); cv.drawLine(cx, cy + s * 0.4f, cx, cy + s, p)
                cv.drawLine(cx - s, cy, cx - s * 0.4f, cy, p); cv.drawLine(cx + s * 0.4f, cy, cx + s, cy, p)
                p.style = Paint.Style.FILL; cv.drawCircle(cx, cy, 3 * d, p)
            }
        }
    }
}
