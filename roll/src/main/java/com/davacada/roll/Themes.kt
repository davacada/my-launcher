package com.davacada.roll

import android.content.Context
import android.graphics.Color

/** A look for Roll itself (not the video): background, ink, accent, and a little character. */
class RollTheme(
    val id: String, val name: String, val blurb: String,
    val bg: Int, val text: Int, val sub: Int, val faint: Int, val accent: Int, val onAccent: Int,
    val grain: Int = 0xFFFFFFFF.toInt(),   // colour of the specks in the background
    val grainAmount: Float = 1f,
    val mono: Boolean = false,              // every label in a typewriter face
    val playhead: Int = 0xFFE5483B.toInt(),
)

object Themes {
    val ALL = listOf(
        RollTheme("matte", "Matte", "Black with grain, amber light",
            0xFF000000.toInt(), 0xFFEFE8DF.toInt(), 0xFF9A9086.toInt(), 0xFF6B6259.toInt(), 0xFFF2A541.toInt(), 0xFF141008.toInt()),
        RollTheme("darkroom", "Darkroom", "Safelight red, like printing film",
            0xFF0B0202.toInt(), 0xFFFFE0D8.toInt(), 0xFFB98479.toInt(), 0xFF7D5047.toInt(), 0xFFFF3D2E.toInt(), 0xFF1A0402.toInt(),
            grain = 0xFFFF4A3A.toInt(), grainAmount = 1.6f, playhead = 0xFFFFB199.toInt()),
        RollTheme("kodachrome", "Kodachrome", "Yellow box, warm brown shadows",
            0xFF120C05.toInt(), 0xFFF7EAD0.toInt(), 0xFFB79E74.toInt(), 0xFF7F6A4C.toInt(), 0xFFFFC21F.toInt(), 0xFF1E1302.toInt(),
            grain = 0xFFFFD58A.toInt(), grainAmount = 1.3f, playhead = 0xFFD9361E.toInt()),
        RollTheme("neon", "Neon Tokyo", "Night city, hot pink and cyan",
            0xFF05050F.toInt(), 0xFFEEF0FF.toInt(), 0xFF8D93C4.toInt(), 0xFF5A5F8C.toInt(), 0xFFFF2E93.toInt(), 0xFF1A0010.toInt(),
            grain = 0xFF6FE8FF.toInt(), grainAmount = 1.4f, playhead = 0xFF33E6FF.toInt()),
        RollTheme("teal", "Teal & Orange", "The blockbuster grade",
            0xFF021517.toInt(), 0xFFE6F4F1.toInt(), 0xFF83A7A2.toInt(), 0xFF557773.toInt(), 0xFFFF8A3D.toInt(), 0xFF1F0C00.toInt(),
            grain = 0xFF7FE0D6.toInt(), grainAmount = 1.2f, playhead = 0xFFFFD2A6.toInt()),
        RollTheme("super8", "Super 8", "Home movies, sepia and cream",
            0xFF19120A.toInt(), 0xFFF6E8CF.toInt(), 0xFFB59E7E.toInt(), 0xFF836F55.toInt(), 0xFFF0D194.toInt(), 0xFF241A0B.toInt(),
            grain = 0xFFF6E1B5.toInt(), grainAmount = 2.2f, playhead = 0xFFE0703A.toInt()),
        RollTheme("terminal", "Terminal", "Green phosphor, typewriter type",
            0xFF010A04.toInt(), 0xFFC6FFD6.toInt(), 0xFF5FAE79.toInt(), 0xFF3B724D.toInt(), 0xFF39FF7A.toInt(), 0xFF001A08.toInt(),
            grain = 0xFF39FF7A.toInt(), grainAmount = 1.2f, mono = true, playhead = 0xFFB6FF3B.toInt()),
        RollTheme("noir", "Noir", "Black and white, nothing else",
            0xFF080808.toInt(), 0xFFF2F2F2.toInt(), 0xFF8E8E8E.toInt(), 0xFF5E5E5E.toInt(), 0xFFFFFFFF.toInt(), 0xFF0A0A0A.toInt(),
            grainAmount = 1.5f, playhead = 0xFFFFFFFF.toInt()),
    )

    var current = ALL[0]; private set

    fun byId(id: String?) = ALL.firstOrNull { it.id == id } ?: ALL[0]

    /** Mix [a] towards [b] by [t] (0..1), opaque. */
    fun mix(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())
    fun alpha(c: Int, a: Float) = (c and 0x00FFFFFF) or ((a * 255).toInt().coerceIn(0, 255) shl 24)

