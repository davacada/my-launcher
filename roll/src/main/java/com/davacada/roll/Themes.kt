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
    // ---- style, beyond colour
    val light: Boolean = false,            // a light page (paper), dark ink
    val face: String? = null,              // UI font (assets/fonts), regular
    val bold: String? = null,              // UI font for titles and labels
    val scale: Float = 1f,                 // text size (pixel fonts run small)
    val caps: Boolean = false,             // titles and labels in capitals
    val radius: Float = 1f,                // corner roundness: 0 = square
    val border: Float = 0f,                // ink outline on filled shapes, dp
    val shadow: Float = 0f,                // hard offset shadow under main buttons and cards, dp
    val pattern: String = "grain",         // grain · scan (CRT lines) · dots (halftone) · plain
    val clips: IntArray? = null,           // timeline colours: video, video strip, music, voice, title, caption, adjust
    val tilt: Boolean = false,             // stickers: buttons sit slightly crooked
)

object Themes {
    val ALL = listOf(
        RollTheme("matte", "Matte", "Black with grain, amber light",
            0xFF000000.toInt(), 0xFFEFE8DF.toInt(), 0xFF9A9086.toInt(), 0xFF6B6259.toInt(), 0xFFF2A541.toInt(), 0xFF141008.toInt()),
        RollTheme("obsidian", "Obsidian", "Black glass, ice-blue light",
            0xFF07090D.toInt(), 0xFFE8EEF7.toInt(), 0xFF8A94A8.toInt(), 0xFF586176.toInt(), 0xFF7CC8FF.toInt(), 0xFF041220.toInt(),
            grain = 0xFF9FD6FF.toInt(), grainAmount = 0.8f, playhead = 0xFF7CC8FF.toInt(),
            face = "ui_grotesk.ttf", bold = "ui_grotesk.ttf", radius = 1.35f, pattern = "grain",
            clips = intArrayOf(0xFF1E3A5C.toInt(), 0xFF2B5584.toInt(), 0xFF1B4D52.toInt(), 0xFF22666C.toInt(), 0xFF4A3F7A.toInt(), 0xFF2E5E7A.toInt(), 0xFF5A3A6E.toInt())),
        RollTheme("ember", "Ember", "Charcoal with a glowing orange core",
            0xFF0C0806.toInt(), 0xFFF6E7DC.toInt(), 0xFFAA8C7B.toInt(), 0xFF6E584B.toInt(), 0xFFFF5A1F.toInt(), 0xFF190700.toInt(),
            grain = 0xFFFF7A3A.toInt(), grainAmount = 1.7f, playhead = 0xFFFFC24A.toInt(),
            face = "ui_grotesk.ttf", bold = "f_archivo.ttf", radius = 0.7f, pattern = "grain",
            clips = intArrayOf(0xFF5A2411.toInt(), 0xFF7A3417.toInt(), 0xFF3E2A1F.toInt(), 0xFF56392A.toInt(), 0xFF8A4A12.toInt(), 0xFF6B3A1E.toInt(), 0xFF7A1F1F.toInt())),
        RollTheme("velvet", "Midnight cinema", "Navy velvet seats, gold lettering",
            0xFF06071A.toInt(), 0xFFF2EADA.toInt(), 0xFF9D95B6.toInt(), 0xFF625C7F.toInt(), 0xFFD9B25F.toInt(), 0xFF1A1405.toInt(),
            grain = 0xFFD9B25F.toInt(), grainAmount = 0.9f, playhead = 0xFFE8C77A.toInt(),
            face = "ui_grotesk.ttf", bold = "f_dmserif.ttf", radius = 0.55f, pattern = "grain",
            clips = intArrayOf(0xFF2A2559.toInt(), 0xFF3A3478.toInt(), 0xFF1F3A4A.toInt(), 0xFF2A4D60.toInt(), 0xFF6B4A1E.toInt(), 0xFF5A3F5E.toInt(), 0xFF6A2738.toInt())),
        RollTheme("carbon", "Carbon", "Carbon fibre and racing red",
            0xFF0A0A0B.toInt(), 0xFFEDEDEE.toInt(), 0xFF8E8E94.toInt(), 0xFF5E5E64.toInt(), 0xFFE10600.toInt(), 0xFFFFFFFF.toInt(),
            grain = 0xFFFFFFFF.toInt(), grainAmount = 0.5f, playhead = 0xFFE10600.toInt(),
            face = "ui_grotesk.ttf", bold = "f_archivo.ttf", caps = true, radius = 0.25f, pattern = "weave",
            clips = intArrayOf(0xFF2E2F33.toInt(), 0xFF3C3D42.toInt(), 0xFF26282B.toInt(), 0xFF35373B.toInt(), 0xFF8A0E0B.toInt(), 0xFF4A4C52.toInt(), 0xFFB30F0A.toInt())),
        RollTheme("synth", "Synthwave", "Purple night, neon grid to the horizon",
            0xFF0A0317.toInt(), 0xFFF4E9FF.toInt(), 0xFFA48CCB.toInt(), 0xFF6B5692.toInt(), 0xFFFF3CAC.toInt(), 0xFF1A0012.toInt(),
            grain = 0xFF3CF0FF.toInt(), grainAmount = 1f, playhead = 0xFF3CF0FF.toInt(),
            face = "ui_grotesk.ttf", bold = "ui_grotesk.ttf", radius = 0.9f, pattern = "grid",
            clips = intArrayOf(0xFF4B1F7A.toInt(), 0xFF6A2BA8.toInt(), 0xFF14506B.toInt(), 0xFF176A8C.toInt(), 0xFFA01F6E.toInt(), 0xFF2F3F9E.toInt(), 0xFF8C2BA0.toInt())),
        RollTheme("abyss", "Abyss", "Deep sea, glowing creatures",
            0xFF010A0D.toInt(), 0xFFD8F6F1.toInt(), 0xFF6DA59F.toInt(), 0xFF456C67.toInt(), 0xFF2EF2C9.toInt(), 0xFF00140F.toInt(),
            grain = 0xFF2EF2C9.toInt(), grainAmount = 1.3f, playhead = 0xFF8AF7FF.toInt(),
            face = "ui_grotesk.ttf", bold = "ui_grotesk.ttf", radius = 1.4f, pattern = "dots",
            clips = intArrayOf(0xFF0D3B44.toInt(), 0xFF125060.toInt(), 0xFF0E3F36.toInt(), 0xFF135447.toInt(), 0xFF1F3F6B.toInt(), 0xFF155E5A.toInt(), 0xFF3B2E6B.toInt())),
        RollTheme("stealth", "Stealth", "Night-ops olive, stencil labels, grid",
            0xFF0C0E0A.toInt(), 0xFFE2E5D4.toInt(), 0xFF949883.toInt(), 0xFF61654F.toInt(), 0xFFC6D36A.toInt(), 0xFF141705.toInt(),
            grain = 0xFFC6D36A.toInt(), grainAmount = 0.8f, playhead = 0xFFC6D36A.toInt(),
            face = "f_spacemono.ttf", bold = "f_archivo.ttf", caps = true, radius = 0f, border = 1f, pattern = "grid",
            clips = intArrayOf(0xFF3A4128.toInt(), 0xFF4A5233.toInt(), 0xFF2E3A2F.toInt(), 0xFF3B4A3C.toInt(), 0xFF5C5A2A.toInt(), 0xFF46503A.toInt(), 0xFF6B3E26.toInt())),
        RollTheme("brutalist", "Brutalist", "Paper, thick ink lines, hard shadows",
            0xFFF4F0E6.toInt(), 0xFF111111.toInt(), 0xFF4A4740.toInt(), 0xFF8A857A.toInt(), 0xFFFF4D1F.toInt(), 0xFF111111.toInt(),
            grain = 0xFF111111.toInt(), grainAmount = 0.6f, playhead = 0xFFFF5B3A.toInt(),
            light = true, face = "ui_grotesk.ttf", bold = "f_archivo.ttf", caps = true, radius = 0f, border = 2f, shadow = 4f, pattern = "plain",
            clips = intArrayOf(0xFF3B5BFF.toInt(), 0xFF2A44D6.toInt(), 0xFF1FBF6A.toInt(), 0xFF16A35A.toInt(), 0xFFFF5B3A.toInt(), 0xFFFF8A3D.toInt(), 0xFFB45AFF.toInt())),
        RollTheme("vhs", "VHS deck", "A 90s tape deck, orange timecode",
            0xFF16130F.toInt(), 0xFFFFC27A.toInt(), 0xFFB98C5A.toInt(), 0xFF7A6045.toInt(), 0xFFFF6A2B.toInt(), 0xFF16130F.toInt(),
            grain = 0xFFFFB347.toInt(), grainAmount = 1f, playhead = 0xFFFF4A3A.toInt(),
            face = "ui_vt323.ttf", bold = "ui_vt323.ttf", scale = 1.3f, caps = true, radius = 0.45f, shadow = 3f, pattern = "scan",
            clips = intArrayOf(0xFFE9DFC8.toInt(), 0xFFD8CBAE.toInt(), 0xFFCFC2A3.toInt(), 0xFFC2B48F.toInt(), 0xFFFF6A2B.toInt(), 0xFFFFB347.toInt(), 0xFFFF4A3A.toInt())),
        RollTheme("riso", "Riso zine", "Pink and blue overprint, stickers",
            0xFFFBF3EA.toInt(), 0xFF1D3FBF.toInt(), 0xFF5A6BB8.toInt(), 0xFF9AA2CF.toInt(), 0xFFFF4F9A.toInt(), 0xFFFBF3EA.toInt(),
            grain = 0xFFFF4F9A.toInt(), grainAmount = 1f, playhead = 0xFFFF4F9A.toInt(),
            light = true, face = "ui_grotesk.ttf", bold = "ui_grotesk.ttf", radius = 0.35f, pattern = "dots", tilt = true,
            clips = intArrayOf(0xFF1D3FBF.toInt(), 0xFF3A5BE0.toInt(), 0xFFFFCF3A.toInt(), 0xFFFFB02E.toInt(), 0xFFFF4F9A.toInt(), 0xFFFF7EB6.toInt(), 0xFF2FB8A6.toInt())),
        RollTheme("bauhaus", "Bauhaus", "Swiss grid, primary blocks, big numbers",
            0xFFEFE9DD.toInt(), 0xFF141414.toInt(), 0xFF55514A.toInt(), 0xFF8E887C.toInt(), 0xFFE2342B.toInt(), 0xFFEFE9DD.toInt(),
            grain = 0xFF141414.toInt(), grainAmount = 0.4f, playhead = 0xFFE2342B.toInt(),
            light = true, face = "ui_grotesk.ttf", bold = "f_dmserif.ttf", radius = 0f, pattern = "plain",
            clips = intArrayOf(0xFF141414.toInt(), 0xFF2B2B2B.toInt(), 0xFF2846C7.toInt(), 0xFF1F37A0.toInt(), 0xFFE2342B.toInt(), 0xFFF3C623.toInt(), 0xFFF3C623.toInt())),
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
        C.SHEET = mix(t.bg, t.text, 0.05f)
        if (t.light) { C.SURF = mix(t.bg, t.text, 0.06f); C.BAR = mix(t.bg, t.text, 0.1f); C.PANEL = alpha(mix(t.bg, 0xFFFFFFFF.toInt(), 0.35f), 0.97f); C.SHEET = mix(t.bg, 0xFFFFFFFF.toInt(), 0.45f) }
        faces.clear()
    }

