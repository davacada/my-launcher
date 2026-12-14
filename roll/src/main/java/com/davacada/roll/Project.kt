package com.davacada.roll

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * One clip on the timeline: a piece [startMs, endMs) of a video, played at [speed].
 * Photos and frozen frames are short still videos Roll makes itself ([still]); a reversed clip points at a
 * reversed copy, and remembers the original in [revOf] so it can be turned back.
 */
class Clip(
    var uri: String,
    var sourceMs: Long,            // full length of the source video
    var startMs: Long,
    var endMs: Long,
    var speed: Float = 1f,
    var volume: Float = 1f,
    var w: Int = 0, var h: Int = 0, // as shown (rotation applied)
    val id: String = UUID.randomUUID().toString(),
) {
    // framing: how the clip sits in the frame
    var fit = false                // false: fill the frame (crop) · true: whole picture, with a background around it
    var bg = "blur"                // background when it doesn't fill: blur, black, white
    var scale = 1f                 // 1 = as fitted/filled
    var ox = 0f; var oy = 0f       // position, in frame widths / heights (+x right, +y up)
    var rot = 0f                   // degrees, clockwise
    var flip = false
    var kenBurns = false           // a slow push-in over the clip
    // the transition into the next clip
    var trans = "none"; var transMs = 500L
    // what kind of clip
    var still = ""                 // "" a video · "photo" · "freeze"
    var revOf: String? = null      // JSON of the clip before it was reversed
    // on V2 and up (overlays): where it starts in the edit, which track (0 = V2), how see-through
    var at = 0L; var track = 0; var opacity = 1f
    val endAt get() = at + lengthMs

    /** Keyframes: how the clip is framed at moments of it (edit time from its start); in between it glides. */
    val keys = ArrayList<Key>()
    /** A speed ramp: speeds at 6 evenly spaced points of the clip (null = one steady [speed]). */
    var ramp: FloatArray? = null
    // V2 / V3 only: a mask, how it blends, and green screen
    var mask = "none"; var maskW = 0.7f; var maskH = 0.7f; var feather = 0.08f; var maskInv = false
    var blend = "normal"
    var keyOn = false; var keyColor = 0xFF00FF00.toInt(); var keySim = 0.25f; var keySmooth = 0.1f
    /** Mask, blend and key packed for the shaders (3 × vec4). */
    fun layerExtra(): FloatArray = floatArrayOf(
        when (mask) { "rect" -> 1f; "circle" -> 2f; else -> 0f }, maskW, maskH, feather,
        BLENDS.indexOfFirst { it.first == blend }.coerceAtLeast(0).toFloat(), if (keyOn) 1f else 0f, keySim, keySmooth,
        ((keyColor shr 16) and 255) / 255f, ((keyColor shr 8) and 255) / 255f, (keyColor and 255) / 255f, if (maskInv) 1f else 0f)

    // stabilise: the shake measured (x, y in fractions of the picture per sample, [stabStep] ms of source apart) and how hard to smooth it
    var stab: FloatArray? = null; var stabStep = 100L; var stabMode = "off"
    val stabZoom get() = if (stab == null || stabMode == "off") 1f else when (stabMode) { "gentle" -> 1.06f; "strong" -> 1.12f; else -> 1.18f }
    /** The correction (ox, oy) at source time [srcOff], for the chosen strength. */
    fun stabAt(srcOff: Long): Pair<Float, Float> {
        val d = stab ?: return 0f to 0f
        if (stabMode == "off" || d.size < 4) return 0f to 0f
        val n = d.size / 2
        val f = (srcOff.toFloat() / stabStep).coerceIn(0f, n - 1f); val i = f.toInt().coerceAtMost(n - 2); val w = f - i
        fun raw(k: Int, c: Int) = d[k * 2 + c]
        fun at(c: Int) = raw(i, c) + (raw(i + 1, c) - raw(i, c)) * w
        val win = when (stabMode) { "gentle" -> 500L; "strong" -> 1500L; else -> 0L }
        fun smooth(c: Int): Float {
            if (win == 0L) { var s2 = 0f; for (k in 0 until n) s2 += raw(k, c); return s2 / n }   // locked: hold the average spot
            val r = (win / stabStep).toInt().coerceAtLeast(1); var sum = 0f; var cnt = 0
            for (k in (i - r).coerceAtLeast(0)..(i + r).coerceAtMost(n - 1)) { sum += raw(k, c); cnt++ }
            return sum / cnt
        }
        val m = (stabZoom - 1f) / 2f
        return (smooth(0) - at(0)).coerceIn(-m, m) to -(smooth(1) - at(1)).coerceIn(-m, m)
    }

    /** Its sound was moved to an A track (the item [detachedId]). */
    var detached = false; var detachedId = ""

    /** How long it lasts in the edit (after speed or the ramp). */
    val lengthMs get() = ramp?.let { r -> val span = (endMs - startMs).toDouble() / STEPS; stepSpeeds(r).sumOf { span / it }.toLong() } ?: ((endMs - startMs) / speed).toLong()

    /** The ramp as [STEPS] steady pieces (what the preview, export and sound all use, so they agree). */
    fun stepSpeeds(r: FloatArray = ramp!!): FloatArray = FloatArray(STEPS) { k ->
        val x = (k + 0.5f) / STEPS * (r.size - 1); val i = x.toInt().coerceAtMost(r.size - 2); val f = x - i
        (r[i] + (r[i + 1] - r[i]) * f).coerceIn(0.1f, 10f)
    }
    /** Source time (ms after [startMs]) shown at [localMs] of edit time into the clip. */
    fun srcAt(localMs: Long): Long {
        val r = ramp ?: return (localMs * speed).toLong()
        val span = (endMs - startMs).toDouble() / STEPS; var left = localMs.toDouble(); var src = 0.0
        for (sp in stepSpeeds(r)) { val len = span / sp; if (left <= len) return (src + left * sp).toLong(); left -= len; src += span }
        return (endMs - startMs)
    }
    /** Edit time into the clip where source time [srcOff] (ms after [startMs]) shows. */
    fun localAt(srcOff: Long): Long {
        val r = ramp ?: return (srcOff / speed).toLong()
        val span = (endMs - startMs).toDouble() / STEPS; var left = srcOff.toDouble(); var t = 0.0
        for (sp in stepSpeeds(r)) { if (left <= span) return (t + left / sp).toLong(); left -= span; t += span / sp }
        return t.toLong()
    }
    /** Playback speed at source time [srcOff]. */
    fun speedAtSrc(srcOff: Long): Float {
        val r = ramp ?: return speed
        val k = ((srcOff.toDouble() / (endMs - startMs).coerceAtLeast(1)) * STEPS).toInt().coerceIn(0, STEPS - 1)
        return stepSpeeds(r)[k]
    }
    /** Keeps the ramp's shape when only part of the clip [fromSrc, toSrc) (ms after [startMs]) is kept. */
    fun subRamp(fromSrc: Long, toSrc: Long): FloatArray? {
        val r = ramp ?: return null; val d = (endMs - startMs).toFloat().coerceAtLeast(1f)
        return FloatArray(r.size) { k -> val src = fromSrc + (toSrc - fromSrc) * k / (r.size - 1f); speedAtSrc(src.toLong().coerceAtMost((d - 1).toLong())) }
    }

    /** Framing at [localMs] of the clip: keyframes if it has them, else its steady framing. */
    fun poseAt(localMs: Long): Key {
        if (keys.isEmpty()) return Key(0, scale, ox, oy, rot, opacity)
        val ks = keys.sortedBy { it.t }
        if (localMs <= ks.first().t) return ks.first()
        if (localMs >= ks.last().t) return ks.last()
        val b = ks.indexOfFirst { it.t > localMs }; val a = ks[b - 1]; val z = ks[b]
        val f = ((localMs - a.t).toFloat() / (z.t - a.t).coerceAtLeast(1)).let { it * it * (3 - 2 * it) }   // ease in and out
        fun l(x: Float, y: Float) = x + (y - x) * f
        return Key(localMs, l(a.scale, z.scale), l(a.ox, z.ox), l(a.oy, z.oy), l(a.rot, z.rot), l(a.op, z.op))
    }
    /** Puts the current framing into a keyframe at [localMs] (replacing one within 120 ms). */
    fun setKey(localMs: Long) {
        keys.removeAll { kotlin.math.abs(it.t - localMs) < 120 }
        keys.add(Key(localMs, scale, ox, oy, rot, opacity)); keys.sortBy { it.t }
    }
    fun keyNear(localMs: Long) = keys.firstOrNull { kotlin.math.abs(it.t - localMs) < 120 }
    val aspect get() = if (w > 0 && h > 0) w.toFloat() / h else 16f / 9f

    fun json(): JSONObject = JSONObject().put("u", uri).put("src", sourceMs).put("s", startMs).put("e", endMs)
        .put("sp", speed.toDouble()).put("v", volume.toDouble()).put("w", w).put("h", h).put("id", id)
        .put("fit", fit).put("bg", bg).put("sc", scale.toDouble()).put("ox", ox.toDouble()).put("oy", oy.toDouble()).put("rot", rot.toDouble())
        .put("fl", flip).put("kb", kenBurns).put("tr", trans).put("trm", transMs).put("still", still).put("at", at).put("trk", track).put("op", opacity.toDouble()).apply { revOf?.let { put("rev", it) } }
        .apply { if (keys.isNotEmpty()) put("keys", JSONArray().apply { keys.forEach { put(it.json()) } }); ramp?.let { r -> put("ramp", JSONArray().apply { r.forEach { put(it.toDouble()) } }) }; if (detached) put("det", detachedId)
            if (mask != "none") { put("mk", mask); put("mw", maskW.toDouble()); put("mh", maskH.toDouble()); put("mf", feather.toDouble()); put("mi", maskInv) }
            if (blend != "normal") put("bl", blend)
            if (keyOn) { put("ky", keyColor); put("ks", keySim.toDouble()); put("ksm", keySmooth.toDouble()) }
            stab?.let { d -> put("st", JSONArray().apply { d.forEach { put(it.toDouble()) } }); put("sts", stabStep); put("stm", stabMode) } }

    fun copy() = from(json().put("id", UUID.randomUUID().toString()))
    fun framingFrom(o: Clip) { fit = o.fit; bg = o.bg; scale = o.scale; ox = o.ox; oy = o.oy; rot = o.rot; flip = o.flip }

    companion object {
        fun from(o: JSONObject) = Clip(o.getString("u"), o.optLong("src"), o.optLong("s"), o.optLong("e"),
            o.optDouble("sp", 1.0).toFloat(), o.optDouble("v", 1.0).toFloat(), o.optInt("w"), o.optInt("h"), o.optString("id", UUID.randomUUID().toString())).apply {
            fit = o.optBoolean("fit"); bg = o.optString("bg", "blur"); scale = o.optDouble("sc", 1.0).toFloat()
            ox = o.optDouble("ox", 0.0).toFloat(); oy = o.optDouble("oy", 0.0).toFloat(); rot = o.optDouble("rot", 0.0).toFloat()
            flip = o.optBoolean("fl"); kenBurns = o.optBoolean("kb"); trans = o.optString("tr", "none"); transMs = o.optLong("trm", 500L)
            still = o.optString("still", ""); revOf = if (o.has("rev")) o.optString("rev") else null
            at = o.optLong("at"); track = o.optInt("trk"); opacity = o.optDouble("op", 1.0).toFloat()
            o.optJSONArray("keys")?.let { a -> for (k in 0 until a.length()) keys.add(Key.from(a.getJSONObject(k))) }
            o.optJSONArray("ramp")?.let { a -> ramp = FloatArray(a.length()) { a.optDouble(it, 1.0).toFloat() } }
            if (o.has("det")) { detached = true; detachedId = o.optString("det") }
            mask = o.optString("mk", "none"); maskW = o.optDouble("mw", 0.7).toFloat(); maskH = o.optDouble("mh", 0.7).toFloat(); feather = o.optDouble("mf", 0.08).toFloat(); maskInv = o.optBoolean("mi")
            blend = o.optString("bl", "normal")
            if (o.has("ky")) { keyOn = true; keyColor = o.optInt("ky"); keySim = o.optDouble("ks", 0.25).toFloat(); keySmooth = o.optDouble("ksm", 0.1).toFloat() }
            o.optJSONArray("st")?.let { a -> stab = FloatArray(a.length()) { a.optDouble(it, 0.0).toFloat() }; stabStep = o.optLong("sts", 100); stabMode = o.optString("stm", "strong") }
        }
        const val STEPS = 24
        val BLENDS = listOf("normal" to "Normal", "screen" to "Screen", "multiply" to "Multiply", "overlay" to "Overlay", "add" to "Add", "lighten" to "Lighten", "darken" to "Darken")
        /** Ready-made speed ramps (6 points each). */
        val RAMPS = listOf(
            "Montage" to floatArrayOf(2f, 2f, 0.5f, 0.5f, 2f, 2f),
            "Hero" to floatArrayOf(1f, 1f, 0.2f, 0.2f, 1f, 1f),
            "Bullet" to floatArrayOf(1.5f, 0.35f, 0.15f, 0.15f, 0.35f, 1.5f),
            "Jump cut" to floatArrayOf(1f, 1f, 4f, 4f, 1f, 1f),
            "Flash in" to floatArrayOf(5f, 3f, 1f, 1f, 1f, 1f),
            "Flash out" to floatArrayOf(1f, 1f, 1f, 1f, 3f, 5f),
            "Slow end" to floatArrayOf(1f, 1f, 1f, 0.6f, 0.3f, 0.2f),
        )
    }
}

