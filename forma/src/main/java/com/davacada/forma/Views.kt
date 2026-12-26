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

/** Track style: black, white, one orange. */
object C {
    const val BG = 0xFF000000.toInt()
    const val CARD = 0xFF0C0C0C.toInt()
    const val CARD2 = 0xFF1C1C1C.toInt()
    const val LINE = 0xFF333333.toInt()
    const val TEXT = 0xFFFFFFFF.toInt()
    const val DIM = 0xFF999999.toInt()
    const val ACCENT = 0xFFFF5A1F.toInt()
    const val ACCENT_INK = 0xFF000000.toInt()
    const val PROTEIN = 0xFFFF5A1F.toInt()
    const val CARBS = 0xFFFFFFFF.toInt()
    const val FAT = 0xFF777777.toInt()
    const val WARN = 0xFFFF3B30.toInt()
}

/** The tall poster typeface (Anton). */
object Type {
    private var tf: Typeface? = null
    fun big(ctx: Context): Typeface = tf ?: (try { Typeface.createFromAsset(ctx.assets, "anton.ttf") } catch (e: Exception) { Typeface.DEFAULT_BOLD }).also { tf = it }
}

/** Calories left as a huge number, with eaten / target and a bar underneath. */
class RingView(ctx: Context) : View(ctx) {
    var eaten = 0f; var target = 2000f
    private val d = ctx.resources.displayMetrics.density
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.TEXT; textSize = 58 * d; typeface = Type.big(ctx) }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.DIM; textSize = 11 * d; letterSpacing = 0.12f }
    private val right = Paint(small).apply { textAlign = Paint.Align.RIGHT }
    private val bg = Paint().apply { color = C.CARD2 }
    private val fg = Paint()
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (96 * d).toInt())
    override fun onDraw(c: Canvas) {
        val left = (target - eaten).toInt()
        big.color = if (left < 0) C.WARN else C.TEXT
        c.drawText("${kotlin.math.abs(left)}", 0f, 60 * d, big)
        c.drawText(if (left >= 0) "KCAL LEFT" else "KCAL OVER", 0f, 78 * d, small)
        c.drawText("${eaten.toInt()} / ${target.toInt()} EATEN", width.toFloat(), 78 * d, right)
        c.drawRect(0f, 86 * d, width.toFloat(), 92 * d, bg)
        val f = if (target > 0) (eaten / target).coerceIn(0f, 1f) else 0f
        fg.color = if (left < 0) C.WARN else C.TEXT
        c.drawRect(0f, 86 * d, width * f, 92 * d, fg)
    }
}

/** A thin bar with a label, e.g. protein 96 / 140 g. */
class BarView(ctx: Context, private val label: String, private val barColor: Int) : View(ctx) {
    var value = 0f; var target = 100f
    private val d = ctx.resources.displayMetrics.density
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = C.TEXT; textSize = 11 * d; letterSpacing = 0.12f }
    private val dim = Paint(t).apply { this.color = C.DIM; textAlign = Paint.Align.RIGHT }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = C.CARD2 }
    private val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = barColor }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (34 * d).toInt())
    override fun onDraw(c: Canvas) {
        c.drawText(label.uppercase(), 0f, 14 * d, t)
        c.drawText("${value.toInt()} / ${target.toInt()} g", width.toFloat(), 14 * d, dim)
        c.drawRect(0f, 22 * d, width.toFloat(), 26 * d, bg)
        val f = if (target > 0) (value / target).coerceIn(0f, 1f) else 0f
        if (f > 0) c.drawRect(0f, 22 * d, width * f, 26 * d, fg)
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
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.ACCENT; style = Paint.Style.STROKE; strokeWidth = 3 * d; strokeJoin = Paint.Join.ROUND }
    private val goalP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.TEXT; style = Paint.Style.STROKE; strokeWidth = 1.5f * d; pathEffect = DashPathEffect(floatArrayOf(6 * d, 5 * d), 0f) }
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

/** Countdown: the seconds fill the view in the poster type, with a bar underneath. */
class TimerView(ctx: Context) : View(ctx) {
    var total = 60f; var left = 60f; var label = "REST"
    /** Bar colour. */
    var color = C.ACCENT
    /** Number and label colour (black on the orange rest screen). */
    var ink = C.TEXT
    private val d = ctx.resources.displayMetrics.density
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Type.big(ctx); textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12 * d; letterSpacing = 0.15f }
    private val track = Paint()
    private val bar = Paint()
    override fun onDraw(c: Canvas) {
        small.color = ink
        c.drawText(label, 0f, 14 * d, small)
        val secs = kotlin.math.ceil(left.toDouble()).toInt().coerceAtLeast(0)
        val s = if (secs >= 60) "${secs / 60}:${"%02d".format(secs % 60)}" else "$secs"
        big.color = ink
        big.textSize = (height - 44 * d) * 0.95f
        while (big.measureText(s) > width && big.textSize > 20 * d) big.textSize *= 0.9f
        c.drawText(s, width / 2f, height - 22 * d, big)
        track.color = dimColor(ink, 60)
        c.drawRect(0f, height - 8 * d, width.toFloat(), height.toFloat() - 4 * d, track)
        bar.color = if (color == C.ACCENT && ink != C.TEXT) ink else color
        c.drawRect(0f, height - 8 * d, width * (left / total).coerceIn(0f, 1f), height.toFloat() - 4 * d, bar)
    }
}

fun dimColor(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