    /** Load the saved theme into the colours every screen reads. */
    fun load(ctx: Context) = use(byId(ctx.getSharedPreferences("roll", Context.MODE_PRIVATE).getString("theme", "matte")))

    fun save(ctx: Context, t: RollTheme) { ctx.getSharedPreferences("roll", Context.MODE_PRIVATE).edit().putString("theme", t.id).apply(); use(t) }

    fun use(t: RollTheme) {
        current = t
        C.BG = t.bg; C.TEXT = t.text; C.SUB = t.sub; C.FAINT = t.faint; C.AMBER = t.accent; C.ON = t.onAccent
        C.SURF = mix(t.bg, t.text, 0.07f); C.BAR = mix(t.bg, t.text, 0.15f)
        C.PANEL = alpha(mix(t.bg, t.text, 0.03f), 0.95f)
        C.PLAYHEAD = t.playhead; C.MONO_ALL = t.mono
    }
}

/** A tiny picture of Roll in [t]: the viewer, a timeline with clips, the accent button. */
class ThemeSwatch(ctx: Context, private val t: RollTheme, private val on: Boolean) : android.view.View(ctx) {
    private val d = resources.displayMetrics.density
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val r = android.graphics.RectF()
    override fun onDraw(c: android.graphics.Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val rad = 14f * d
        val clip = android.graphics.Path().apply { addRoundRect(0f, 0f, w, h, rad, rad, android.graphics.Path.Direction.CW) }
        c.save(); c.clipPath(clip)
        p.style = android.graphics.Paint.Style.FILL
        p.color = t.bg; c.drawRect(0f, 0f, w, h, p)
        // grain
        val rnd = java.util.Random(t.id.hashCode().toLong())
        p.color = Themes.alpha(t.grain, (0.16f * t.grainAmount).coerceAtMost(0.5f))
        repeat(160) { c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, 0.6f * d, p) }
        // the viewer: a little frame with a sky and a horizon
        r.set(w * 0.22f, 10 * d, w * 0.78f, h * 0.46f)
        p.shader = android.graphics.LinearGradient(0f, r.top, 0f, r.bottom, Themes.mix(t.accent, t.bg, 0.35f), Themes.mix(t.bg, t.text, 0.12f), android.graphics.Shader.TileMode.CLAMP)
        c.drawRoundRect(r, 3 * d, 3 * d, p); p.shader = null
        p.color = Themes.alpha(t.text, 0.85f); c.drawCircle(r.centerX() + r.width() * 0.18f, r.top + r.height() * 0.32f, 4.5f * d, p)
        // timeline panel
        val ty = h * 0.54f
        p.color = Themes.mix(t.bg, t.text, 0.12f); c.drawRect(0f, ty, w, h, p)
        p.color = Themes.mix(t.bg, t.text, 0.18f); c.drawRect(0f, ty, w, ty + 6 * d, p)
        fun bar(x0: Float, x1: Float, y: Float, col: Int) { r.set(x0, y, x1, y + 9 * d); p.color = col; c.drawRoundRect(r, 2 * d, 2 * d, p) }
        bar(w * 0.08f, w * 0.55f, ty + 11 * d, 0xFF5677AB.toInt()); bar(w * 0.58f, w * 0.92f, ty + 11 * d, 0xFF5677AB.toInt())
        bar(w * 0.08f, w * 0.7f, ty + 23 * d, 0xFF2E6A47.toInt())
        bar(w * 0.3f, w * 0.62f, ty + 35 * d, 0xFF7A56B5.toInt())
        p.color = t.playhead; c.drawRect(w * 0.42f, ty + 7 * d, w * 0.42f + 1.6f * d, h - 18 * d, p)
        // accent button
        r.set(w * 0.08f, h - 15 * d, w * 0.92f, h - 6 * d); p.color = t.accent; c.drawRoundRect(r, 5 * d, 5 * d, p)
        p.color = t.onAccent; r.set(w * 0.36f, h - 11.5f * d, w * 0.64f, h - 9.5f * d); c.drawRoundRect(r, 1 * d, 1 * d, p)
        c.restore()
        p.style = android.graphics.Paint.Style.STROKE
        p.strokeWidth = (if (on) 2.5f else 1f) * d; p.color = if (on) C.AMBER else 0x26FFFFFF
        r.set(p.strokeWidth / 2, p.strokeWidth / 2, w - p.strokeWidth / 2, h - p.strokeWidth / 2); c.drawRoundRect(r, rad, rad, p)
    }
}