/** A keyframe: framing at time [t] (ms into the clip, edit time). */
class Key(var t: Long, var scale: Float, var ox: Float, var oy: Float, var rot: Float, var op: Float) {
    fun json(): JSONObject = JSONObject().put("t", t).put("s", scale.toDouble()).put("x", ox.toDouble()).put("y", oy.toDouble()).put("r", rot.toDouble()).put("o", op.toDouble())
    companion object {
        fun from(o: JSONObject) = Key(o.optLong("t"), o.optDouble("s", 1.0).toFloat(), o.optDouble("x", 0.0).toFloat(), o.optDouble("y", 0.0).toFloat(), o.optDouble("r", 0.0).toFloat(), o.optDouble("o", 1.0).toFloat())
    }
}

/** The colour grade: a film look (or your own LUT) plus the adjust sliders, grain and vignette. */
class Grade(
    var look: String = "none",     // a look id from Looks, or "lut:<file name>"
    var strength: Float = 1f,
    var grain: Float = -1f,        // -1 = the look's own amount
    var vignette: Float = -1f,
    var exposure: Float = 0f,      // -1..1
    var contrast: Float = 0f,      // -1..1
    var saturation: Float = 0f,    // -1..1
    var warmth: Float = 0f,        // -1..1 (Temp)
    var tint: Float = 0f,          // -1 green .. 1 magenta
    var highlights: Float = 0f, var shadows: Float = 0f, var whites: Float = 0f, var blacks: Float = 0f,
    var vibrance: Float = 0f,
    var overlay: String = "none",  // an Overlays id
    var overlayAmount: Float = 0.8f,
    /** Colour mix: hue, saturation, luminance (-1..1) for red, orange, yellow, green, aqua, blue, purple, magenta. */
    val mix: FloatArray = FloatArray(24),
) {
    // more colour: fade, hue, split toning
    var fade = 0f; var hue = 0f
    var shHue = 0.55f; var shSat = 0f; var hiHue = 0.09f; var hiSat = 0f; var balance = 0f
    // light effects drawn on the picture itself: bloom, halation, colour fringing, sharpen
    var bloom = 0f; var halation = 0f; var aberration = 0f; var sharpen = 0f
    /** Skin tones: hue (pinker ← → more golden), saturation, luminance, and unify (pulls patchy skin onto one even tone); 0 = untouched. */
    var skinHue = 0f; var skinSat = 0f; var skinLum = 0f; var skinUnify = 0f
    val skinned get() = skinHue != 0f || skinSat != 0f || skinLum != 0f || skinUnify != 0f
    fun fx() = floatArrayOf(bloom, halation, aberration, sharpen)
    /** A grade applied after this one (an adjustment layer over the project's grade). */
    var next: Grade? = null
    val mixed get() = mix.any { it != 0f }
    /** True when nothing changes the colours. */
    val neutral: Boolean get() = look == "none" && exposure == 0f && contrast == 0f && saturation == 0f && warmth == 0f && tint == 0f &&
        highlights == 0f && shadows == 0f && whites == 0f && blacks == 0f && vibrance == 0f && !mixed && !skinned && fade == 0f && hue == 0f && shSat == 0f && hiSat == 0f && (next?.neutral ?: true)

    fun json(): JSONObject = JSONObject().put("look", look).put("str", strength.toDouble()).put("gr", grain.toDouble()).put("vi", vignette.toDouble())
        .put("ex", exposure.toDouble()).put("co", contrast.toDouble()).put("sa", saturation.toDouble()).put("wa", warmth.toDouble())
        .put("ti", tint.toDouble()).put("hi", highlights.toDouble()).put("sh", shadows.toDouble()).put("wh", whites.toDouble()).put("bl", blacks.toDouble()).put("vb", vibrance.toDouble())
        .put("ov", overlay).put("ova", overlayAmount.toDouble()).put("mix", JSONArray().apply { mix.forEach { put(it.toDouble()) } })
        .put("fd", fade.toDouble()).put("hu", hue.toDouble()).put("shh", shHue.toDouble()).put("shs", shSat.toDouble()).put("hih", hiHue.toDouble()).put("his", hiSat.toDouble()).put("bal", balance.toDouble())
        .put("bloom", bloom.toDouble()).put("hal", halation.toDouble()).put("ab", aberration.toDouble()).put("shp", sharpen.toDouble())
        .put("skh", skinHue.toDouble()).put("sks", skinSat.toDouble()).put("skl", skinLum.toDouble()).put("sku", skinUnify.toDouble())
        .apply { next?.let { put("next", it.json()) } }
    fun copyFrom(g: Grade) {
        look = g.look; strength = g.strength; grain = g.grain; vignette = g.vignette; exposure = g.exposure; contrast = g.contrast; saturation = g.saturation; warmth = g.warmth
        tint = g.tint; highlights = g.highlights; shadows = g.shadows; whites = g.whites; blacks = g.blacks; vibrance = g.vibrance
        overlay = g.overlay; overlayAmount = g.overlayAmount; g.mix.copyInto(mix)
        fade = g.fade; hue = g.hue; shHue = g.shHue; shSat = g.shSat; hiHue = g.hiHue; hiSat = g.hiSat; balance = g.balance
        bloom = g.bloom; halation = g.halation; aberration = g.aberration; sharpen = g.sharpen
        skinHue = g.skinHue; skinSat = g.skinSat; skinLum = g.skinLum; skinUnify = g.skinUnify
        next = g.next?.let { n -> Grade().apply { copyFrom(n) } }
    }
    companion object {
        /** [top] laid over [base]: colours one after the other; grain, vignette, effects and overlay — the stronger. */
        fun stacked(base: Grade, top: Grade): Grade = Grade().apply {
            copyFrom(base)
            var tail: Grade = this; while (tail.next != null) tail = tail.next!!
            tail.next = Grade().apply { copyFrom(top); next = null; grain = 0f; vignette = 0f }
            grain = maxOf(Looks.grainOf(base), Looks.grainOf(top)); vignette = maxOf(Looks.vignetteOf(base), Looks.vignetteOf(top))
            if (top.overlay != "none") { overlay = top.overlay; overlayAmount = top.overlayAmount }
            bloom = maxOf(bloom, top.bloom); halation = maxOf(halation, top.halation); aberration = maxOf(aberration, top.aberration); sharpen = maxOf(sharpen, top.sharpen)
        }
        fun from(o: JSONObject?) = if (o == null) Grade() else Grade(o.optString("look", "none"), o.optDouble("str", 1.0).toFloat(), o.optDouble("gr", -1.0).toFloat(),
            o.optDouble("vi", -1.0).toFloat(), o.optDouble("ex", 0.0).toFloat(), o.optDouble("co", 0.0).toFloat(), o.optDouble("sa", 0.0).toFloat(), o.optDouble("wa", 0.0).toFloat(),
            o.optDouble("ti", 0.0).toFloat(), o.optDouble("hi", 0.0).toFloat(), o.optDouble("sh", 0.0).toFloat(), o.optDouble("wh", 0.0).toFloat(), o.optDouble("bl", 0.0).toFloat(), o.optDouble("vb", 0.0).toFloat(),
            o.optString("ov", "none"), o.optDouble("ova", 0.8).toFloat(),
            FloatArray(24).also { m -> o.optJSONArray("mix")?.let { a -> for (i in 0 until minOf(24, a.length())) m[i] = a.optDouble(i).toFloat() } }).apply {
            fade = o.optDouble("fd", 0.0).toFloat(); hue = o.optDouble("hu", 0.0).toFloat(); shHue = o.optDouble("shh", 0.55).toFloat(); shSat = o.optDouble("shs", 0.0).toFloat()
            hiHue = o.optDouble("hih", 0.09).toFloat(); hiSat = o.optDouble("his", 0.0).toFloat(); balance = o.optDouble("bal", 0.0).toFloat()
            bloom = o.optDouble("bloom", 0.0).toFloat(); halation = o.optDouble("hal", 0.0).toFloat(); aberration = o.optDouble("ab", 0.0).toFloat(); sharpen = o.optDouble("shp", 0.0).toFloat()
            skinHue = o.optDouble("skh", 0.0).toFloat(); skinSat = o.optDouble("sks", 0.0).toFloat(); skinLum = o.optDouble("skl", 0.0).toFloat(); skinUnify = o.optDouble("sku", 0.0).toFloat()
        }
    }
}

