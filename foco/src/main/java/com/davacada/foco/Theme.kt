package com.davacada.foco

/**
 * How Foco looks. Each theme sets colours and a style for its keys:
 * CLAY — soft, puffy, lit from the top-left (light and dark shadows);
 * FLAT — paper-like, a thin outline; GLOW — dark with lit edges; BEVEL — hardware keys, like the desk.
 */
enum class KeyStyle { CLAY, FLAT, GLOW, BEVEL }

class Theme(
    val id: String,
    val name: String,
    val bg: Int,           // the screen
    val surface: Int,      // panels
    val key: Int,          // keys and fader caps
    val ink: Int,          // text
    val sub: Int,          // quieter text
    val accent: Int,       // what's on / selected / the fader fill
    val onAccent: Int,     // text on the accent
    val go: Int,           // the GO key
    val track: Int,        // fader tracks, pads
    val shadow: Int,       // dark shadow (clay) / glow colour
    val light: Int,        // light shadow (clay)
    val style: KeyStyle,
    val radius: Float,     // dp
    val font: String,      // asset name
    val weight: Int,       // normal text weight
    val dark: Boolean,
)

object Themes {
    val all = listOf(
        Theme("clay", "Soft Clay", bg = 0xFFEDE3D9.toInt(), surface = 0xFFEDE3D9.toInt(), key = 0xFFF3EAE1.toInt(),
            ink = 0xFF4A3A33.toInt(), sub = 0xFF9A877C.toInt(), accent = 0xFFD9774B.toInt(), onAccent = 0xFFFFF7F0.toInt(),
            go = 0xFF7FB38A.toInt(), track = 0xFFE2D5C9.toInt(), shadow = 0x55A88C78, light = 0xE6FFFFFF.toInt(),
            style = KeyStyle.CLAY, radius = 22f, font = "nunito.ttf", weight = 650, dark = false),
        Theme("clay-night", "Clay Night", bg = 0xFF2E2826.toInt(), surface = 0xFF2E2826.toInt(), key = 0xFF38302D.toInt(),
            ink = 0xFFF0E2D6.toInt(), sub = 0xFFA08F84.toInt(), accent = 0xFFE68A5C.toInt(), onAccent = 0xFF2E2826.toInt(),
            go = 0xFF86C495.toInt(), track = 0xFF262120.toInt(), shadow = 0x99120E0D.toInt(), light = 0x22FFFFFF,
            style = KeyStyle.CLAY, radius = 22f, font = "nunito.ttf", weight = 650, dark = true),
        Theme("stage", "Stage Red", bg = 0xFF000000.toInt(), surface = 0xFF0B0505.toInt(), key = 0xFF160A0A.toInt(),
            ink = 0xFFE0453A.toInt(), sub = 0xFF7A2A24.toInt(), accent = 0xFFB3261E.toInt(), onAccent = 0xFF000000.toInt(),
            go = 0xFFB3261E.toInt(), track = 0xFF0E0606.toInt(), shadow = 0x00000000, light = 0x00000000,
            style = KeyStyle.FLAT, radius = 10f, font = "inter.ttf", weight = 500, dark = true),
        Theme("neon", "Neon", bg = 0xFF0A0B1A.toInt(), surface = 0xFF10122A.toInt(), key = 0xFF14173A.toInt(),
            ink = 0xFFE6F1FF.toInt(), sub = 0xFF6F7BB0.toInt(), accent = 0xFF29E6F0.toInt(), onAccent = 0xFF061018.toInt(),
            go = 0xFFFF3FA4.toInt(), track = 0xFF0C0E22.toInt(), shadow = 0xFF29E6F0.toInt(), light = 0xFFFF3FA4.toInt(),
            style = KeyStyle.GLOW, radius = 14f, font = "spacegrotesk.ttf", weight = 500, dark = true),
        Theme("paper", "Paper", bg = 0xFFFAF8F4.toInt(), surface = 0xFFFFFFFF.toInt(), key = 0xFFFFFFFF.toInt(),
            ink = 0xFF16161A.toInt(), sub = 0xFF8A8A92.toInt(), accent = 0xFF16161A.toInt(), onAccent = 0xFFFFFFFF.toInt(),
            go = 0xFF1F7A4D.toInt(), track = 0xFFEFECE6.toInt(), shadow = 0xFF16161A.toInt(), light = 0x00000000,
            style = KeyStyle.FLAT, radius = 12f, font = "dmsans.ttf", weight = 500, dark = false),
        Theme("console", "Console", bg = 0xFF1C1D20.toInt(), surface = 0xFF232428.toInt(), key = 0xFF3A3C42.toInt(),
            ink = 0xFFEDEDED.toInt(), sub = 0xFF8C8F96.toInt(), accent = 0xFFF2A93B.toInt(), onAccent = 0xFF1C1D20.toInt(),
            go = 0xFF3FB56B.toInt(), track = 0xFF121315.toInt(), shadow = 0xFF000000.toInt(), light = 0x33FFFFFF,
            style = KeyStyle.BEVEL, radius = 6f, font = "inter.ttf", weight = 550, dark = true),
    )
    fun byId(id: String?) = all.firstOrNull { it.id == id } ?: all[0]
}
