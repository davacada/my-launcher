package com.davacada.sanka

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Shader
import android.hardware.fingerprint.FingerprintManager
import android.os.CancellationSignal
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/**
 * The lock screen, "Ridges": the whole screen is one giant fingerprint whose ridges run out from a point over the phone's
 * sensor like map contours. Ten digits (1 … 9, 0) stand in a thin column on the right at thumb height. A recognised
 * finger lights the ridges orange from the centre out; a wrong PIN flashes them red and shakes.
 * (Kept the class name so the rest of the app doesn't change.)
 */
class CircuitLock(ctx: Context) : View(ctx) {
    /** Where the point sits, as a share of the screen's width and height (lined up with the sensor in Settings). */
    var sensorX = 0.5f; var sensorY = 0.832f
    var numbers = true
    var adjusting = false
    /** How many digits have been typed (shown as small ticks). */
    var entered = 0; set(v) { field = v; invalidate() }
    var onDigit: ((Char) -> Unit)? = null
    var onPoint: (() -> Unit)? = null
    var onMoved: ((Float, Float) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d
    private val ORANGE = 0xFFFF5A36.toInt()
    private val INK = 0xFFE9E2D6.toInt()

    private val grain: Paint = Paint().apply {
        val n = 160
        val px = IntArray(n * n)
        val r = Random(42)
        for (i in px.indices) {
            val v = r.nextFloat()
            px[i] = if (v > 0.5f) Color.argb((14 + r.nextInt(22)), 255, 255, 255) else Color.argb(r.nextInt(40), 0, 0, 0)
        }
        val b = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
        shader = BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    private val ridge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1.1f); color = INK }
    private val hot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1.5f); color = ORANGE }
    private val hotGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(5f); color = ORANGE; maskFilter = BlurMaskFilter(dp(4f), BlurMaskFilter.Blur.NORMAL) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val digitP = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(17f); color = INK; typeface = android.graphics.Typeface.MONOSPACE; textAlign = Paint.Align.RIGHT }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(11f); color = INK; typeface = android.graphics.Typeface.MONOSPACE; alpha = 110; letterSpacing = 0.1f }
    private val via = Paint(Paint.ANTI_ALIAS_FLAG)

    private val rings = ArrayList<Path>()
    private val dotY = FloatArray(10)
    private var dotX = 0f; private var px = 0f; private var py = 0f

    private var lit = 0f            // 0 = dark, 1 = every ridge lit
    private var idle = 0f           // a slow breath on the first ridges
    private var pressed = -1; private var pressAlpha = 0f
    private var red = 0f            // wrong PIN / finger not recognised
    private var shake = 0f
    private val breath = ValueAnimator.ofFloat(0f, 1f).setDuration(2600).apply {
        repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE
        addUpdateListener { idle = it.animatedValue as Float; invalidate() }
    }

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) } // the blur glows need it

    override fun onAttachedToWindow() { super.onAttachedToWindow(); breath.start() }
    override fun onDetachedFromWindow() { breath.cancel(); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { layoutCircuit() }

    /** Lays out the ridges around the point and the column of digits. */
    fun layoutCircuit() {
        if (width == 0) return
        px = width * sensorX; py = height * sensorY
        dotX = width - dp(26f)
        val gap = dp(38f)
        val bottom = minOf(py + dp(30f), height - dp(40f))
        for (i in 0 until 10) dotY[i] = bottom - (9 - i) * gap
        // the ridges: loops that widen and drift upward, with a little wobble so they read as a print
        rings.clear()
        val far = hypot(maxOf(px, width - px), maxOf(py, height - py)) * 1.25f
        var k = 0
        while (true) {
            val r = dp(11f) + k * dp(9.5f)
            if (r > far) break
            val cy = py - k * dp(1.8f); val cx = px + k * dp(0.3f)
            val path = Path()
            val steps = 120
            for (s in 0..steps) {
                val a = s.toFloat() / steps * (2 * Math.PI).toFloat()
                // the wobble stays a few dp whatever the size, so neighbouring ridges never cross
                val wob = dp(2.2f) * kotlin.math.sin(3 * a + k * 0.7f) + dp(1.2f) * kotlin.math.sin(7 * a + k * 1.3f)
                val x = cx + kotlin.math.cos(a) * (r * 0.74f + wob)
                val y = cy + kotlin.math.sin(a) * (r * 1.02f + wob)
                if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close(); rings.add(path); k++
        }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF0B0B0B.toInt())
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), grain)
        c.save(); c.translate(shake, 0f)
        val n = rings.size.coerceAtLeast(1)
        val reach = lit * n          // how many ridges are lit
        for ((i, path) in rings.withIndex()) {
            // plain ridges fade out towards the edges
            ridge.color = if (red > 0f) blend(INK, 0xFFFF4A4A.toInt(), red) else INK
            val base = (42 - i * 0.8f).coerceIn(12f, 42f)
            ridge.alpha = (base + red * 120).toInt().coerceAtMost(255)
            c.drawPath(path, ridge)
            // lit: from the centre out; at rest, the first two ridges breathe
            val heat = when {
                i < reach -> (1f - (reach - i) / n * 0.6f).coerceIn(0.25f, 1f)
                lit == 0f && i == 0 -> 0.55f + 0.35f * idle
                lit == 0f && i == 1 -> 0.18f + 0.2f * idle
                else -> 0f
            }
            if (heat > 0f) {
                hot.alpha = (heat * 230).toInt(); c.drawPath(path, hot)
                if (i < reach && i < 6) { hotGlow.alpha = (heat * 90).toInt(); c.drawPath(path, hotGlow) }
            }
        }
        // the point over the sensor
        dot.color = when { red > 0f -> blend(ORANGE, 0xFFFF2020.toInt(), red); else -> ORANGE }
        c.drawCircle(px, py, dp(if (lit > 0f) 7f else 5f), dot)
        // the digits: a thin column on the right
        if (numbers) for (i in 0 until 10) {
            val y = dotY[i]
            var col = INK; var a = 225
            if (i == pressed && pressAlpha > 0f) { col = blend(INK, ORANGE, pressAlpha); a = 255 }
            if (lit >= 0.98f) col = ORANGE
            if (red > 0f) col = blend(col, 0xFFFF4A4A.toInt(), red)
            digitP.color = col; digitP.alpha = a
            c.drawText(((i + 1) % 10).toString(), dotX, y + dp(5f), digitP)
            if (i == pressed && pressAlpha > 0f) { hot.alpha = (pressAlpha * 255).toInt(); c.drawLine(dotX - dp(32f) * pressAlpha - dp(14f), y, dotX - dp(14f), y, hot) }
        } else for (i in 0 until 10) { dot.color = INK; dot.alpha = 120; c.drawCircle(dotX - dp(4f), dotY[i], dp(2.5f), dot); dot.alpha = 255 }
        // typed so far: small ticks above the column
        val ty = dotY[0] - dp(30f)
        for (k in 0 until entered) { dot.color = ORANGE; c.drawRect(dotX - dp(4f) - k * dp(9f), ty, dotX - k * dp(9f), ty + dp(2f), dot) }
        if (adjusting) {
            via.style = Paint.Style.STROKE; via.strokeWidth = dp(1.5f); via.color = 0x99FFFFFF.toInt()
            c.drawCircle(px, py, dp(28f), via)
        }
        c.restore()
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = ((a shr s and 255) * (1 - t) + (b shr s and 255) * t).toInt() shl s
        return ch(24) or ch(16) or ch(8) or ch(0)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (adjusting) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    sensorX = (e.x / width).coerceIn(0.1f, 0.9f); sensorY = (e.y / height).coerceIn(0.45f, 0.97f)
                    layoutCircuit()
                }
                MotionEvent.ACTION_UP -> onMoved?.invoke(sensorX, sensorY)
            }
            return true
        }
        if (e.actionMasked != MotionEvent.ACTION_DOWN) return true
        if (lit > 0f) return true
        if (hypot(e.x - px, e.y - py) < dp(36f)) { onPoint?.invoke(); return true }
        if (e.x > dotX - dp(48f)) {
            val i = (0 until 10).minByOrNull { abs(dotY[it] - e.y) } ?: return true
            if (abs(dotY[i] - e.y) <= dp(19f)) {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                flash(i)
                onDigit?.invoke(((i + 1) % 10).digitToChar())
            }
        }
        return true
    }

    private var flashAnim: ValueAnimator? = null
    private fun flash(i: Int) {
        flashAnim?.cancel()
        pressed = i
        flashAnim = ValueAnimator.ofFloat(1f, 0f).setDuration(360).apply {
            addUpdateListener { pressAlpha = it.animatedValue as Float; invalidate() }; start()
        }
    }

    /** Recognised: the ridges light orange from the point outwards, then [done]. */
    fun light(done: () -> Unit) {
        ValueAnimator.ofFloat(0f, 1f).setDuration(620).apply {
            interpolator = DecelerateInterpolator(1.3f)
            addUpdateListener { lit = it.animatedValue as Float; invalidate() }
            start()
        }
        postDelayed(done, 720)
    }

    /** Wrong PIN or finger: everything blinks red and shakes. */
    fun wrong() {
        performHapticFeedback(HapticFeedbackConstants.REJECT)
        entered = 0
        ValueAnimator.ofFloat(0f, 1f).setDuration(420).apply {
            addUpdateListener {
                val t = it.animatedValue as Float
                red = if (t < 0.5f) t * 2 else (1 - t) * 2
                shake = (Math.sin(t * Math.PI * 6) * dp(10f) * (1 - t)).toFloat()
                invalidate()
            }
            start()
        }
    }

    /** Finger not recognised: only the point blinks. */
    fun pointMiss() {
        ValueAnimator.ofFloat(1f, 0f).setDuration(380).apply {
            addUpdateListener { red = (it.animatedValue as Float) * 0.8f; invalidate() }; start()
        }
    }
}