class Project(val id: String = UUID.randomUUID().toString(), var name: String = "Untitled", val created: Long = System.currentTimeMillis()) {
    var updated = System.currentTimeMillis()
    val clips = mutableListOf<Clip>()
    var grade = Grade()
    var aspect = "original"        // original, 9:16, 4:5, 1:1, 4:3, 16:9, 21:9
    val texts = mutableListOf<TextItem>()
    /** Markers on the ruler: your own (tap the flag) and beats found in the music. */
    val markers = mutableListOf<Marker>()
    val audio = mutableListOf<AudioItem>()
    var duck = true                // music dips under voiceovers
    /** The clips' sound crossfades across each cut over this long (0 = straight cuts). */
    var xfadeMs = 0L
    /** Effects on the clips' own sound (A1). */
    val clipFx = SoundFx()
    /** Export: bring the whole mix to an even, full loudness (about −14 LUFS) without clipping. */
    var normalize = true
    // track controls: video (clips), titles, audio (music + voice)
    var vMute = false; var vSolo = false; var vLock = false; var vHide = false
    var tHide = false; var tLock = false
    /** Audio tracks after A1 (A1 is the clips' own sound): A2, A3, … each with mute / solo / lock. */
    val aTracks = mutableListOf(Track())
    class Track(var mute: Boolean = false, var solo: Boolean = false, var lock: Boolean = false, var hide: Boolean = false) {
        fun json(): JSONObject = JSONObject().put("m", mute).put("s", solo).put("l", lock).put("h", hide)
    }
    /** Clips on V2, V3 … (over V1), placed freely in time. */
    val overlays = mutableListOf<Clip>()
    /** V2, V3 …: hide and lock. */
    val vTracks = mutableListOf<Track>()
    /** Adjustment layers: a grade over everything below them, for a stretch of time. */
    val adjusts = mutableListOf<Adjust>()
    class Adjust(val id: String = UUID.randomUUID().toString(), var at: Long = 0, var lengthMs: Long = 5000, var grade: Grade = Grade()) {
        val endAt get() = at + lengthMs
        /** Its channel: FX1 = 0 (lowest), FX2 above it … higher ones are applied after lower ones. */
        var track = 0
        fun json(): JSONObject = JSONObject().put("id", id).put("at", at).put("len", lengthMs).put("grade", grade.json()).put("tk", track)
        companion object { fun from(o: JSONObject) = Adjust(o.optString("id", UUID.randomUUID().toString()), o.optLong("at"), o.optLong("len", 5000), Grade.from(o.optJSONObject("grade"))).apply { track = o.optInt("tk", 0) } }
    }
    fun adjustAt(t: Long) = adjusts.lastOrNull { t >= it.at && t < it.endAt }
    fun adjustAt(k: Int, t: Long) = adjusts.lastOrNull { it.track == k && t >= it.at && t < it.endAt }
    fun fxCount() = (adjusts.maxOfOrNull { it.track } ?: -1) + 1
    fun textCount() = (texts.maxOfOrNull { it.track } ?: -1) + 1
    /** While an adjustment layer is being graded, the project's own grade waits here (and is what gets saved). */
    var baseGrade: Grade? = null
    /** The grade at [t]: the project's, with an adjustment layer over it if there's one there. */
    fun gradeAt(t: Long): Grade {
        val b = baseGrade ?: grade
        val over = adjusts.filter { t >= it.at && t < it.endAt }.sortedBy { it.track }
        var g = b
        for (a in over) g = Grade.stacked(g, a.grade)   // FX1, then FX2 on top of it …
        return g
    }
    /** Black filler at the end of V1, there so V2 / V3 can run past the last clip. */
    fun gapCount() = clips.takeLastWhile { it.still == "gap" }.size
    /** The overlay showing on track [k] at [t], if any. */
    fun overlayAt(k: Int, t: Long) = overlays.lastOrNull { it.track == k && t >= it.at && t < it.endAt }
    private fun anySolo() = vSolo || aTracks.any { it.solo }
    /** Whether the clips' own sound (A1) is heard. */
    fun clipSound() = !mute && !vMute && (!anySolo() || vSolo)
    /** Whether audio track [i] (0 = A2) is heard. */
    fun trackSound(i: Int): Boolean { val t = aTracks.getOrNull(i) ?: return !mute; return !mute && !t.mute && (!anySolo() || t.solo) }
    fun musicSound() = aTracks.indices.any { trackSound(it) }
    fun trackLocked(i: Int) = aTracks.getOrNull(i)?.lock == true
    var mute = false

