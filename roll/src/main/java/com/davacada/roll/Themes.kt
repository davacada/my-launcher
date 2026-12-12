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
    val skin: String = "std",              // how the timeline draws: std · hud · neon · chrome · comic · console · sumi
    val fill: String = "flat",             // filled buttons: flat · outline (wire/neon) · metal (chrome) · bevel (hardware)
    val brand: String? = null,             // the ROLL wordmark font
    val shadowColor: Int = 0,              // colour of the hard shadow (0 = ink/black)
)

object Themes {
    val ALL = listOf(
        RollTheme("matte", "Matte", "Black with grain, amber light",
            0xFF000000.toInt(), 0xFFEFE8DF.toInt(), 0xFF9A9086.toInt(), 0xFF6B6259.toInt(), 0xFFF2A541.toInt(), 0xFF141008.toInt()),
        RollTheme("hud", "HUD", "Fighter-jet visor, green wireframe",
            0xFF020805.toInt(), 0xFFB8FFD6.toInt(), 0xFF4FBF84.toInt(), 0xFF2E7A52.toInt(), 0xFF5DFFA0.toInt(), 0xFF5DFFA0.toInt(),
            grain = 0xFF5DFFA0.toInt(), grainAmount = 0.6f, playhead = 0xFF5DFFA0.toInt(),
            face = "ui_techmono.ttf", bold = "ui_techmono.ttf", brand = "ui_orbitron.ttf", scale = 1.05f, caps = true, radius = 0f, pattern = "hud",
            skin = "hud", fill = "outline",
            clips = intArrayOf(0xFF0E3A24.toInt(), 0xFF145A36.toInt(), 0xFF0C2E1E.toInt(), 0xFF123E28.toInt(), 0xFF1A4A2E.toInt(), 0xFF1E5A3A.toInt(), 0xFF2A5A1E.toInt())),
        RollTheme("neon", "Neon sign", "Lit tubes on a dark brick wall",
            0xFF0D0A0C.toInt(), 0xFFFFE3F4.toInt(), 0xFFB48AA6.toInt(), 0xFF7A5A70.toInt(), 0xFFFF4FD8.toInt(), 0xFFFF4FD8.toInt(),
            grain = 0xFFFF4FD8.toInt(), grainAmount = 0.5f, playhead = 0xFFFFFFFF.toInt(),
            face = "ui_tiltneon.ttf", bold = "ui_tiltneon.ttf", brand = "ui_monoton.ttf", radius = 1.6f, pattern = "brick",
            skin = "neon", fill = "outline",
            clips = intArrayOf(0xFF4FF3FF.toInt(), 0xFF4FF3FF.toInt(), 0xFF7DFF6A.toInt(), 0xFF7DFF6A.toInt(), 0xFFFF4FD8.toInt(), 0xFFFFD23F.toInt(), 0xFFB57BFF.toInt())),
        RollTheme("chrome", "Liquid chrome", "Y2K mirror metal and bubbles",
            0xFF05050A.toInt(), 0xFFE9EEF7.toInt(), 0xFF8E97AC.toInt(), 0xFF5D6680.toInt(), 0xFF9FB4D8.toInt(), 0xFF101420.toInt(),
            grain = 0xFFB8C8FF.toInt(), grainAmount = 0.6f, playhead = 0xFFE6ECF6.toInt(),
            face = "ui_grotesk.ttf", bold = "ui_unbounded.ttf", brand = "ui_unbounded.ttf", radius = 2.2f, pattern = "blobs",
            skin = "chrome", fill = "metal",
            clips = intArrayOf(0xFF8E9AB4.toInt(), 0xFFB8C3D8.toInt(), 0xFF7AF0FF.toInt(), 0xFFB6FF7A.toInt(), 0xFFFF7AD9.toInt(), 0xFFB07AFF.toInt(), 0xFFFFD27A.toInt())),
        RollTheme("comic", "Comic noir", "Black ink, halftone, one red",
            0xFF0B0B0B.toInt(), 0xFFF2F2F2.toInt(), 0xFFA8A8A8.toInt(), 0xFF707070.toInt(), 0xFFE3172B.toInt(), 0xFFF2F2F2.toInt(),
            grain = 0xFF9A9A9A.toInt(), grainAmount = 1f, playhead = 0xFFE3172B.toInt(),
            face = "ui_grotesk.ttf", bold = "ui_bangers.ttf", brand = "ui_bangers.ttf", scale = 1.05f, caps = true, radius = 0.4f, border = 2.5f, shadow = 3f, pattern = "dots",
            skin = "comic", shadowColor = 0xFFE3172B.toInt(), tilt = true,
            clips = intArrayOf(0xFF1D1D1D.toInt(), 0xFF2A2A2A.toInt(), 0xFF1D1D1D.toInt(), 0xFF2A2A2A.toInt(), 0xFFF2F2F2.toInt(), 0xFFE3172B.toInt(), 0xFFE3172B.toInt())),
        RollTheme("console", "Studio console", "Rack hardware, keys and LED meters",
            0xFF16171A.toInt(), 0xFFDCDFE5.toInt(), 0xFF8E929B.toInt(), 0xFF5E626B.toInt(), 0xFFFF9F0A.toInt(), 0xFF1A0D00.toInt(),
            grain = 0xFFFFFFFF.toInt(), grainAmount = 0.5f, playhead = 0xFFFF9F0A.toInt(),
            face = "ui_inter.ttf", bold = "ui_inter.ttf", brand = "ui_inter.ttf", caps = true, radius = 0.25f, pattern = "brushed",
            skin = "console", fill = "bevel",
            clips = intArrayOf(0xFF2A3A52.toInt(), 0xFF35496A.toInt(), 0xFF2C3A2F.toInt(), 0xFF35473A.toInt(), 0xFF3A2F4A.toInt(), 0xFF2F3E4A.toInt(), 0xFF4A3A2A.toInt())),
        RollTheme("sumi", "Sumi ink", "Brush, paper and a red seal",
            0xFF0E0D0B.toInt(), 0xFFECE6DA.toInt(), 0xFF9C9384.toInt(), 0xFF6A6357.toInt(), 0xFFC8102E.toInt(), 0xFFECE6DA.toInt(),
            grain = 0xFFECE6DA.toInt(), grainAmount = 0.9f, playhead = 0xFFC8102E.toInt(),
            face = "sys:serif", bold = "f_dmserif.ttf", brand = "f_dmserif.ttf", radius = 1f, pattern = "paper",
            skin = "sumi",
            clips = intArrayOf(0xFFD9D2C4.toInt(), 0xFFECE6DA.toInt(), 0xFFB8B0A2.toInt(), 0xFFCFC7B8.toInt(), 0xFFC8102E.toInt(), 0xFF8A2A2A.toInt(), 0xFF6A6357.toInt())),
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
        return file(ctx, f, bold)
    }
    /** The wordmark font. */
    fun brand(ctx: Context): android.graphics.Typeface? = (current.brand ?: current.bold)?.let { file(ctx, it, true) }

