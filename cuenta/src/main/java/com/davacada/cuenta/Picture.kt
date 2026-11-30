package com.davacada.cuenta

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.ceil
import kotlin.math.min

/**
 * Draws a sum with things: two groups coming together (+), some eaten (−), baskets (×),
 * sharing on plates (÷), and boxes of ten and a hundred for bigger numbers.
 */
class Picture(c: Context, private val face: Typeface) : View(c) {
    var a: Int? = null
    var b: Int? = null
    var op: Char? = null
    var done = false
    /** Quiz: which part is the missing one — 1 the first number, 2 the second (or the sign, when comparing), 3 the result. */
    var hide = 0
    var thing = Words.THINGS[0]
    /** 0 → 1 while the answer is being shown. */
    var progress = 1f; set(v) { field = v; invalidate() }

    private val dens = resources.displayMetrics.density
    /** Everything is drawn at this size (1 = full); smaller when the screen is short, so it all fits without scrolling. */
    private var scale = 1f
    private var d = dens
    private var fitKey = ""
    /** The two numbers side by side instead of one under the other. */
    private var compact = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face }
    private val r = RectF()
    private val bitmaps = HashMap<String, Bitmap>()

    private object K {
        const val A = 0xFFDCEBFF.toInt(); const val A_DOT = 0xFFB4D3FF.toInt()
        const val B = 0xFFFFE0EA.toInt(); const val B_DOT = 0xFFFFC2D4.toInt()
        const val RES = 0xFFE2F6D5.toInt()
        const val BASKET = 0xFFFFF0C7.toInt()
        const val PLATE = 0xFFECE6FF.toInt()
        const val REST = 0xFFEFEFEF.toInt()
        const val INK = 0xFF2B2B3A.toInt()
        const val SUB = 0xFF6B6B80.toInt()
        const val CROSS = 0xFFE5484D.toInt()
        const val GLOW = 0xFFFFD45C.toInt()
        const val QUIZ = 0xFFFFE9DF.toInt(); const val QUIZ_INK = 0xFFFF7A59.toInt()
        const val CMP = 0xFF14A89A.toInt()
    }

    fun refresh() { requestLayout(); invalidate() }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED) { setScale(1f); compact = false; fitKey = ""; setMeasuredDimension(width, ceil(plan(width.toFloat(), null)).toInt()) }
        else setMeasuredDimension(width, MeasureSpec.getSize(h))
    }

    private fun setScale(s: Float) { scale = s; d = dens * s }

    /** The largest size at which the whole picture fits the space it has. */
    private fun fit() {
        val key = "$a|$b|$op|$done|${thing.emoji}|$width|$height|${Words.slovene}|$hide"
        if (key == fitKey) return
        fitKey = key
        // full size, one card under the other; if that doesn't fit, try the numbers side by side
        // (bigger fruit than shrinking the tall layout), then shrink whichever is bigger at the size that fits
        fun best(c: Boolean): Float {
            compact = c
            var s = 1f
            while (true) { setScale(s); if (plan(width.toFloat(), null) <= height || s <= 0.2f) return s; s -= 0.03f }
        }
        val tall = best(false)
        if (tall < 0.85f) { val side = best(true); if (side > tall) return }
        best(false)
    }

    override fun onDraw(cv: Canvas) { fit(); plan(width.toFloat(), cv) }

    // ---------------------------------------------------------------- the picture, measured and drawn by the same code

    private var cv: Canvas? = null

    private fun plan(w: Float, canvas: Canvas?): Float {
        cv = canvas
        var y = 4 * d
        val a = a; val b = b
        if (a == null) return y + 10 * d
        val pad = 0f
        val full = w - 2 * pad
        when {
            hide > 0 && !done -> y = quizPlan(y, full, w)
            op == 'c' && done -> {
                val bb = b ?: 0
                val sg = if (a > bb) ">" else if (a < bb) "<" else "="
                y = pair(y, full, Words.count(a, thing), K.A, { x, yy, ww -> items(a, x, yy, ww, glow = if (a > bb) bb else -1) },
                    sg, Words.count(bb, thing), K.B, { x, yy, ww -> items(bb, x, yy, ww, glow = if (bb > a) a else -1) }, K.CMP, 40f)
            }
            !done -> {
                // still typing: what's there so far
                y = card(pad, y, full, Words.count(a, thing), K.A) { x, yy, ww -> items(a, x, yy, ww) }
                if (op != null) {
                    y = sign(y, w, if (op == 'c') "?" else opChar(op!!))
                    if (b != null) y = card(pad, y, full, if (op == '×') Words.s("v vsaki košarici: ", "in each basket: ") + Words.count(b, thing)
                        else if (op == '÷') Words.s("krožnikov: ", "plates: ") + b else Words.count(b, thing), K.B) { x, yy, ww ->
                        if (op == '÷') plates(b, x, yy, ww) else items(b, x, yy, ww)
                    }
                    y = sign(y, w, "= ?")
                }
            }
            op == '+' -> {
                if (compact) y = pair(y, full, Words.count(a, thing), K.A, { x, yy, ww -> items(a, x, yy, ww) }, "+", Words.count(b!!, thing), K.B, { x, yy, ww -> items(b, x, yy, ww) })
                else {
                    y = card(pad, y, full, Words.count(a, thing), K.A) { x, yy, ww -> items(a, x, yy, ww) }
                    y = sign(y, w, "+")
                    y = card(pad, y, full, Words.count(b!!, thing), K.B) { x, yy, ww -> items(b, x, yy, ww) }
                }
                y = sign(y, w, "=")
                y = card(pad, y, full, Words.count(a + b, thing), K.RES) { x, yy, ww -> items(a + b, x, yy, ww, appear = progress, split = a) }
            }
            op == '−' -> {
                if (b!! > a) return y   // the screen says why
                if (a <= 20) {
                    y = card(pad, y, full, Words.count(a, thing) + " − " + b, K.A) { x, yy, ww -> items(a, x, yy, ww, crossed = b, crossP = min(1f, progress * 1.6f)) }
                } else if (compact) y = pair(y, full, Words.count(a, thing), K.A, { x, yy, ww -> items(a, x, yy, ww) }, "−", Words.count(b, thing), K.B, { x, yy, ww -> items(b, x, yy, ww) })
                else {
                    y = card(pad, y, full, Words.count(a, thing), K.A) { x, yy, ww -> items(a, x, yy, ww) }
                    y = sign(y, w, "−")
                    y = card(pad, y, full, Words.count(b, thing), K.B) { x, yy, ww -> items(b, x, yy, ww) }
                }
                y = sign(y, w, "=")
                y = card(pad, y, full, Words.count(a - b, thing), K.RES) { x, yy, ww -> items(a - b, x, yy, ww, appear = ((progress - 0.55f) / 0.45f).coerceIn(0f, 1f)) }
            }
            op == '×' -> {
                val total = a * b!!
                if (a in 1..12 && b in 1..20 && total <= 240) {
                    y = baskets(a, b, pad, y, full)
                    y = sign(y, w, "=")
                } else {
                    y = card(pad, y, full, "$a × $b", K.BASKET) { _, yy, _ -> yy + text(Words.tooMany, w / 2, yy + 18 * d, 15f, K.SUB, center = true) + 8 * d }
                }
                y = card(pad, y, full, Words.count(total, thing), K.RES) { x, yy, ww -> items(total, x, yy, ww, appear = ((progress - 0.6f) / 0.4f).coerceIn(0f, 1f)) }
            }
            op == '÷' -> {
                if (b == null || b == 0) return y
                val q = a / b; val rest = a % b
                if (b <= 12 && a <= 120 && q <= 20) {
                    val dealt = (progress * q * b).toInt().coerceAtMost(q * b)
                    y = card(pad, y, full, Words.count(a - dealt, thing), K.A) { x, yy, ww -> items(a - dealt, x, yy, ww) }
                    y = sign(y, w, "÷ $b")
                    y = plates(b, pad, y, full, dealt)
                    if (rest > 0 && progress >= 0.98f) {
                        y = sign(y, w, Words.left)
                        y = card(pad, y, full, Words.count(rest, thing), K.REST) { x, yy, ww -> items(rest, x, yy, ww) }
                    } else if (rest > 0) y += reservedRest(full)
                } else {
                    y = card(pad, y, full, "$a ÷ $b", K.PLATE) { _, yy, _ -> yy + text(Words.tooMany, w / 2, yy + 18 * d, 15f, K.SUB, center = true) + 8 * d }
                    y = card(pad, y, full, Words.each + ": " + Words.count(q, thing), K.RES) { x, yy, ww -> items(q, x, yy, ww) }
                    if (rest > 0) y = card(pad, y, full, Words.left + ": " + Words.count(rest, thing), K.REST) { x, yy, ww -> items(rest, x, yy, ww) }
                }
            }
        }
        return y + 6 * d
    }

    private fun opChar(o: Char) = o.toString()

    /** The space the leftovers will take, so nothing jumps when they appear. */
    private fun reservedRest(w: Float): Float { val keep = cv; cv = null; val h = sign(0f, w, "x") + card(0f, 0f, w, "", K.REST) { x, yy, ww -> items((a ?: 0) % (b ?: 1), x, yy, ww) }; cv = keep; return h }

    /** A rounded card with a title; [content] draws inside and returns where it ended. */
    private fun card(x: Float, y: Float, w: Float, title: String, color: Int, minH: Float = 0f, content: (Float, Float, Float) -> Float): Float {
        val inset = 14 * d
        val titleH = if (title.isEmpty()) 0f else 30 * d
        val keep = cv; cv = null
        val end = content(x + inset, y + inset + titleH, w - 2 * inset)     // measure only
        cv = keep
        val h = maxOf(end - y + inset, minH - 6 * d)
        cv?.let { c ->
            p.color = color; r.set(x, y, x + w, y + h); c.drawRoundRect(r, 22 * d, 22 * d, p)
            if (title.isNotEmpty()) text(title, x + inset + 2 * d, y + inset + 20 * d, 20f, K.INK)
        }
        cv?.let { content(x + inset, y + inset + titleH, w - 2 * inset) }
        return y + h + 6 * d
    }

    /** Two cards in one row with the sign between them; both as tall as the taller one. */
    private fun pair(y: Float, w: Float, ta: String, ca: Int, fa: (Float, Float, Float) -> Float, sg: String,
                     tb: String, cb: Int, fb: (Float, Float, Float) -> Float, sgColor: Int = K.INK, sgSize: Float = 26f): Float {
        val gap = (if (sgSize > 30f) 40 else 30) * d
        val cw = (w - gap) / 2
        val keep = cv; cv = null
        val h = maxOf(card(0f, y, cw, ta, ca, content = fa), card(0f, y, cw, tb, cb, content = fb)) - y
        cv = keep
        cv?.let {
            card(0f, y, cw, ta, ca, h, fa)
            card(cw + gap, y, cw, tb, cb, h, fb)
            text(sg, w / 2, y + h / 2 + sgSize * 0.35f * d, sgSize, if (sg == "?") K.QUIZ_INK else sgColor, center = true)
        }
        return y + h
    }

    // ---------------------------------------------------------------- quiz: the parts we know, and a "?" for the missing one

    private fun quizPlan(y0: Float, full: Float, w: Float): Float {
        val a = a ?: return y0; val b = b ?: return y0
        var y = y0
        val o = op ?: return y
        val r = when (o) { '+' -> a + b; '−' -> a - b; '×' -> a * b; '÷' -> if (b == 0) 0 else a / b; else -> 0 }
        val qm: (Float, Float, Float) -> Float = { x, yy, ww -> text("?", x + ww / 2, yy + 46 * d, 48f, K.QUIZ_INK, center = true); yy + 60 * d }
        fun part(i: Int): Triple<String, Int, (Float, Float, Float) -> Float> {
            if (i == hide && o != 'c') return Triple("?", K.QUIZ, qm)
            return when (o) {
                '×' -> when (i) {
                    1 -> Triple(Words.baskets(a), K.BASKET, { x, yy, ww -> items(a, x, yy, ww, e = "🧺") })
                    2 -> Triple(Words.s("v vsaki: ", "in each: ") + Words.count(b, thing), K.B, { x, yy, ww -> items(b, x, yy, ww) })
                    else -> Triple(Words.count(r, thing), K.RES, { x, yy, ww -> items(r, x, yy, ww) })
                }
                '÷' -> when (i) {
                    1 -> Triple(Words.count(a, thing), K.A, { x, yy, ww -> items(a, x, yy, ww) })
                    2 -> Triple(Words.plates(b), 0xFFD4C4FF.toInt(), { x, yy, ww -> plateDots(b, x, yy, ww) })
                    else -> Triple(Words.each + ": " + Words.count(r, thing), K.RES, { x, yy, ww -> items(r, x, yy, ww) })
                }
                else -> when (i) {
                    1 -> Triple(Words.count(a, thing), K.A, { x, yy, ww -> items(a, x, yy, ww) })
                    2 -> Triple(Words.count(b, thing), K.B, { x, yy, ww -> items(b, x, yy, ww) })
                    else -> Triple(Words.count(r, thing), K.RES, { x, yy, ww -> items(r, x, yy, ww) })
                }
            }
        }
        val p1 = part(1); val p2 = part(2)
        if (o == 'c') return pair(y, full, p1.first, p1.second, p1.third, "?", p2.first, p2.second, p2.third, K.CMP, 40f)
        if (compact) y = pair(y, full, p1.first, p1.second, p1.third, o.toString(), p2.first, p2.second, p2.third)
        else {
            y = card(0f, y, full, p1.first, p1.second, content = p1.third)
            y = sign(y, w, o.toString())
            y = card(0f, y, full, p2.first, p2.second, content = p2.third)
        }
        y = sign(y, w, "=")
        val p3 = part(3)
        return card(0f, y, full, p3.first, p3.second, content = p3.third)
    }

    private fun sign(y: Float, w: Float, s: String): Float {
        cv?.let { text(s, w / 2, y + 30 * d, 30f, K.INK, center = true) }
        return y + 40 * d
    }

    private fun text(s: String, x: Float, y: Float, sp: Float, color: Int, center: Boolean = false): Float {
        tp.textSize = sp * resources.displayMetrics.scaledDensity * scale.coerceAtLeast(0.6f); tp.color = color
        tp.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        cv?.drawText(s, x, y, tp)
        return tp.textSize * 1.2f
    }

    private fun emoji(e: String, size: Int): Bitmap = bitmaps.getOrPut("$e/$size") {
        val bm = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bm); val ep = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * 0.82f; textAlign = Paint.Align.CENTER }
        c.drawText(e, size / 2f, size / 2f - (ep.descent() + ep.ascent()) / 2, ep)
        bm
    }

    private fun drawThing(x: Float, y: Float, s: Float, alpha: Int = 255, scale: Float = 1f, e: String = thing.emoji) {
        val c = cv ?: return
        val px = (s * scale).toInt().coerceAtLeast(4)
        p.alpha = alpha
        c.drawBitmap(emoji(e, px), x + (s - px) / 2, y + (s - px) / 2, p)
        p.alpha = 255
    }

    /**
     * [n] things in the box at (x, y) of width w. Up to 20: rows of five, like a ten-frame.
     * More: hundreds as squares, tens as bars of ten, then the ones.
     */
    private fun items(n: Int, x: Float, y: Float, w: Float, appear: Float = 1f, split: Int = -1, crossed: Int = 0, crossP: Float = 1f,
                      e: String = thing.emoji, glow: Int = -1): Float {
        if (n <= 0) { text("0", x, y + 22 * d, 22f, K.SUB); return y + 30 * d }
        if (n > 20) return placeValue(n, x, y, w, appear, e)
        val s = min(52 * d, w / 5.6f)
        val gap = s * 0.12f
        val shown = (n * appear).toInt().let { if (appear >= 1f) n else it }
        for (i in 0 until n) {
            val row = i / 5; val col = i % 5
            val ix = x + col * (s + gap) + (if (col >= 5) gap else 0f)
            val iy = y + row * (s + gap) + (row / 2) * gap * 2      // a little space after every ten
            if (i >= shown) continue
            if (glow in 0..i) {   // the extra ones, when comparing
                p.color = K.GLOW; p.alpha = (255 * progress).toInt().coerceIn(0, 255)
                cv?.drawCircle(ix + s / 2, iy + s / 2, s * 0.56f, p); p.alpha = 255
            }
            if (split >= 0) {   // which group each one came from
                p.color = if (i < split) K.A_DOT else K.B_DOT
                cv?.drawCircle(ix + s / 2, iy + s / 2, s * 0.52f, p)
            }
            val eaten = crossed > 0 && i >= n - crossed
            val k = if (eaten) ((crossP * crossed) - (i - (n - crossed))).coerceIn(0f, 1f) else 0f
            val pop = if (appear < 1f && i == shown - 1) 0.7f else 1f
            drawThing(ix, iy, s, if (k > 0) (255 - 150 * k).toInt() else 255, pop, e)
            if (k > 0) {
                p.color = K.CROSS; p.strokeWidth = 4 * d; p.strokeCap = Paint.Cap.ROUND
                val e = s * 0.15f
                cv?.drawLine(ix + e, iy + e, ix + e + (s - 2 * e) * k, iy + e + (s - 2 * e) * k, p)
                if (k >= 1f) cv?.drawLine(ix + s - e, iy + e, ix + e, iy + s - e, p)
            }
        }
        val rows = (n + 4) / 5
        return y + rows * (s + gap) + ((rows - 1) / 2) * gap * 2
    }

    /** 234 → two squares of a hundred, three bars of ten, four single ones — and the words under them. */
    private fun placeValue(n: Int, x: Float, y: Float, w: Float, appear: Float, e: String = thing.emoji): Float {
        val h = n / 100; val t = (n / 10) % 10; val o = n % 10
        val alpha = (255 * appear).toInt().coerceIn(0, 255)
        var yy = y
        if (n > 999) {
            text(n.toString(), x, yy + 34 * d, 34f, K.INK)
            return yy + 52 * d
        }
        // hundreds: 10 × 10 small things in a square
        if (h > 0) {
            val sq = min(w / 3.3f, 120 * d); val ts = sq / 10.5f
            for (k in 0 until h) {
                val col = k % 3; val row = k / 3
                val sx = x + col * (sq + 8 * d); val sy = yy + row * (sq + 26 * d)
                cv?.let { c -> p.color = 0x22000000; r.set(sx - 3 * d, sy - 3 * d, sx + sq + 3 * d, sy + sq + 3 * d); c.drawRoundRect(r, 8 * d, 8 * d, p) }
                for (i in 0 until 100) drawThing(sx + (i % 10) * ts * 1.04f, sy + (i / 10) * ts * 1.04f, ts, alpha, 1f, e)
                text("100", sx + sq / 2, sy + sq + 18 * d, 14f, K.SUB, center = true)
            }
            yy += ((h + 2) / 3) * (sq + 26 * d) + 6 * d
        }
        // tens: bars of 2 × 5
        if (t > 0) {
            val ts = min(26 * d, (w - 8 * 6 * d) / (9 * 2.25f))
            val bw = ts * 2.15f; val bh = ts * 5.3f
            for (k in 0 until t) {
                val bx = x + k * (bw + 6 * d)
                cv?.let { c -> p.color = 0x22000000; r.set(bx, yy, bx + bw, yy + bh); c.drawRoundRect(r, 6 * d, 6 * d, p) }
                for (i in 0 until 10) drawThing(bx + 0.05f * ts + (i % 2) * ts * 1.04f, yy + 0.1f * ts + (i / 2) * ts * 1.02f, ts, alpha, 1f, e)
                text("10", bx + bw / 2, yy + bh + 16 * d, 13f, K.SUB, center = true)
            }
            yy += bh + 24 * d
        }
        // ones
        if (o > 0) {
            val s = min(40 * d, w / 9.6f)
            for (k in 0 until o) drawThing(x + k * s * 1.06f, yy, s, alpha, 1f, e)
            yy += s + 6 * d
        }
        yy += text(Words.places(n), x, yy + 16 * d, 14f, K.SUB) + 4 * d
        return yy
    }

    /** × as baskets in a grid, each with its own [per] things; they appear one by one. */
    private fun baskets(n: Int, per: Int, x: Float, y: Float, w: Float): Float {
        val cols = if (per <= 5) 3 else 2
        val gap = 10 * d
        val bw = (w - (cols - 1) * gap) / cols
        val shownBaskets = if (progress >= 1f) n else (n * min(1f, progress / 0.6f)).toInt().coerceAtLeast(1)
        var yy = y; var rowH = 0f
        for (k in 0 until n) {
            val col = k % cols
            if (col == 0 && k > 0) { yy += rowH + gap; rowH = 0f }
            val bx = x + col * (bw + gap)
            val keep = cv
            if (k >= shownBaskets) cv = null      // keep its place, draw it later
            val end = basket(bx, yy, bw, per, k + 1)
            cv = keep
            rowH = maxOf(rowH, end - yy)
        }
        return yy + rowH + 6 * d
    }

    private fun basket(x: Float, y: Float, w: Float, per: Int, number: Int): Float {
        val inset = 10 * d
        val s = min(30 * d, (w - 2 * inset) / 5.6f)
        val rows = (per + 4) / 5
        val h = inset * 2 + 22 * d + rows * s * 1.12f
        cv?.let { c ->
            p.color = K.BASKET; r.set(x, y, x + w, y + h); c.drawRoundRect(r, 16 * d, 16 * d, p)
            p.color = 0xFFE9C46A.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; c.drawRoundRect(r, 16 * d, 16 * d, p); p.style = Paint.Style.FILL
            text("🧺 $number", x + inset, y + inset + 14 * d, 14f, K.SUB)
            for (i in 0 until per) drawThing(x + inset + (i % 5) * s * 1.1f, y + inset + 22 * d + (i / 5) * s * 1.12f, s)
        }
        return y + h
    }

    /** [n] little plates — white circles with a rim, easier to see than the plate emoji. */
    private fun plateDots(n: Int, x: Float, y: Float, w: Float): Float {
        if (n > 20) return placeValue(n, x, y, w, 1f)
        val s = min(52 * d, w / 5.6f); val gap = s * 0.12f
        for (i in 0 until n) {
            val cx = x + (i % 5) * (s + gap) + s / 2; val cy = y + (i / 5) * (s + gap) + s / 2
            cv?.let { c ->
                p.color = Color.WHITE; c.drawCircle(cx, cy, s * 0.46f, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = 0xFF9C88E0.toInt(); c.drawCircle(cx, cy, s * 0.46f, p); c.drawCircle(cx, cy, s * 0.3f, p)
                p.style = Paint.Style.FILL
            }
        }
        val rows = (n + 4) / 5
        return y + rows * (s + gap)
    }

    /** ÷ as plates; [dealt] things are handed out one at a time, round the plates in turn. */
    private fun plates(n: Int, x: Float, y: Float, w: Float, dealt: Int = 0): Float {
        val cols = when { n <= 2 -> n; n <= 6 -> 3; else -> 4 }.coerceAtLeast(1)
        val gap = 10 * d
        val pw = (w - (cols - 1) * gap) / cols
        val each = if (n > 0) ((a ?: 0) / n) else 0
        val s = min(30 * d, (pw - 16 * d) / 4.4f)
        val rows = maxOf(1, (each + 3) / 4)
        val ph = 30 * d + rows * s * 1.1f + 12 * d
        for (k in 0 until n) {
            val col = k % cols; val row = k / cols
            val px = x + col * (pw + gap); val py = y + row * (ph + gap)
            val got = if (dealt <= 0) 0 else dealt / n + (if (k < dealt % n) 1 else 0)
            cv?.let { c ->
                p.color = K.PLATE; r.set(px, py, px + pw, py + ph); c.drawRoundRect(r, 30 * d, 30 * d, p)
                p.color = Color.WHITE; r.inset(6 * d, 6 * d); c.drawRoundRect(r, 26 * d, 26 * d, p)
                text("🍽 ${k + 1}", px + 14 * d, py + 24 * d, 12f, K.SUB)
                for (i in 0 until got) drawThing(px + 10 * d + (i % 4) * s * 1.08f, py + 30 * d + (i / 4) * s * 1.1f, s)
            }
        }
        return y + ((n + cols - 1) / cols) * (ph + gap) + 2 * d
    }
}
