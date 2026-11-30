package com.davacada.suma

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** What the display shows right now. */
class Screen(
    val top: String = "",              // the sum that was just worked out (after =)
    val main: String = "0",            // the big line: what's being typed, or the answer
    val isAnswer: Boolean = false,
    val note: String? = null,          // the answer so far while typing, or the solutions
    val error: Boolean = false,
    val tokens: List<String> = emptyList(),
    val history: List<Pair<String, String>> = emptyList(),   // newest first
    val status: String = "DEG",
)

/** The calculator's display, drawn in each theme's own way (big type, an LCD, a terminal, a paper tape, a card …). */
@SuppressLint("ViewConstructor")
class DisplayView(c: Context, private val t: Theme) : View(c) {
    private val d = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity
    var screen = Screen(); set(v) { field = v; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val err = 0xFFFF6B5A.toInt()

    init { if (t.display == DisplayStyle.CLAY) setLayerType(LAYER_TYPE_SOFTWARE, null) }

    /** Largest size (px) at which [s] fits [w], between [minPx] and [maxPx]. */
    private fun fit(s: String, w: Float, maxPx: Float, minPx: Float): Float {
        var size = maxPx; tp.textSize = size
        while (size > minPx && tp.measureText(s) > w) { size -= d; tp.textSize = size }
        return size
    }

    /** Text that still doesn't fit at the smallest size: show its end. */
    private fun tail(s: String, w: Float): String {
        if (tp.measureText(s) <= w) return s
        var k = 0
        while (k < s.length && tp.measureText("…" + s.substring(k)) > w) k++
        return "…" + s.substring(k)
    }

    private fun text(cv: Canvas, s: String, x: Float, y: Float, color: Int, align: Paint.Align = Paint.Align.RIGHT) {
        tp.color = color; tp.textAlign = align; cv.drawText(s, x, y, tp)
    }

    override fun onDraw(cv: Canvas) {
        when (t.display) {
            DisplayStyle.BIG, DisplayStyle.SWISS -> big(cv)
            DisplayStyle.LCD -> lcd(cv)
            DisplayStyle.CLAY -> clay(cv)
            DisplayStyle.LOG -> log(cv)
            DisplayStyle.TAPE -> tape(cv)
            DisplayStyle.CARD -> card(cv)
        }
    }

    /** Top line, big line, note: right-aligned in the box [l, tp, rt, b]. */
    private fun stack(cv: Canvas, l: Float, top: Float, rt: Float, b: Float, main: Int, sub: Int, bigW: Int, mono: Boolean, maxBig: Float) {
        val s = screen
        val w = rt - l
        var y = b
        if (s.note != null) {
            tp.typeface = t.face(context, 400, mono)
            fit(s.note, w, 26 * sp, 13 * sp)
            text(cv, tail(s.note, w), rt, y - tp.descent(), if (s.error) err else sub)
            y -= tp.textSize * 1.25f
        }
        tp.typeface = t.face(context, bigW, mono)
        tp.letterSpacing = if (t.display == DisplayStyle.SWISS) -0.04f else 0f
        fit(s.main, w, min(maxBig, (y - top) * 0.8f), 28 * sp)
        text(cv, tail(s.main, w), rt, y - tp.descent(), main)
        y -= tp.textSize * 1.05f
        tp.letterSpacing = 0f
        if (s.top.isNotEmpty() && y - top > 18 * sp) {
            tp.typeface = t.face(context, 400, mono)
            fit(s.top, w, 22 * sp, 13 * sp)
            text(cv, tail(s.top, w), rt, y - tp.descent(), sub)
        }
    }

    private fun big(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val stripe = if (t.display == DisplayStyle.SWISS) 6 * d else 0f
        stack(cv, 8 * d, 0f, w - 8 * d, h - stripe - 12 * d, t.text, t.sub,
            if (screen.isAnswer || t.display == DisplayStyle.SWISS) t.bigWeight else 300, false, 110 * sp)
        if (stripe > 0) { p.color = t.accent; cv.drawRect(-200f, h - stripe, w + 200f, h, p) }
    }

    private fun lcd(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val solar = 22 * d
        r.set(0f, 0f, w, h - solar - 14 * d)
        p.color = 0xFF2B2925.toInt(); cv.drawRoundRect(r, 14 * d, 14 * d, p)
        r.inset(12 * d, 12 * d)
        p.color = 0xFFB9C79A.toInt(); cv.drawRoundRect(r, 6 * d, 6 * d, p)
        p.color = 0x22000000; cv.drawRect(r.left + 4 * d, r.top, r.right - 4 * d, r.top + 4 * d, p)
        val ink = 0xFF1E2A12.toInt(); val faint = 0x991E2A12.toInt()
        tp.typeface = t.face(context, 400, true); tp.textSize = 12 * sp
        text(cv, screen.status, r.left + 12 * d, r.top + 18 * d, faint, Paint.Align.LEFT)
        text(cv, "M", r.left + 60 * d, r.top + 18 * d, faint, Paint.Align.LEFT)
        stack(cv, r.left + 12 * d, r.top + 24 * d, r.right - 12 * d, r.bottom - 10 * d, ink, faint, 400, true, 76 * sp)
        // solar cells
        val cw = 26 * d; val total = 4 * cw + 3 * 4 * d; var x = (w - total) / 2
        p.color = 0xFF2E2C28.toInt()
        repeat(4) { cv.drawRoundRect(x, h - solar, x + cw, h, 2 * d, 2 * d, p); x += cw + 4 * d }
    }

    private fun clay(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        r.set(6 * d, 6 * d, w - 6 * d, h - 6 * d)
        val rad = 32 * d
        p.color = t.bg; cv.drawRoundRect(r, rad, rad, p)
        // the hollow: a frame around it, casting its shadows inwards
        cv.save()
        val hole = Path().apply { addRoundRect(r, rad, rad, Path.Direction.CW) }
        cv.clipPath(hole)
        val frame = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(r.left - 60 * d, r.top - 60 * d, r.right + 60 * d, r.bottom + 60 * d, Path.Direction.CW)
            addRoundRect(r, rad, rad, Path.Direction.CW)
        }
        p.color = t.bg
        p.setShadowLayer(10 * d, 7 * d, 7 * d, 0xFFC9C3BA.toInt()); cv.drawPath(frame, p)
        p.setShadowLayer(10 * d, -7 * d, -7 * d, Color.WHITE); cv.drawPath(frame, p)
        p.clearShadowLayer()
        cv.restore()
        stack(cv, r.left + 22 * d, r.top + 16 * d, r.right - 22 * d, r.bottom - 18 * d, t.text, t.sub,
            if (screen.isAnswer) 300 else 300, false, 84 * sp)
    }

