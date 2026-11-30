package com.davacada.suma

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.*

/**
 * Plots up to three functions of x. Drag to move, pinch to zoom (double-tap: back to the start),
 * tap or drag a finger along to trace a curve. Zeros, intersections and turning points are marked.
 */
@SuppressLint("ViewConstructor")
class GraphView(c: Context, private val t: Theme, private val calc: Calc) : View(c) {
    private val d = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity

    /** The functions as token lists (empty = unused). */
    var funcs: List<List<String>> = emptyList(); set(v) { field = v.map { calc.closed(it) }; marks = null; invalidate() }
    var active = 0; set(v) { field = v; invalidate() }

    // the view: centre and pixels per unit
    private var cx = 0.0; private var cy = 0.0; private var ppu = 0.0
    private var traceX: Double? = null
    private var marks: List<Triple<Double, Double, String>>? = null

    private val bg get() = when (t.display) { DisplayStyle.LCD -> 0xFFB9C79A.toInt(); DisplayStyle.TAPE -> 0xFFFBF6EA.toInt(); DisplayStyle.CARD -> 0xFFFFFFFF.toInt(); else -> t.bg }
    private val ink get() = when (t.display) { DisplayStyle.LCD -> 0xFF1E2A12.toInt(); DisplayStyle.TAPE -> 0xFF2B2620.toInt(); DisplayStyle.CARD -> 0xFF111111.toInt(); else -> t.text }
    private val faint get() = (ink and 0x00FFFFFF) or 0x1F000000
    private val mid get() = (ink and 0x00FFFFFF) or 0x80000000.toInt()

    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f }
    private val axis = Paint(Paint.ANTI_ALIAS_FLAG)
    private val curve = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    fun reset() { cx = 0.0; cy = 0.0; ppu = 0.0; traceX = null; marks = null; invalidate() }

    private fun sx(x: Double) = (width / 2f + (x - cx) * ppu).toFloat()
    private fun sy(y: Double) = (height / 2f - (y - cy) * ppu).toFloat()
    private fun wx(px: Float) = cx + (px - width / 2f) / ppu
    private fun wy(py: Float) = cy - (py - height / 2f) / ppu

    private val scaler = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(g: ScaleGestureDetector): Boolean {
            val fx = wx(g.focusX); val fy = wy(g.focusY)
            ppu = (ppu * g.scaleFactor).coerceIn(1e-4, 1e7)
            cx = fx - (g.focusX - width / 2f) / ppu; cy = fy + (g.focusY - height / 2f) / ppu
            marks = null; invalidate(); return true
        }
    })
    private var tracing = false
    private val gestures = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (tracing) { traceX = wx(e2.x); invalidate(); return true }
            cx += dx / ppu; cy -= dy / ppu; marks = null; invalidate(); return true
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean { traceX = if (traceX == null) wx(e.x) else null; invalidate(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { reset(); return true }
        override fun onLongPress(e: MotionEvent) { tracing = true; traceX = wx(e.x); performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); invalidate() }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        scaler.onTouchEvent(e)
        if (!scaler.isInProgress) gestures.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) tracing = false
        return true
    }

    /** A grid step that reads well: 1, 2 or 5 × a power of ten, about 70 dp apart. */
    private fun step(): Double {
        val raw = 70 * d / ppu
        val p = 10.0.pow(floor(log10(raw)))
        return listOf(1.0, 2.0, 5.0, 10.0).map { it * p }.first { it >= raw }
    }

    private fun num(v: Double, st: Double): String {
        if (abs(v) < st / 1e6) return "0"
        return if (abs(v) >= 1e5 || abs(v) < 1e-3) Calc.format(v, false) else {
            val dec = max(0, -floor(log10(st)).toInt())
            String.format(java.util.Locale.US, "%.${dec}f", v).replace('-', '−')
        }
    }

    override fun onDraw(cv: Canvas) {
        if (ppu == 0.0) ppu = min(width, height) / 20.0      // ±10 across the short side
        cv.drawColor(bg)
        val st = step()
        grid.color = faint
        txt.typeface = t.face(context, 500, t.monoFont != null); txt.textSize = 10.5f * sp; txt.color = mid
        // grid and labels
        var gx = ceil(wx(0f) / st) * st
        val axisY = sy(0.0).coerceIn(14 * d, height - 4 * d)
        while (gx <= wx(width.toFloat())) {
            val x = sx(gx); cv.drawLine(x, 0f, x, height.toFloat(), grid)
            if (abs(gx) > st / 2) { txt.textAlign = Paint.Align.CENTER; cv.drawText(num(gx, st), x, axisY - 5 * d, txt) }
            gx += st
        }
        var gy = ceil(wy(height.toFloat()) / st) * st
        val axisX = sx(0.0).coerceIn(4 * d, width - 4 * d)
        while (gy <= wy(0f)) {
            val y = sy(gy); cv.drawLine(0f, y, width.toFloat(), y, grid)
            if (abs(gy) > st / 2) { txt.textAlign = if (axisX > width - 40 * d) Paint.Align.RIGHT else Paint.Align.LEFT; cv.drawText(num(gy, st), axisX + (if (txt.textAlign == Paint.Align.RIGHT) -5 * d else 5 * d), y - 4 * d, txt) }
            gy += st
        }
        axis.color = mid; axis.strokeWidth = 1.5f * d
        cv.drawLine(0f, sy(0.0), width.toFloat(), sy(0.0), axis)
        cv.drawLine(sx(0.0), 0f, sx(0.0), height.toFloat(), axis)

        // curves
        for ((k, f) in funcs.withIndex()) {
            if (f.isEmpty() || f.all { it == ")" }) continue
            curve.color = t.curves[k % t.curves.size]; curve.strokeWidth = (if (k == active) 3f else 2.2f) * d
            val path = Path(); var pen = false; var lastY = 0f
            var px = 0f
            while (px <= width) {
                val y = calc.valueAt(f, wx(px))
                if (y.isFinite()) {
                    val py = sy(y)
                    // a jump across the whole screen is a pole (tan, 1/x): lift the pen
                    if (pen && abs(py - lastY) > height * 1.5f) pen = false
                    val cpy = py.coerceIn(-height * 2f, height * 3f)
                    if (pen) path.lineTo(px, cpy) else path.moveTo(px, cpy)
                    pen = true; lastY = py
                } else pen = false
                px += 1.5f
            }
            cv.drawPath(path, curve)
        }

        // zeros, crossings, turning points
        val m = marks ?: findMarks().also { marks = it }
        for ((x, y, _) in m) {
            dot.color = bg; cv.drawCircle(sx(x), sy(y), 5 * d, dot)
            dot.color = ink; dot.style = Paint.Style.STROKE; dot.strokeWidth = 2 * d; cv.drawCircle(sx(x), sy(y), 5 * d, dot); dot.style = Paint.Style.FILL
        }

        // trace
        traceX?.let { tx ->
            val f = funcs.getOrNull(active) ?: return@let
            if (f.isEmpty()) return@let
            val y = calc.valueAt(f, tx)
            val x0 = sx(tx)
            axis.color = mid; axis.strokeWidth = d
            cv.drawLine(x0, 0f, x0, height.toFloat(), axis)
            val nearby = m.firstOrNull { abs(sx(it.first) - x0) < 14 * d }
            val (lx, ly) = if (nearby != null) nearby.first to nearby.second else tx to y
            val label = (nearby?.third?.let { "$it  " } ?: "") + "x = ${Calc.format(Calc.tidy(lx), false)}" +
                (if (ly.isFinite()) "   y = ${Calc.format(Calc.tidy(ly), false)}" else "   (no value)")
            if (ly.isFinite()) {
                dot.color = t.curves[active % t.curves.size]; cv.drawCircle(sx(lx), sy(ly), 7 * d, dot)
                dot.color = bg; cv.drawCircle(sx(lx), sy(ly), 3 * d, dot)
            }
            txt.textSize = 13 * sp; txt.textAlign = Paint.Align.LEFT
            val tw = txt.measureText(label) + 20 * d
            val bx = (x0 + 12 * d).let { if (it + tw > width) x0 - 12 * d - tw else it }.coerceAtLeast(4 * d)
            val r = RectF(bx, 10 * d, bx + tw, 38 * d)
            dot.color = ink; cv.drawRoundRect(r, 10 * d, 10 * d, dot)
            txt.color = bg; cv.drawText(label, r.left + 10 * d, r.top + 19 * d, txt)
        }
    }

    /** Zeros of each curve, where the first two cross, and turning points, inside the view. */
    private fun findMarks(): List<Triple<Double, Double, String>> {
        val out = ArrayList<Triple<Double, Double, String>>()
        if (width == 0 || ppu == 0.0) return out
        val lo = wx(0f); val hi = wx(width.toFloat()); val n = 400
        fun scan(g: (Double) -> Double, tag: String, y: (Double) -> Double) {
            val h = (hi - lo) / n
            var a = lo; var ga = g(a)
            for (s in 1..n) {
                val b = lo + s * h; val gb = g(b)
                if (ga.isFinite() && gb.isFinite() && ga * gb <= 0 && !(ga == 0.0 && gb == 0.0)) {
                    var l = a; var r = b; var gl = ga
                    repeat(60) { val m = (l + r) / 2; val gm = g(m); if (gl * gm <= 0) r = m else { l = m; gl = gm } }
                    val x = (l + r) / 2
                    if (abs(g(x)) < 1e-6 * max(1.0, abs(y(x))) + 1e-9 || abs(g(x)) < abs(ga) + abs(gb)) {
                        val yy = y(x)
                        if (yy.isFinite() && abs(yy) < 1e12 && out.none { abs(it.first - x) < 3 / ppu && abs(it.second - yy) < 3 / ppu }) out.add(Triple(Calc.tidy(x), Calc.tidy(yy), tag))
                    }
                }
                a = b; ga = gb
                if (out.size > 40) return
            }
        }
        val live = funcs.withIndex().filter { it.value.isNotEmpty() && !it.value.all { s -> s == ")" } }
        for ((k, f) in live) {
            scan({ calc.valueAt(f, it) }, "zero", { 0.0 })
            // turning points: where the slope changes sign
            val e = 1e-5 * max(1.0, (hi - lo))
            scan({ (calc.valueAt(f, it + e) - calc.valueAt(f, it - e)) }, if (k == active) "turn" else "turn", { calc.valueAt(f, it) })
        }
        if (live.size >= 2) {
            val (f, g) = live[0].value to live[1].value
            scan({ calc.valueAt(f, it) - calc.valueAt(g, it) }, "cross", { calc.valueAt(f, it) })
        }
        return out.filter { it.second.isFinite() }
    }
}