/**
 * Listens for the fingerprint without a pop-up window: the phone shows only its own small sensor icon over the
 * sensor, so the lock screen stays visible. Falls back to the system window when this isn't available.
 */
class FingerListener(private val ctx: Context) {
    private var cancel: CancellationSignal? = null
    @Suppress("DEPRECATION")
    private val fm: FingerprintManager? = try { ctx.getSystemService(FingerprintManager::class.java) } catch (e: Exception) { null }

    @Suppress("DEPRECATION")
    val usable: Boolean get() = try { fm != null && fm.isHardwareDetected && fm.hasEnrolledFingerprints() } catch (e: SecurityException) { false }

    @Suppress("DEPRECATION")
    fun start(ok: () -> Unit, miss: () -> Unit, stopped: (String) -> Unit): Boolean {
        stop()
        val m = fm ?: return false
        val c = CancellationSignal()
        cancel = c
        return try {
            m.authenticate(null, c, 0, object : FingerprintManager.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: FingerprintManager.AuthenticationResult?) { cancel = null; ok() }
                override fun onAuthenticationFailed() { miss() }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    if (cancel === c) cancel = null
                    if (errorCode != FingerprintManager.FINGERPRINT_ERROR_CANCELED && errorCode != FingerprintManager.FINGERPRINT_ERROR_USER_CANCELED) stopped(errString?.toString() ?: "")
                }
            }, null)
            true
        } catch (e: Exception) { cancel = null; false }
    }

    fun stop() { cancel?.cancel(); cancel = null }
    val listening get() = cancel != null
}