    val lengthMs get() = clips.sumOf { it.lengthMs }

    /** Where each clip starts on the timeline. */
    fun startOf(i: Int) = clips.take(i).sumOf { it.lengthMs }

    /** Which clip is at [t] on the timeline, and how far into it. */
    fun at(t: Long): Pair<Int, Long> {
        var acc = 0L
        clips.forEachIndexed { i, c -> if (t < acc + c.lengthMs || i == clips.size - 1) return i to (t - acc).coerceIn(0, c.lengthMs); acc += c.lengthMs }
        return 0 to 0L
    }

    fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("created", created).put("updated", updated)
        .put("clips", JSONArray().apply { clips.forEach { put(it.json()) } }).put("grade", (baseGrade ?: grade).json()).put("aspect", aspect).put("mute", mute)
        .put("texts", JSONArray().apply { texts.forEach { put(it.json()) } })
        .put("audio", JSONArray().apply { audio.forEach { put(it.json()) } }).put("duck", duck).put("cfx", clipFx.json()).put("norm", normalize).put("xf", xfadeMs)
        .put("tracks", JSONObject().put("vm", vMute).put("vs", vSolo).put("vl", vLock).put("vh", vHide).put("th", tHide).put("tl", tLock))
        .put("atracks", JSONArray().apply { aTracks.forEach { put(it.json()) } })
        .put("overlays", JSONArray().apply { overlays.forEach { put(it.json()) } }).put("vtracks", JSONArray().apply { vTracks.forEach { put(it.json()) } })
        .put("adjusts", JSONArray().apply { adjusts.forEach { put(it.json()) } })
        .put("markers", JSONArray().apply { markers.forEach { put(JSONObject().put("t", it.t).put("b", it.beat)) } })