    private fun log(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val s = screen
        val dash = Paint(p).apply { color = 0xFF2A2A2A.toInt(); style = Paint.Style.STROKE; strokeWidth = d; pathEffect = DashPathEffect(floatArrayOf(4 * d, 4 * d), 0f) }
        cv.drawLine(0f, 2 * d, w, 2 * d, dash)
        // the answer, then the prompt, then older lines above
        var y = h - 6 * d
        if (s.note != null && (!s.isAnswer || s.error)) {
            tp.typeface = t.face(context, 400, true); fit(s.note, w, 18 * sp, 12 * sp)
            text(cv, "= " + tail(s.note, w - 30 * d), w, y - tp.descent(), if (s.error) err else t.sub)
            y -= tp.textSize * 1.4f
        }
        if (s.isAnswer) {
            tp.typeface = t.face(context, 700, true); fit(s.main, w, 64 * sp, 26 * sp)
            text(cv, tail(s.main, w), w, y - tp.descent(), t.accent)
            y -= tp.textSize * 1.1f
        }
        tp.typeface = t.face(context, 400, true)
        val prompt = "> " + (if (s.isAnswer) s.top else s.main).let { t.label(it).replace("×", "*").replace("÷", "/").replace("−", "-") }
        fit(prompt, w - 14 * d, 22 * sp, 13 * sp)
        val shown = tail(prompt, w - 14 * d)
        text(cv, shown, 0f, y - tp.descent(), t.text, Paint.Align.LEFT)
        if (!s.isAnswer) {
            val cx = tp.measureText(shown) + 4 * d
            p.color = t.accent; cv.drawRect(cx, y - tp.textSize * 0.9f, cx + tp.textSize * 0.5f, y, p)
        }
        y -= tp.textSize * 1.4f
        cv.drawLine(0f, y, w, y, dash); y -= 10 * d
        tp.textSize = 14 * sp
        for ((x, v) in s.history.drop(if (s.isAnswer) 1 else 0)) {
            if (y < 40 * d) break
            text(cv, "  $v", 0f, y, 0xFFA8A8A8.toInt(), Paint.Align.LEFT); y -= 20 * d
            text(cv, "> " + x.replace("×", "*").replace("÷", "/").replace("−", "-"), 0f, y, t.sub, Paint.Align.LEFT); y -= 26 * d
        }
    }

