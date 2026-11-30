package com.davacada.suma

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/** One calculator key, drawn in the theme's style (raised, soft, outlined, hard-shadowed …). */
@SuppressLint("ViewConstructor")
class KeyView(c: Context, private val t: Theme, var label: String, val kind: Char, private val onTap: () -> Unit) : View(c) {

    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val r = RectF()
    var pressedNow = false; private set
    /** 2nd on: drawn as the accent. */
    var lit = false; set(v) { field = v; invalidate() }
    var textSizeSp = 26f; set(v) { field = v; invalidate() }

    init {
        if (t.keys == KeyStyle.SOFT) setLayerType(LAYER_TYPE_SOFTWARE, null)   // blurred shadows need it
        isClickable = true; isFocusable = true; contentDescription = label
        isSoundEffectsEnabled = false
    }

    private fun paint(): KeyPaint {
        val base = when (kind) { 'n' -> t.n; 'f' -> t.f; 'o' -> t.o; 'e' -> t.e; else -> t.s }
        if (lit) return t.e
        val custom = t.keyColors[label] ?: return base
        return KeyPaint(custom, base.text, base.shadow)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressedNow = true; invalidate(); performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
            MotionEvent.ACTION_UP -> { if (pressedNow) { pressedNow = false; invalidate(); onTap() }; performClick() }
            MotionEvent.ACTION_CANCEL -> { pressedNow = false; invalidate() }
            MotionEvent.ACTION_MOVE -> if (e.x < -20 || e.y < -20 || e.x > width + 20 || e.y > height + 20) { pressedNow = false; invalidate() }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onDraw(cv: Canvas) {
        val p = paint()
        val w = width.toFloat(); val h = height.toFloat()
        val circle = t.round && kind != 's' && (if (t.keys == KeyStyle.BLOCK) label.all { it.isDigit() } else label.length <= 2 && label != "( )")
        var pad = when (t.keys) { KeyStyle.RAISED -> 2 * d; KeyStyle.SOFT -> 9 * d; KeyStyle.BLOCK -> 2 * d; else -> 0f }
        val drop = when (t.keys) { KeyStyle.RAISED -> 4 * d; KeyStyle.BLOCK -> 4 * d; else -> 0f }
        // the shape
        if (circle) {
            val s = min(w - 2 * pad - drop, h - 2 * pad - drop)
            r.set((w - s) / 2, (h - s - drop) / 2, (w + s) / 2, (h + s - drop) / 2)
        } else r.set(pad, pad, w - pad - drop, h - pad - drop)
        val rad = if (circle) r.width() / 2 else min(t.radius * d, min(r.width(), r.height()) / 2)
        val down = pressedNow

        when (t.keys) {
            KeyStyle.GRID, KeyStyle.FLAT -> {
                fill.color = if (down) mix(p.fill, if (t.dark) Color.WHITE else Color.BLACK, 0.12f) else p.fill
                cv.drawRoundRect(r, rad, rad, fill)
            }
            KeyStyle.RAISED -> {
                val lift = if (down) d else drop
                fill.color = 0x55000000
                cv.drawRoundRect(r.left, r.top + drop + 2 * d, r.right, r.bottom + drop + 2 * d, rad, rad, fill)
                fill.color = p.shadow
                cv.drawRoundRect(r.left, r.top + drop, r.right, r.bottom + drop, rad, rad, fill)
                r.offset(0f, drop - lift)
                fill.color = p.fill
                cv.drawRoundRect(r, rad, rad, fill)
            }
            KeyStyle.SOFT -> {
                if (!down) {
                    fill.color = p.fill
                    fill.setShadowLayer(8 * d, 5 * d, 5 * d, 0xFFC9C3BA.toInt()); cv.drawRoundRect(r, rad, rad, fill)
                    fill.setShadowLayer(8 * d, -5 * d, -5 * d, Color.WHITE); cv.drawRoundRect(r, rad, rad, fill)
                    fill.clearShadowLayer()
                    cv.drawRoundRect(r, rad, rad, fill)
                } else {
                    fill.clearShadowLayer()
                    fill.color = mix(p.fill, Color.BLACK, 0.06f); cv.drawRoundRect(r, rad, rad, fill)
                    stroke.strokeWidth = 2 * d; stroke.color = 0x22000000; cv.drawRoundRect(r, rad, rad, stroke)
                }
            }
            KeyStyle.OUTLINE -> {
                if (p.fill != 0) { fill.color = p.fill; cv.drawRoundRect(r, rad, rad, fill) }
                else if (down) { fill.color = 0x22FFFFFF; cv.drawRoundRect(r, rad, rad, fill) }
                stroke.strokeWidth = t.borderW * d; stroke.color = if (kind == 'o') 0xFF3A3A3A.toInt() else t.border
                r.inset(stroke.strokeWidth / 2, stroke.strokeWidth / 2)
                cv.drawRoundRect(r, rad, rad, stroke)
            }
            KeyStyle.BLOCK -> {
                val off = if (down) d else drop
                fill.color = t.border
                cv.drawRoundRect(r.left + drop, r.top + drop, r.right + drop, r.bottom + drop, rad, rad, fill)
                r.offset(drop - off, drop - off)
                fill.color = p.fill; cv.drawRoundRect(r, rad, rad, fill)
                stroke.strokeWidth = t.borderW * d; stroke.color = t.border
                val i = stroke.strokeWidth / 2
                r.inset(i, i); cv.drawRoundRect(r, rad - i, rad - i, stroke)
            }
            KeyStyle.CHUNKY -> {
                fill.color = p.fill; cv.drawRoundRect(r, rad, rad, fill)
                if (!down) {
                    fill.color = 0x47000000
                    cv.save(); cv.clipRect(r.left, r.bottom - 4 * d, r.right, r.bottom)
                    cv.drawRoundRect(r, rad, rad, fill); cv.restore()
                } else { fill.color = 0x33000000; cv.drawRoundRect(r, rad, rad, fill) }
            }
        }

        // the label
        val left = t.labelsLeft && (kind == 'n' || kind == 'f')
        text.color = p.text
        text.typeface = t.face(context, if (kind == 'n') t.keyWeight else maxOf(t.keyWeight, 500))
        var size = textSizeSp * resources.displayMetrics.scaledDensity
        text.textSize = size
        val shown = t.label(label)
        while (text.measureText(shown) > r.width() - 8 * d && size > 9 * d) { size -= d; text.textSize = size }
        text.textAlign = if (left) Paint.Align.LEFT else Paint.Align.CENTER
        val x = if (left) r.left + 14 * d else r.centerX()
        val y = r.centerY() - (text.descent() + text.ascent()) / 2
        cv.drawText(shown, x, y, text)
    }

    private fun mix(a: Int, b: Int, k: Float): Int {
        fun ch(s: Int) = (((a shr s) and 255) * (1 - k) + ((b shr s) and 255) * k).toInt() shl s
        return (a and 0xFF000000.toInt()) or ch(16) or ch(8) or ch(0)
    }
}
