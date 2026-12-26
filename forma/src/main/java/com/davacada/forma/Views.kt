package com.davacada.forma

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import java.time.LocalDate
import java.time.temporal.ChronoUnit

object C {
    const val BG = 0xFF0D0F12.toInt()
    const val CARD = 0xFF171A1F.toInt()
    const val CARD2 = 0xFF20242B.toInt()
    const val LINE = 0xFF2A2F37.toInt()
    const val TEXT = 0xFFF2F4F7.toInt()
    const val DIM = 0xFF8C94A0.toInt()
    const val ACCENT = 0xFFC8F03C.toInt()
    const val ACCENT_INK = 0xFF15180A.toInt()
    const val PROTEIN = 0xFF5EC8FF.toInt()
    const val CARBS = 0xFFFFC24B.toInt()
    const val FAT = 0xFFFF7A8A.toInt()
    const val WARN = 0xFFFF6B5E.toInt()
}

/** Calories ring: eaten against the target, with "left" in the middle. */
class RingView(ctx: Context) : View(ctx) {
    var eaten = 0f; var target = 2000f
    private val d = ctx.resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 12 * d; color = C.CARD2; strokeCap = Paint.Cap.ROUND }
    private val arc = Paint(track).apply { color = C.ACCENT }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.TEXT; textSize = 30 * d; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.DIM; textSize = 12 * d; textAlign = Paint.Align.CENTER }
    override fun onDraw(c: Canvas) {
        val s = minOf(width, height) - track.strokeWidth
        val r = RectF((width - s) / 2, (height - s) / 2, (width + s) / 2, (height + s) / 2)
        c.drawArc(r, 135f, 270f, false, track)
        val f = if (target > 0) eaten / target else 0f
        arc.color = if (f > 1.05f) C.WARN else C.ACCENT
        if (f > 0) c.drawArc(r, 135f, 270f * f.coerceAtMost(1f), false, arc)
        val left = (target - eaten).toInt()
        c.drawText(if (left >= 0) "$left" else "${-left}", width / 2f, height / 2f + 6 * d, big)
        c.drawText(if (left >= 0) "kcal left" else "kcal over", width / 2f, height / 2f + 24 * d, small)
    }
}

/** A thin bar with a label, e.g. protein 96 / 140 g. */
class BarView(ctx: Context, private val label: String, private val color: Int) : View(ctx) {
    var value = 0f; var target = 100f
    private val d = ctx.resources.displayMetrics.density
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = C.TEXT; textSize = 13 * d }
    private val dim = Paint(t).apply { this.color = C.DIM; textAlign = Paint.Align.RIGHT }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = C.CARD2 }
    private val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (34 * d).toInt())
    override fun onDraw(c: Canvas) {
        c.drawText(label, 0f, 14 * d, t)
        c.drawText("${value.toInt()} / ${target.toInt()} g", width.toFloat(), 14 * d, dim)
        val r = 3 * d
        c.drawRoundRect(0f, 22 * d, width.toFloat(), 28 * d, r, r, bg)
        val f = if (target > 0) (value / target).coerceIn(0f, 1f) else 0f
        if (f > 0) c.drawRoundRect(0f, 22 * d, width * f, 28 * d, r, r, fg)
    }
}

/** Weigh-ins as dots, the smoothed trend as a line, the goal dashed. */
class TrendChart(ctx: Context) : View(ctx) {
    var points: List<Pair<LocalDate, Float>> = emptyList()
    var trend: List<Pair<LocalDate, Float>> = emptyList()
    var goal = 0f
    private val d = ctx.resources.displayMetrics.density
    private val grid = Paint().apply { color = C.LINE; strokeWidth = d }
    private val lab = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.DIM; textSize = 11 * d }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66F2F4F7 }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.ACCENT; style = Paint.Style.STROKE; strokeWidth = 3 * d; strokeJoin = Paint.Join.ROUND }
    private val goalP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.PROTEIN; style = Paint.Style.STROKE; strokeWidth = 1.5f * d; pathEffect = DashPathEffect(floatArrayOf(6 * d, 5 * d), 0f) }
    override fun onDraw(c: Canvas) {
        if (points.isEmpty()) {
            c.drawText("Weigh in a few mornings to see your trend.", 12 * d, height / 2f, lab); return
        }
        val first = points.first().first
        val last = points.last().first.let { if (ChronoUnit.DAYS.between(first, it) < 14) first.plusDays(14) else it }
        val vals = points.map { it.second } + trend.map { it.second } + listOf(goal)
        var lo = vals.min() - 0.5f; var hi = vals.max() + 0.5f
        if (hi - lo < 3f) { val m = (hi + lo) / 2; lo = m - 1.5f; hi = m + 1.5f }
        val left = 36 * d; val right = width - 8 * d; val top = 8 * d; val bottom = height - 20 * d
        val span = ChronoUnit.DAYS.between(first, last).coerceAtLeast(1).toFloat()
        fun x(dt: LocalDate) = left + (right - left) * ChronoUnit.DAYS.between(first, dt) / span
        fun y(v: Float) = bottom - (bottom - top) * (v - lo) / (hi - lo)
        val step = if (hi - lo > 12) 5 else if (hi - lo > 5) 2 else 1
        var g = kotlin.math.ceil(lo / step).toInt() * step
        while (g <= hi) { c.drawLine(left, y(g.toFloat()), right, y(g.toFloat()), grid); c.drawText("$g", 4 * d, y(g.toFloat()) + 4 * d, lab); g += step }
        c.drawText(first.dayOfMonth.toString() + "." + first.monthValue + ".", left, height - 4 * d, lab)
        val endLab = points.last().first.let { "${it.dayOfMonth}.${it.monthValue}." }
        c.drawText(endLab, right - lab.measureText(endLab), height - 4 * d, lab)
        if (goal in lo..hi) c.drawLine(left, y(goal), right, y(goal), goalP)
        points.forEach { c.drawCircle(x(it.first), y(it.second), 3 * d, dot) }
        val path = Path()
        trend.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.first), y(p.second)) else path.lineTo(x(p.first), y(p.second)) }
        c.drawPath(path, line)
    }
}

/** Big countdown circle for rests and timed sets. */
class TimerView(ctx: Context) : View(ctx) {
    var total = 60f; var left = 60f; var label = "REST"; var color = C.ACCENT
    private val d = ctx.resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 10 * d; color = C.CARD2 }
    private val arc = Paint(track).apply { strokeCap = Paint.Cap.ROUND }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.TEXT; textSize = 64 * d; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.DIM; textSize = 14 * d; textAlign = Paint.Align.CENTER; letterSpacing = 0.15f }
    override fun onDraw(c: Canvas) {
        val s = minOf(width, height) - track.strokeWidth * 2
        val r = RectF((width - s) / 2, (height - s) / 2, (width + s) / 2, (height + s) / 2)
        c.drawArc(r, 0f, 360f, false, track)
        arc.color = color
        c.drawArc(r, -90f, 360f * (left / total).coerceIn(0f, 1f), false, arc)
        val secs = kotlin.math.ceil(left.toDouble()).toInt().coerceAtLeast(0)
        c.drawText(if (secs >= 60) "${secs / 60}:${"%02d".format(secs % 60)}" else "$secs", width / 2f, height / 2f + 20 * d, big)
        c.drawText(label, width / 2f, height / 2f - 44 * d, small)
    }
}

fun dimColor(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