    private fun tape(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val s = screen
        val pw = min(w * 0.72f, 300 * d); val l = (w - pw) / 2; val rt = l + pw
        p.color = 0x55000000; cv.drawRect(l + 4 * d, 0f, rt + 4 * d, h - 6 * d, p)
        p.color = 0xFFFBF6EA.toInt(); cv.drawRect(l, -2 * d, rt, h - 18 * d, p)
        // torn edge
        val zig = Path(); zig.moveTo(l, h - 18 * d); var x = l; var up = true
        while (x < rt) { x = min(rt, x + 9 * d); zig.lineTo(x, if (up) h - 9 * d else h - 18 * d); up = !up }
        zig.lineTo(rt, h - 18 * d); zig.close(); cv.drawPath(zig, p)
        val ink = 0xFF2B2620.toInt(); val faint = 0xFF9A8E78.toInt()
        val il = l + 18 * d; val ir = rt - 18 * d
        var y = h - 30 * d
        tp.typeface = t.face(context, 400, true)
        if (s.isAnswer) {
            tp.typeface = Theme.byId("tape").let { t.face(context, 600, true) }
            fit("= " + s.main, ir - il, 34 * sp, 16 * sp)
            text(cv, tail(s.main, ir - il - 30 * d), ir, y, t.accent); text(cv, "=", il, y, t.accent, Paint.Align.LEFT)
            y -= tp.textSize * 1.2f
            p.color = 0xFFB8AC93.toInt(); cv.drawRect(il, y + 4 * d, ir, y + 5 * d, p)
            y -= 8 * d
            tp.typeface = t.face(context, 400, true)
            fit(s.top, ir - il, 15 * sp, 11 * sp); text(cv, tail(s.top, ir - il), ir, y, ink); y -= 26 * d
        } else {
            if (s.note != null) { fit(s.note, ir - il, 15 * sp, 11 * sp); text(cv, tail(s.note, ir - il), ir, y, if (s.error) 0xFFC2412D.toInt() else faint); y -= 22 * d }
            tp.typeface = t.face(context, 600, true)
            fit(s.main, ir - il, 26 * sp, 13 * sp); text(cv, tail(s.main, ir - il), ir, y, ink); y -= tp.textSize * 1.3f
            p.color = 0xFFB8AC93.toInt(); cv.drawRect(il, y + 6 * d, ir, y + 7 * d, p); y -= 10 * d
        }
        tp.typeface = t.face(context, 400, true); tp.textSize = 14 * sp
        for ((ex, v) in s.history.drop(if (s.isAnswer) 1 else 0)) {
            if (y < 50 * d) break
            text(cv, "$v *", ir, y, ink); y -= 19 * d
            text(cv, tail(ex, ir - il), ir, y, faint); y -= 25 * d
        }
        tp.textSize = 11 * sp; tp.letterSpacing = 0.2f
        text(cv, "SUMA · " + SimpleDateFormat("d MMM", Locale.getDefault()).format(Date()).uppercase(), (l + rt) / 2, 22 * d, faint, Paint.Align.CENTER)
        tp.letterSpacing = 0f
    }

    private fun card(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val s = screen
        r.set(3 * d, 3 * d, w - 9 * d, h - 9 * d)
        val rad = 28 * d
        p.color = 0xFF111111.toInt(); cv.drawRoundRect(r.left + 6 * d, r.top + 6 * d, r.right + 6 * d, r.bottom + 6 * d, rad, rad, p)
        p.color = 0xFFFFD23F.toInt(); cv.drawRoundRect(r, rad, rad, p)
        val st = Paint(p).apply { style = Paint.Style.STROKE; strokeWidth = 3 * d; color = 0xFF111111.toInt() }
        cv.drawRoundRect(r, rad, rad, st)
        // the sum as chips: numbers white, operators black
        val chips = chipsOf(if (s.isAnswer) s.top else s.main)
        var x = r.left + 20 * d; var y = r.top + 20 * d
        tp.typeface = t.face(context, 800); tp.textSize = 13 * sp
        for (c in chips) {
            val cw = tp.measureText(c) + 20 * d
            if (x + cw > r.right - 16 * d) { x = r.left + 20 * d; y += 32 * d }
            if (y > r.centerY() - 10 * d) break
            val op = c.length <= 3 && c.none { it.isDigit() }
            p.color = if (op) 0xFF111111.toInt() else Color.WHITE
            val cr = RectF(x, y, x + cw, y + 26 * d)
            cv.drawRoundRect(cr, 13 * d, 13 * d, p)
            if (!op) { st.strokeWidth = 2 * d; cv.drawRoundRect(cr, 13 * d, 13 * d, st) }
            text(cv, c, x + cw / 2, y + 18 * d, if (op) Color.WHITE else 0xFF111111.toInt(), Paint.Align.CENTER)
            x += cw + 8 * d
        }
        val big = if (s.isAnswer) s.main else (s.note ?: s.main)
        tp.typeface = t.face(context, 800); tp.letterSpacing = -0.04f
        fit(big, r.width() - 44 * d, min(96 * sp, r.height() * 0.42f), 26 * sp)
        text(cv, tail(big, r.width() - 44 * d), r.right - 22 * d, r.bottom - 20 * d - tp.descent(), if (s.error) 0xFFB3261E.toInt() else 0xFF111111.toInt())
        tp.letterSpacing = 0f
    }

    private fun chipsOf(sum: String): List<String> {
        if (sum.isBlank() || sum == "0") return emptyList()
        val out = ArrayList<String>(); val cur = StringBuilder()
        for (part in sum.split(" ")) {
            if (part.isEmpty()) continue
            val isOp = part in setOf("+", "−", "×", "÷", "mod", "nCr", "nPr", "=", "ʸ√")
            if (isOp) { if (cur.isNotEmpty()) { out.add(cur.toString()); cur.clear() }; out.add(part) }
            else { if (cur.isNotEmpty()) cur.append(' '); cur.append(part) }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }
}
