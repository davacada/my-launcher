package com.davacada.foco

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * The lighting plan of IKC Šentjur (Gorup-Audio, "Pozicije tokokrogov SCR", August 2014),
 * drawn as a working page: every circuit (R1–R77), RGBW LED (CH131–CH241) and halogen batten (DL1–DL5)
 * sits where it hangs. Coordinates are in plan units (the drawing is 1040 × 1360).
 */
object IkcPlan {
    enum class Kind { DIMMER, LED, BATTEN }
    /** [id] e.g. "R19", "CH131"; [channel] the console channel it starts on (editable on the phone). */
    class Fix(val id: String, val label: String, val x: Float, val y: Float, val kind: Kind, val defaultChannel: Int)

    const val W = 1040f
    const val H = 1360f
    private const val OX = 340f
    private const val OY = 280f

    val fixtures: List<Fix> = buildList {
        fun r(n: Int, px: Float, py: Float) = add(Fix("R$n", "$n", px - OX, py - OY, Kind.DIMMER, n))
        fun led(n: Int, px: Float, py: Float) = add(Fix("CH$n", "$n", px - OX, py - OY, Kind.LED, n))
        fun dl(n: Int, d: Int, px: Float, py: Float) = add(Fix("R$n", "$n", px - OX, py - OY, Kind.BATTEN, n).also { })
        // upstage wall
        listOf(49, 50, 51, 52, 53, 54).forEachIndexed { i, n -> r(n, 745f + i * 39f, 316f) }
        led(221, 684f, 340f); led(231, 836f, 360f); led(241, 990f, 343f)
        // floor boxes TD-3, TD-5, TD-6, TD-4
        r(65, 553f, 407f); r(63, 556f, 449f); r(61, 557f, 490f); r(47, 495f, 440f)
        r(71, 696f, 390f); r(69, 696f, 432f); r(67, 697f, 472f)
        r(72, 907f, 390f); r(70, 907f, 432f); r(68, 906f, 474f)
        r(66, 1117f, 411f); r(64, 1116f, 452f); r(62, 1115f, 492f); r(48, 1175f, 445f)
        // the light bar (lučni vlek)
        listOf(37, 38, 39, 40, 41, 42, 43, 44).forEachIndexed { i, n -> r(n, 703f + i * 37.1f, 615f) }
        dl(77, 5, 832f, 673f)
        led(191, 697f, 697f); led(201, 836f, 695f); led(211, 990f, 695f)
        // floor boxes TD-1, TD-2 and the side walls
        r(59, 561f, 609f); r(57, 563f, 648f); r(55, 564f, 688f); r(45, 502f, 597f)
        r(60, 1112f, 609f); r(58, 1111f, 648f); r(56, 1110f, 687f); r(46, 1172f, 597f)
        // portal bridge
        dl(76, 4, 838f, 746f)
        led(161, 697f, 772f); led(171, 838f, 772f); led(181, 990f, 772f)
        (19..30).forEachIndexed { i, n -> r(n, 640f + i * 37f, 818f) }
        // portal verticals
        r(35, 423f, 768f); r(33, 433f, 803f); r(31, 450f, 838f)
        r(36, 1250f, 766f); r(34, 1240f, 800f); r(32, 1226f, 835f)
        // proscenium
        dl(73, 1, 636f, 1047f); dl(74, 2, 845f, 1045f); dl(75, 3, 1043f, 1045f)
        // auditorium bridge
        led(131, 695f, 1212f); led(141, 839f, 1212f); led(151, 995f, 1212f)
        (5..18).forEachIndexed { i, n -> r(n, 595f + i * 38.4f, 1306f) }
        // back of the hall
        r(1, 426f, 1452f); r(2, 513f, 1452f); r(3, 1155f, 1452f); r(4, 1246f, 1452f)
    }

    /** Halogen batten names on the plan. */
    val battenName = mapOf("R73" to "DL1", "R74" to "DL2", "R75" to "DL3", "R76" to "DL4", "R77" to "DL5")

    fun p(x: Float, y: Float) = (x - OX) to (y - OY)
}

/**
 * The plan on screen. Drag to move around, pinch or double-tap to zoom. Tap a light to select it,
 * hold it to set which console channel it is.
 */