    private val VARIABLE = setOf("ui_grotesk.ttf", "ui_orbitron.ttf", "ui_unbounded.ttf", "ui_inter.ttf", "ui_tiltneon.ttf")
    private fun file(ctx: Context, f: String, bold: Boolean): android.graphics.Typeface = faces.getOrPut(f + bold) {
        if (f == "sys:serif") return@getOrPut android.graphics.Typeface.create(android.graphics.Typeface.SERIF, if (bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        try {
            android.graphics.Typeface.Builder(ctx.assets, "fonts/$f").apply {
                if (f in VARIABLE) setFontVariationSettings("'wght' ${when { f == "ui_tiltneon.ttf" -> 400; bold -> if (f == "ui_unbounded.ttf") 600 else 700; else -> 450 }}")
            }.build()
        } catch (e: Exception) { android.graphics.Typeface.DEFAULT }
    }

    /** Puts a hard offset shadow (ink block) behind [v]'s background, for themes that have one. */
    fun lift(v: android.view.View, radius: Float) {
        val t = current; if (t.shadow <= 0f) return
        val d = v.resources.displayMetrics.density; val o = (t.shadow * d).toInt()
        val bg = v.background ?: return
        val sh = android.graphics.drawable.GradientDrawable().apply { setColor(if (t.shadowColor != 0) t.shadowColor else if (t.light) t.text else 0xFF000000.toInt()); cornerRadius = radius * t.radius }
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
