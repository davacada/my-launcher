package com.davacada.suma

import android.content.Context
import android.graphics.Typeface

/** How keys are drawn. */
enum class KeyStyle { FLAT, GRID, RAISED, SOFT, OUTLINE, BLOCK, CHUNKY }

/** How the display is drawn. */
enum class DisplayStyle { BIG, SWISS, LCD, CLAY, LOG, TAPE, CARD }

/** One key's colours. */
class KeyPaint(val fill: Int, val text: Int, val shadow: Int = 0)

/**
 * A complete look for Suma: the six designs from the canvas plus the original.
 * Keys come in kinds: n (digits), f (AC, brackets, %), o (÷ × − +), e (=), s (scientific).
 */
class Theme(
    val id: String, val name: String,
    val bg: Int, val text: Int, val sub: Int, val accent: Int,
    val keys: KeyStyle, val display: DisplayStyle,
    val n: KeyPaint, val f: KeyPaint, val o: KeyPaint, val e: KeyPaint, val s: KeyPaint,
    val radius: Float,                 // dp; circles where [round]
    val round: Boolean = false,        // digit keys (and the rest of the basic pad) are circles
    val gap: Float = 8f,               // dp between keys
    val padBg: Int = 0,                // a panel behind the keys (Tape), or the grid lines (Swiss)
    val border: Int = 0, val borderW: Float = 0f,
    val font: String, val keyWeight: Int = 500, val bigWeight: Int = 300,
    val monoFont: String? = null,      // the LCD / tape / log text
    val labelsLeft: Boolean = false,   // Swiss: digits sit at the left of the key
    val ascii: Boolean = false,        // Terminal: * / - instead of × ÷ −
    val keyColors: Map<String, Int> = emptyMap(),   // Color Block: each operator its own colour
    val curves: List<Int>,
    val dark: Boolean,
) {
    private val faces = HashMap<String, Typeface>()

    /** The theme's font at a weight (variable fonts are set to it exactly). */
    fun face(c: Context, weight: Int, mono: Boolean = false): Typeface {
        val file = if (mono) (monoFont ?: font) else font
        return faces.getOrPut("$file/$weight") {
            try {
                Typeface.Builder(c.assets, "fonts/$file").setFontVariationSettings("'wght' $weight").setWeight(weight).build()
            } catch (e: Exception) { Typeface.create(Typeface.DEFAULT, weight, false) }
        }
    }

    fun label(k: String): String = if (!ascii) k else when (k) { "×" -> "*"; "÷" -> "/"; "−" -> "-"; else -> k }

    companion object {
        val ALL = listOf(
            Theme("original", "Original", 0xFF0B0B0D.toInt(), 0xFFF4F2EC.toInt(), 0xFF8D8E93.toInt(), 0xFFF2A541.toInt(),
                KeyStyle.FLAT, DisplayStyle.BIG,
                n = KeyPaint(0xFF1D1E22.toInt(), 0xFFF4F2EC.toInt()), f = KeyPaint(0xFF2C2E34.toInt(), 0xFFF4F2EC.toInt()),
                o = KeyPaint(0xFF2C2E34.toInt(), 0xFFF2A541.toInt()), e = KeyPaint(0xFFF2A541.toInt(), 0xFF15120B.toInt()),
                s = KeyPaint(0xFF151619.toInt(), 0xFFCFCDC6.toInt()), radius = 22f, font = "inter.ttf",
                curves = listOf(0xFFF2A541.toInt(), 0xFF6FB7FF.toInt(), 0xFFFF7B9C.toInt()), dark = true),
            Theme("swiss", "Swiss Grid", 0xFFF1EFEA.toInt(), 0xFF111111.toInt(), 0xFF555555.toInt(), 0xFFE4322B.toInt(),
                KeyStyle.GRID, DisplayStyle.SWISS,
                n = KeyPaint(0xFFF1EFEA.toInt(), 0xFF111111.toInt()), f = KeyPaint(0xFFF1EFEA.toInt(), 0xFF111111.toInt()),
                o = KeyPaint(0xFF111111.toInt(), 0xFFF1EFEA.toInt()), e = KeyPaint(0xFFE4322B.toInt(), 0xFFF1EFEA.toInt()),
                s = KeyPaint(0xFFE6E3DC.toInt(), 0xFF111111.toInt()), radius = 0f, gap = 0f, padBg = 0xFF111111.toInt(),
                font = "intertight.ttf", keyWeight = 300, bigWeight = 800, labelsLeft = true,
                curves = listOf(0xFFE4322B.toInt(), 0xFF111111.toInt(), 0xFF1D4ED8.toInt()), dark = false),
            Theme("pocket", "Pocket LCD", 0xFF55524C.toInt(), 0xFFD9D4C8.toInt(), 0xFFBDB7AA.toInt(), 0xFFE8862E.toInt(),
                KeyStyle.RAISED, DisplayStyle.LCD,
                n = KeyPaint(0xFFE9E5DC.toInt(), 0xFF2B2925.toInt(), 0xFFA9A397.toInt()), f = KeyPaint(0xFF8E8A82.toInt(), 0xFFF5F2EA.toInt(), 0xFF5E5B55.toInt()),
                o = KeyPaint(0xFF3A3834.toInt(), 0xFFF2EDE2.toInt(), 0xFF1C1B19.toInt()), e = KeyPaint(0xFFE8862E.toInt(), 0xFF2A1A08.toInt(), 0xFF9C4E12.toInt()),
                s = KeyPaint(0xFF6F6B64.toInt(), 0xFFF2EDE2.toInt(), 0xFF3F3C37.toInt()), radius = 14f, round = true, gap = 12f,
                font = "spacegrotesk.ttf", keyWeight = 600, bigWeight = 400, monoFont = "sharetechmono.ttf",
                curves = listOf(0xFF1E2A12.toInt(), 0xFF5B3A12.toInt(), 0xFF24465A.toInt()), dark = true),
            Theme("clay", "Soft Clay", 0xFFE8E4DE.toInt(), 0xFF3D3A36.toInt(), 0xFF8C857B.toInt(), 0xFFC86A4A.toInt(),
                KeyStyle.SOFT, DisplayStyle.CLAY,
                n = KeyPaint(0xFFE8E4DE.toInt(), 0xFF3D3A36.toInt()), f = KeyPaint(0xFFE8E4DE.toInt(), 0xFF8C857B.toInt()),
                o = KeyPaint(0xFFE8E4DE.toInt(), 0xFFC86A4A.toInt()), e = KeyPaint(0xFFC86A4A.toInt(), 0xFFFFF8F2.toInt()),
                s = KeyPaint(0xFFE8E4DE.toInt(), 0xFF6E675E.toInt()), radius = 24f, gap = 16f,
                font = "manrope.ttf", keyWeight = 600, bigWeight = 300,
                curves = listOf(0xFFC86A4A.toInt(), 0xFF5E74C9.toInt(), 0xFF5E9277.toInt()), dark = false),
            Theme("terminal", "Terminal", 0xFF0A0A0A.toInt(), 0xFFE6E6E6.toInt(), 0xFF6B6B6B.toInt(), 0xFFFFB23E.toInt(),
                KeyStyle.OUTLINE, DisplayStyle.LOG,
                n = KeyPaint(0, 0xFFE6E6E6.toInt()), f = KeyPaint(0, 0xFF8A8A8A.toInt()), o = KeyPaint(0, 0xFFFFB23E.toInt()),
                e = KeyPaint(0xFFFFB23E.toInt(), 0xFF0A0A0A.toInt()), s = KeyPaint(0, 0xFFB0B0B0.toInt()),
                radius = 2f, gap = 8f, border = 0xFF2E2E2E.toInt(), borderW = 1f,
                font = "jetbrainsmono.ttf", keyWeight = 400, bigWeight = 700, monoFont = "jetbrainsmono.ttf", ascii = true,
                curves = listOf(0xFFFFB23E.toInt(), 0xFF7CF59A.toInt(), 0xFF7DD3FC.toInt()), dark = true),
            Theme("tape", "Paper Tape", 0xFF3B342C.toInt(), 0xFFF3EBD8.toInt(), 0xFFCDBF9F.toInt(), 0xFFC2412D.toInt(),
                KeyStyle.CHUNKY, DisplayStyle.TAPE,
                n = KeyPaint(0xFF2F3A33.toInt(), 0xFFF3EBD8.toInt()), f = KeyPaint(0xFF5A4E3F.toInt(), 0xFFF3EBD8.toInt()),
                o = KeyPaint(0xFF1F2621.toInt(), 0xFFF3EBD8.toInt()), e = KeyPaint(0xFFC2412D.toInt(), 0xFFFFF4E6.toInt()),
                s = KeyPaint(0xFF463D32.toInt(), 0xFFF3EBD8.toInt()), radius = 10f, gap = 10f, padBg = 0xFF28231D.toInt(),
                font = "archivo.ttf", keyWeight = 600, bigWeight = 600, monoFont = "plexmono.ttf",
                curves = listOf(0xFFC2412D.toInt(), 0xFF2F6FA8.toInt(), 0xFF2F3A33.toInt()), dark = true),
            Theme("blocks", "Color Block", 0xFFFFE3D3.toInt(), 0xFF111111.toInt(), 0xFF4A4A4A.toInt(), 0xFFFFD23F.toInt(),
                KeyStyle.BLOCK, DisplayStyle.CARD,
                n = KeyPaint(0xFFFFFFFF.toInt(), 0xFF111111.toInt()), f = KeyPaint(0xFFFFFFFF.toInt(), 0xFF111111.toInt()),
                o = KeyPaint(0xFFFFFFFF.toInt(), 0xFF111111.toInt()), e = KeyPaint(0xFF111111.toInt(), 0xFFFFFFFF.toInt()),
                s = KeyPaint(0xFFFFFFFF.toInt(), 0xFF111111.toInt()), radius = 18f, round = true, gap = 14f,
                border = 0xFF111111.toInt(), borderW = 3f,
                font = "bricolage.ttf", keyWeight = 800, bigWeight = 800,
                keyColors = mapOf("÷" to 0xFF7BD88F.toInt(), "×" to 0xFFFFD23F.toInt(), "−" to 0xFF7CC4FF.toInt(), "+" to 0xFFFF8FB1.toInt(),
                    "AC" to 0xFFFF8FB1.toInt(), "2nd" to 0xFFFFD23F.toInt(), "x" to 0xFF7BD88F.toInt()),
                curves = listOf(0xFF111111.toInt(), 0xFFE0457B.toInt(), 0xFF2B8A4B.toInt()), dark = false),
        )

        fun byId(id: String?) = ALL.firstOrNull { it.id == id } ?: ALL[0]
    }
}