@SuppressLint("ViewConstructor")
class StageView(c: Context) : View(c) {
    var isSelected: (IkcPlan.Fix) -> Boolean = { false }
    var levelOf: (IkcPlan.Fix) -> Float = { 0f }
    var channelOf: (IkcPlan.Fix) -> Int = { it.defaultChannel }
    var reachable: (IkcPlan.Fix) -> Boolean = { true }
    var onTap: ((IkcPlan.Fix) -> Unit)? = null
    var onLong: ((IkcPlan.Fix) -> Unit)? = null

    private var scale = 0f      // screen px per plan unit
    private var ox = 0f; private var oy = 0f
    private var fit = 1f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val d get() = Look.d

    init { if (Paintwork.needsSoftware()) setLayerType(LAYER_TYPE_SOFTWARE, null) }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        fit = min(w / IkcPlan.W, h / IkcPlan.H)
        if (scale == 0f || ow == 0) {
            // start zoomed in on the stage, where most of the lights are
            // the whole width of the stage (floor boxes included), from the upstage wall down
            scale = max(fit, w / IkcPlan.W) * 1.75f
            ox = w / 2f - (838f - 340f) * scale
            oy = 10 * d
        }
        clamp()
    }

    private fun clamp() {
        val pw = IkcPlan.W * scale; val ph = IkcPlan.H * scale
        ox = if (pw <= width) (width - pw) / 2 else ox.coerceIn(width - pw - 16 * d, 16 * d)
        oy = if (ph <= height) (height - ph) / 2 else oy.coerceIn(height - ph - 16 * d, 16 * d)
    }

    private fun sx(x: Float) = ox + x * scale
    private fun sy(y: Float) = oy + y * scale

    fun zoomOverview() { scale = fit; clamp(); invalidate() }

    // ---------------------------------------------------------------- drawing

    override fun onDraw(cv: Canvas) {
        val t = Look.t
        val line = Look.alpha(t.ink, if (t.dark) 0.30f else 0.28f)
        val faint = Look.alpha(t.ink, if (t.dark) 0.06f else 0.045f)
        p.reset(); p.isAntiAlias = true

        fun rect(x1: Float, y1: Float, x2: Float, y2: Float, fill: Int?, stroke: Int?, rad: Float = 6f, dash: Boolean = false) {
            val (a, b) = IkcPlan.p(x1, y1); val (c, e) = IkcPlan.p(x2, y2)
            r.set(sx(a), sy(b), sx(c), sy(e))
            if (fill != null) { p.style = Paint.Style.FILL; p.color = fill; cv.drawRoundRect(r, rad * scale, rad * scale, p) }
            if (stroke != null) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.3f * d; p.color = stroke
                p.pathEffect = if (dash) DashPathEffect(floatArrayOf(6 * d, 4 * d), 0f) else null
                cv.drawRoundRect(r, rad * scale, rad * scale, p); p.pathEffect = null
            }
            p.style = Paint.Style.FILL
        }
        fun label(s: String, x: Float, y: Float, size: Float = 12f, color: Int = t.sub) {
            val (a, b) = IkcPlan.p(x, y)
            val px = size * scale
            if (px < 7 * d) return
            p.textSize = px; p.typeface = Look.bold; p.color = color; p.textAlign = Paint.Align.CENTER
            cv.drawText(s, sx(a), sy(b) + px * 0.35f, p); p.textAlign = Paint.Align.LEFT
        }

        // the stage
        rect(460f, 290f, 1205f, 832f, faint, line, 4f)
        rect(515f, 345f, 1155f, 832f, null, Look.alpha(line, 0.5f), 4f)
        // floor boxes
        for ((n, b) in listOf("TD-3" to floatArrayOf(535f, 380f, 640f, 515f), "TD-5" to floatArrayOf(672f, 362f, 778f, 498f),
            "TD-6" to floatArrayOf(884f, 365f, 990f, 498f), "TD-4" to floatArrayOf(1036f, 384f, 1143f, 517f),
            "TD-1" to floatArrayOf(541f, 585f, 645f, 712f), "TD-2" to floatArrayOf(1033f, 585f, 1137f, 712f))) {
            rect(b[0], b[1], b[2], b[3], Look.alpha(t.ink, if (t.dark) 0.12f else 0.09f), null, 6f)
            label(n, (b[0] + b[2]) / 2, b[3] + 14f, 11f)
        }
        // light bar
        rect(645f, 543f, 1030f, 705f, null, line, 4f)
        label("LUČNI VLEK", 838f, 552f, 11f)
        // portal verticals (blue on the plan)
        for ((cx, ang) in listOf(460f to -22f, 1225f to 22f)) {
            val (a, b) = IkcPlan.p(cx, 800f)
            cv.save(); cv.rotate(ang, sx(a), sy(b))
            r.set(sx(a) - 62 * scale, sy(b) - 70 * scale, sx(a) + 62 * scale, sy(b) + 70 * scale)
            p.color = Look.alpha(0xFF6FA8DC.toInt(), if (t.dark) 0.22f else 0.30f); cv.drawRoundRect(r, 6 * scale, 6 * scale, p)
            cv.restore()
        }
        label("PORTALNI MOST", 838f, 850f, 11f)
        // curtain line
        rect(370f, 890f, 1310f, 904f, Look.alpha(t.ink, 0.10f), null, 2f)
        // proscenium and the edge of the stage
        label("PROSCENIJ", 845f, 1088f, 11f)
        run {
            val (a1, b1) = IkcPlan.p(375f, 1100f); val (a2, b2) = IkcPlan.p(845f, 1175f); val (a3, b3) = IkcPlan.p(1315f, 1095f)
            val path = Path().apply { moveTo(sx(a1), sy(b1)); quadTo(sx(a2), sy(b2) + 70 * scale, sx(a3), sy(b3)) }
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = line; cv.drawPath(path, p); p.style = Paint.Style.FILL
        }
        // batten lines
        p.strokeWidth = 1.6f * d; p.color = Look.alpha(0xFF3FAE6A.toInt(), 0.7f)
        for ((x1, x2, y) in listOf(Triple(560f, 700f, 1072f), Triple(785f, 905f, 1072f), Triple(985f, 1130f, 1072f), Triple(700f, 985f, 675f), Triple(660f, 1020f, 765f))) {
            val (a, b) = IkcPlan.p(x1, y); val (c, _) = IkcPlan.p(x2, y); cv.drawLine(sx(a), sy(b), sx(c), sy(b), p)
        }
        // auditorium bridge, back of the hall, control room
        rect(475f, 1208f, 1210f, 1333f, faint, line, 4f)
        label("MOST DVORANA", 852f, 1246f, 11f)
        label("DVORANA ZADAJ", 840f, 1455f, 11f)
        rect(340f, 1562f, 1352f, 1578f, Look.alpha(t.ink, 0.10f), null, 2f)
        label("KONTROLNA KABINA", 712f, 1607f, 11f)

        // the lights
        for (f in IkcPlan.fixtures) drawFix(cv, f)
    }

    private fun drawFix(cv: Canvas, f: IkcPlan.Fix) {
        val t = Look.t
        val sel = isSelected(f); val lvl = levelOf(f).coerceIn(0f, 1f); val ok = reachable(f)
        val (w, h) = when (f.kind) { IkcPlan.Kind.LED -> 40f to 24f; IkcPlan.Kind.BATTEN -> 40f to 34f; else -> 32f to 24f }
        val cx = sx(f.x); val cy = sy(f.y)
        // never smaller than a fingertip can find
        val bw = max(w * scale, 19 * d); val bh = max(h * scale, 17 * d)
        r.set(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2)
        val rad = 5 * d
        val base = when (f.kind) {
            IkcPlan.Kind.LED -> if (t.dark) 0xFF1E2A3A.toInt() else 0xFFEAF2FF.toInt()
            IkcPlan.Kind.BATTEN -> if (t.dark) 0xFF17301F.toInt() else 0xFFE8F6EC.toInt()
            else -> t.key
        }
        p.style = Paint.Style.FILL
        p.color = if (sel) t.accent else base
        if (sel && t.style == KeyStyle.GLOW) p.setShadowLayer(10 * d, 0f, 0f, t.accent)
        cv.drawRoundRect(r, rad, rad, p); p.clearShadowLayer()
        // its level, as a warm glow filling from the bottom
        if (lvl > 0.005f) {
            val glow = RectF(r.left + 2 * d, r.bottom - 2 * d - (r.height() - 4 * d) * lvl, r.right - 2 * d, r.bottom - 2 * d)
            // warm amber; red in Stage Red so the booth stays dark
            p.color = if (sel) Look.alpha(t.onAccent, 0.35f) else if (t.id == "stage") Look.alpha(0xFFB3261E.toInt(), 0.75f) else Look.alpha(0xFFFFC266.toInt(), 0.9f)
            cv.drawRoundRect(glow, rad * 0.6f, rad * 0.6f, p)
        }
        // outline: red-brown for circuits, colour stripes for LEDs, green for battens (like the paper plan)
        p.style = Paint.Style.STROKE; p.strokeWidth = (if (sel) 2f else 1.3f) * d
        p.color = when {
            sel -> t.accent
            f.kind == IkcPlan.Kind.LED -> 0xFF4A7BD0.toInt()
            f.kind == IkcPlan.Kind.BATTEN -> 0xFF3FAE6A.toInt()
            else -> 0xFFC8553D.toInt()
        }
        if (!ok) p.pathEffect = DashPathEffect(floatArrayOf(3 * d, 3 * d), 0f)
        cv.drawRoundRect(r, rad, rad, p); p.pathEffect = null; p.style = Paint.Style.FILL
        if (f.kind == IkcPlan.Kind.LED) {
            // R G B W stripe
            val sw = r.width() * 0.6f; val sx0 = r.centerX() - sw / 2; val y0 = r.top + 3 * d
            for ((i, col) in intArrayOf(0xFFE53935.toInt(), 0xFF43A047.toInt(), 0xFF1E88E5.toInt(), Color.WHITE).withIndex()) {
                p.color = col; cv.drawRect(sx0 + i * sw / 4, y0, sx0 + (i + 1) * sw / 4, y0 + 2.5f * d, p)
            }
        }
        // the number
        val txt = f.label
        p.typeface = Look.bold; p.textAlign = Paint.Align.CENTER
        p.textSize = min(r.height() * 0.55f, 15 * d).coerceAtLeast(8 * d)
        while (p.measureText(txt) > r.width() - 3 * d && p.textSize > 7 * d) p.textSize *= 0.9f
        // dark numbers on a bright glow, so they stay readable in dark themes too
        p.color = when { sel -> t.onAccent; lvl > 0.45f -> (if (t.id == "stage") Color.BLACK else 0xFF3A2400.toInt()); ok -> t.ink; else -> t.sub }
        val ty = r.centerY() - (p.descent() + p.ascent()) / 2 + (if (f.kind == IkcPlan.Kind.LED) 1.5f * d else 0f)
        cv.drawText(txt, r.centerX(), ty, p)
        if (f.kind == IkcPlan.Kind.BATTEN && r.height() > 26 * d) {
            p.textSize = 9 * d; p.color = if (sel) t.onAccent else 0xFF3FAE6A.toInt()
            cv.drawText(IkcPlan.battenName[f.id] ?: "", r.centerX(), r.bottom - 3 * d, p)
        }
        p.textAlign = Paint.Align.LEFT
    }

    // ---------------------------------------------------------------- touch

    private fun hit(x: Float, y: Float): IkcPlan.Fix? {
        var best: IkcPlan.Fix? = null; var bestD = Float.MAX_VALUE
        val reach = max(22 * scale, 18 * d)
        for (f in IkcPlan.fixtures) {
            val dx = sx(f.x) - x; val dy = sy(f.y) - y; val dd = dx * dx + dy * dy
            if (dd < bestD && kotlin.math.abs(dx) < reach && kotlin.math.abs(dy) < reach) { bestD = dd; best = f }
        }
        return best
    }

    private val scaler = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(g: ScaleGestureDetector): Boolean {
            val ns = (scale * g.scaleFactor).coerceIn(fit, fit * 6f)
            ox = g.focusX - (g.focusX - ox) * ns / scale; oy = g.focusY - (g.focusY - oy) * ns / scale
            scale = ns; clamp(); invalidate(); return true
        }
    })

    private val gestures = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            ox -= dx; oy -= dy; clamp(); invalidate(); return true
        }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            hit(e.x, e.y)?.let { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onTap?.invoke(it); invalidate() }
            return true
        }
        override fun onLongPress(e: MotionEvent) {
            hit(e.x, e.y)?.let { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); onLong?.invoke(it) }
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            // between the whole plan and a close-up where you tapped
            val target = if (scale > fit * 1.3f) fit else fit * 2.6f
            ox = e.x - (e.x - ox) * target / scale; oy = e.y - (e.y - oy) * target / scale
            scale = target; clamp(); invalidate(); return true
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        scaler.onTouchEvent(e)
        if (!scaler.isInProgress) gestures.onTouchEvent(e)
        return true
    }
}