    /** Takes everything from [q] (undo / redo). */
    fun copyFrom(q: Project) {
        clips.clear(); clips.addAll(q.clips); grade = q.grade; aspect = q.aspect; mute = q.mute; name = q.name
        texts.clear(); texts.addAll(q.texts); audio.clear(); audio.addAll(q.audio); duck = q.duck; clipFx.copyFrom(q.clipFx); normalize = q.normalize; xfadeMs = q.xfadeMs
        vMute = q.vMute; vSolo = q.vSolo; vLock = q.vLock; vHide = q.vHide; tHide = q.tHide; tLock = q.tLock
        aTracks.clear(); aTracks.addAll(q.aTracks.map { Track(it.mute, it.solo, it.lock) })
        adjusts.clear(); adjusts.addAll(q.adjusts)
        markers.clear(); markers.addAll(q.markers)
        overlays.clear(); overlays.addAll(q.overlays); vTracks.clear(); vTracks.addAll(q.vTracks.map { Track(it.mute, it.solo, it.lock, it.hide) })
    }

    companion object {
        fun from(o: JSONObject) = Project(o.getString("id"), o.optString("name", "Untitled"), o.optLong("created")).apply {
            updated = o.optLong("updated")
            o.optJSONArray("clips")?.let { a -> for (i in 0 until a.length()) clips.add(Clip.from(a.getJSONObject(i))) }
            grade = Grade.from(o.optJSONObject("grade")); aspect = o.optString("aspect", "original"); mute = o.optBoolean("mute")
            o.optJSONArray("texts")?.let { a -> for (i in 0 until a.length()) texts.add(TextItem.from(a.getJSONObject(i))) }
            o.optJSONArray("audio")?.let { a -> for (i in 0 until a.length()) audio.add(AudioItem.from(a.getJSONObject(i))) }
            o.optJSONArray("markers")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { markers.add(Marker(it.optLong("t"), it.optBoolean("b"))) } }
            duck = o.optBoolean("duck", true); clipFx.copyFrom(SoundFx.from(o.optJSONObject("cfx"))); normalize = o.optBoolean("norm", true); xfadeMs = o.optLong("xf", 0L)
            o.optJSONObject("tracks")?.let { t -> vMute = t.optBoolean("vm"); vSolo = t.optBoolean("vs"); vLock = t.optBoolean("vl"); vHide = t.optBoolean("vh"); tHide = false; tLock = false   // the T1 lane is gone; titles always show
                aTracks[0] = Track(t.optBoolean("am"), t.optBoolean("as"), t.optBoolean("al")) }
            o.optJSONArray("atracks")?.let { a -> aTracks.clear(); for (i in 0 until a.length()) a.getJSONObject(i).let { aTracks.add(Track(it.optBoolean("m"), it.optBoolean("s"), it.optBoolean("l"))) }; if (aTracks.isEmpty()) aTracks.add(Track()) }
            audio.forEach { it.track = it.track.coerceIn(0, aTracks.size - 1) }
            o.optJSONArray("vtracks")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { vTracks.add(Track(lock = it.optBoolean("l"), hide = it.optBoolean("h"))) } }
            o.optJSONArray("overlays")?.let { a -> for (i in 0 until a.length()) overlays.add(Clip.from(a.getJSONObject(i))) }
            o.optJSONArray("adjusts")?.let { a -> for (i in 0 until a.length()) adjusts.add(Adjust.from(a.getJSONObject(i))) }
            while (vTracks.size < (overlays.maxOfOrNull { it.track + 1 } ?: 0)) vTracks.add(Track())
        }
    }
}

class Projects(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "projects").apply { mkdirs() }
    val lutDir = File(ctx.filesDir, "luts").apply { mkdirs() }

    fun all() = (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
        .mapNotNull { try { Project.from(JSONObject(it.readText())) } catch (e: Exception) { null } }
        .sortedByDescending { it.updated }

    fun save(p: Project) {
        p.updated = System.currentTimeMillis()
        val t = File(dir, p.id + ".tmp"); t.writeText(p.json().toString()); t.renameTo(File(dir, p.id + ".json"))
    }

    fun delete(p: Project) {
        File(dir, p.id + ".json").delete()
        // let go of the videos this project used, unless another project still uses them
        val still = all().flatMap { q -> q.clips.map { it.uri } }.toSet()
        val mine = File(ctx.filesDir, "media").absolutePath
        p.clips.map { it.uri }.distinct().filter { it !in still && it.contains(mine) }.forEach { u -> try { File(Uri.parse(u).path!!).delete() } catch (e: Exception) {} }
        p.clips.map { it.uri }.distinct().filter { it !in still }.forEach { u ->
            try { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(u), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
        }
    }
}

/** A marker at [t] (edit time); [beat] ones come from the music. */
class Marker(val t: Long, val beat: Boolean = false)