    private val faces = HashMap<String, android.graphics.Typeface>()
    /** The theme's UI typeface ([bold] for titles and labels), or null for the phone's own. */
    fun face(ctx: Context, bold: Boolean): android.graphics.Typeface? {
        val f = (if (bold) current.bold else current.face) ?: return null
        return faces.getOrPut(f) {
            try { android.graphics.Typeface.Builder(ctx.assets, "fonts/$f").apply { if (f == "ui_grotesk.ttf") setFontVariationSettings("'wght' ${if (bold) 700 else 450}") }.build() }
            catch (e: Exception) { android.graphics.Typeface.DEFAULT }
        }
    }

    /** Puts a hard offset shadow (ink block) behind [v]'s background, for themes that have one. */
    fun lift(v: android.view.View, radius: Float) {
        val t = current; if (t.shadow <= 0f) return
        val d = v.resources.displayMetrics.density; val o = (t.shadow * d).toInt()
        val bg = v.background ?: return
        val sh = android.graphics.drawable.GradientDrawable().apply { setColor(if (t.light) t.text else 0xFF000000.toInt()); cornerRadius = radius * t.radius }
        v.background = android.graphics.drawable.LayerDrawable(arrayOf(sh, bg)).apply { setLayerInset(0, o, o, 0, 0); setLayerInset(1, 0, 0, o, o) }
        v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight + o, v.paddingBottom + o)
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
        fun bar(x0: Float, x1: Float, y: Float, col: Int) {
            r.set(x0, y, x1, y + 9 * d); p.color = col; c.drawRoundRect(r, 2 * d * t.radius, 2 * d * t.radius, p)
            if (t.border > 0) { p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = t.text; c.drawRoundRect(r, 0f, 0f, p); p.style = android.graphics.Paint.Style.FILL }
        }
        val cl = t.clips ?: intArrayOf(0xFF5677AB.toInt(), 0, 0xFF2E6A47.toInt(), 0, 0xFF7A56B5.toInt())
        bar(w * 0.08f, w * 0.55f, ty + 11 * d, cl[0]); bar(w * 0.58f, w * 0.92f, ty + 11 * d, cl[0])
        bar(w * 0.08f, w * 0.7f, ty + 23 * d, cl[2])
        bar(w * 0.3f, w * 0.62f, ty + 35 * d, cl[4])
        if (t.pattern == "scan") { p.color = 0x22000000; var y = 0f; while (y < h) { c.drawRect(0f, y, w, y + 1 * d, p); y += 3 * d } }
        if (t.pattern == "dots") { p.color = Themes.alpha(t.grain, 0.3f); var y = 3 * d; while (y < ty) { var x = 3 * d; while (x < w) { c.drawCircle(x, y, 1.1f * d, p); x += 7 * d }; y += 7 * d } }
        p.color = t.playhead; c.drawRect(w * 0.42f, ty + 7 * d, w * 0.42f + 1.6f * d, h - 18 * d, p)
        // accent button
        if (t.shadow > 0) { r.set(w * 0.08f + 2 * d, h - 13 * d, w * 0.92f + 2 * d, h - 4 * d); p.color = if (t.light) t.text else 0xFF000000.toInt(); c.drawRect(r, p) }
        r.set(w * 0.08f, h - 15 * d, w * 0.92f, h - 6 * d); p.color = t.accent; c.drawRoundRect(r, 5 * d * t.radius, 5 * d * t.radius, p)
        if (t.border > 0) { p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = t.text; c.drawRect(r, p); p.style = android.graphics.Paint.Style.FILL }
        p.color = t.onAccent; r.set(w * 0.36f, h - 11.5f * d, w * 0.64f, h - 9.5f * d); c.drawRoundRect(r, 1 * d, 1 * d, p)
        c.restore()
        p.style = android.graphics.Paint.Style.STROKE
        p.strokeWidth = (if (on) 2.5f else 1f) * d; p.color = if (on) C.AMBER else 0x26FFFFFF
        r.set(p.strokeWidth / 2, p.strokeWidth / 2, w - p.strokeWidth / 2, h - p.strokeWidth / 2); c.drawRoundRect(r, rad, rad, p)
    }
}
