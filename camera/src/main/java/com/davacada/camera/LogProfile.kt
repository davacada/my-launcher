package com.davacada.camera

import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.TonemapCurve
import android.net.Uri
import android.provider.MediaStore
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Picture profiles for video.
 *  STD  – the phone's own look (contrasty, sharpened, ready to post).
 *  FLAT – softer contrast and less sharpening: a little room to grade, still watchable.
 *  LOG  – a log curve (like Blackmagic Film / S-Log): lifted shadows, protected highlights, no sharpening,
 *         minimal noise reduction and a higher bitrate. Grade it, or put the matching LUT on it.
 */
object LogProfile {
    const val STD = 0; const val FLAT = 1; const val LOG = 2; const val HLG = 3
    val NAMES = listOf("STD", "FLAT", "LOG", "HLG 10")

    // "PRO Log": y = C + A·log10(x + B). Phones expose a grey card at about 0.09 of the sensor's range (a stop under
    // the textbook 0.18, to keep highlights), so the fit is: black → 0.10, grey (0.09) → 0.45, sensor clip → 0.95.
    // That reads lighter and flatter than the phone's own picture everywhere below the highlights.
    private const val Y0 = 0.10; private const val YG = 0.45; private const val Y1 = 0.95
    private const val GREY = 0.09
    private val B: Double; private val A: Double; private val C: Double
    init {
        // solve for B by bisection: (YG - Y0) / (Y1 - Y0) = log((GREY+B)/B) / log((1+B)/B)
        val want = (YG - Y0) / (Y1 - Y0)
        var lo = 1e-5; var hi = 1.0
        repeat(80) {
            val m = (lo + hi) / 2
            val r = log10((GREY + m) / m) / log10((1 + m) / m)
            if (r > want) lo = m else hi = m   // smaller B → steeper shadows → bigger ratio
        }
        B = (lo + hi) / 2
        A = (Y1 - Y0) / log10((1 + B) / B)
        C = Y0 - A * log10(B)
    }

    fun encode(x: Double): Double = (C + A * log10(x.coerceAtLeast(0.0) + B)).coerceIn(0.0, 1.0)
    fun decode(y: Double): Double = (10.0.pow((y - C) / A) - B).coerceAtLeast(0.0)

    /** Linear (grey at [GREY]) to Rec.709: grey lifted to 0.18, a soft shoulder for what's above white. */
    private fun rec709(x: Double): Double {
        val s = x * 0.18 / GREY
        val v = if (s < 0.7) s else 0.7 + 0.3 * tanh((s - 0.7) / 0.3)
        return if (v < 0.018) 4.5 * v else 1.099 * v.pow(0.45) - 0.099
    }

    private fun srgb(x: Double): Double = if (x < 0.0031308) 12.92 * x else 1.055 * x.pow(1 / 2.4) - 0.055

    /** Halfway between a plain (sRGB) curve and the log one: lifted shadows, gentle contrast. */
    private fun flat(x: Double): Double = 0.5 * srgb(x) + 0.5 * encode(x)

    /** The camera's tone curve for a profile, [points] points from 0 to 1 (more of them in the shadows). */
    private fun curve(profile: Int, points: Int): FloatArray {
        val n = points.coerceIn(2, 128)
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            val u = i / (n - 1.0)
            val x = if (i == 0) 0.0 else u * u          // squared spacing: more points near black
            val y = if (profile == LOG) encode(x) else flat(x)
            out[i * 2] = x.toFloat(); out[i * 2 + 1] = y.toFloat()
        }
        return out
    }

    /** Puts the profile on a request (video only). STD leaves the phone's processing alone. */
    fun apply(b: CaptureRequest.Builder, c: Caps, profile: Int) {
        if (profile == STD || profile == HLG) return   // HLG: the camera's own 10-bit curve
        if (c.curveOk) {
            val pts = curve(profile, c.curvePoints)
            b.set(CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE)
            b.set(CaptureRequest.TONEMAP_CURVE, TonemapCurve(pts, pts, pts))
        } else if (c.gammaOk) {
            b.set(CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_GAMMA_VALUE)
            b.set(CaptureRequest.TONEMAP_GAMMA, if (profile == LOG) 3.2f else 2.6f)
        }
        // detail and noise: let the grade (or the editor's own denoise) decide
        if (profile == LOG && c.edgeOff) b.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
        else if (c.edgeFast) b.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_FAST)
        if (c.nrMinimal) b.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL)
        else if (c.nrFast) b.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_FAST)
    }

    /** More bits for log: flat pictures fall apart in grading at phone bitrates. */
    fun bitrateFactor(profile: Int) = when (profile) { LOG, HLG -> 1.5f; FLAT -> 1.25f; else -> 1f }

    /** A 33³ .cube that turns PRO Log into normal-looking Rec.709 (for Resolve, Roll, Premiere …). */
    fun cube(): String = buildString {
        val n = 33
        append("TITLE \"PRO Log to Rec709\"\n# ProCamera log footage -> Rec.709. Apply first, then grade.\nLUT_3D_SIZE $n\n")
        for (bi in 0 until n) for (gi in 0 until n) for (ri in 0 until n) {
            fun ch(i: Int) = rec709(decode(i / (n - 1.0))).coerceIn(0.0, 1.0)
            val r = ch(ri); val g = ch(gi); val b = ch(bi)
            // a touch of saturation back (log footage reads a little pale even after the curve)
            val l = 0.2126 * r + 0.7152 * g + 0.0722 * b
            fun s(v: Double) = (l + (v - l) * 1.08).coerceIn(0.0, 1.0)
            append("%.6f %.6f %.6f\n".format(java.util.Locale.US, s(r), s(g), s(b)))
        }
    }

    /** Saves the LUT next to the videos (Movies/ProCamera), once. */
    fun saveLut(ctx: Context): Uri? {
        val name = "PRO Log to Rec709.cube"
        val prefs = ctx.getSharedPreferences("camera", Context.MODE_PRIVATE)
        // already saved: write it again (the curve may have changed since)
        prefs.getString("lutUri", null)?.let { s ->
            val u = Uri.parse(s)
            try { ctx.contentResolver.openOutputStream(u, "wt")?.use { it.write(cube().toByteArray()); return u } } catch (e: Exception) {}
        }
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/ProCamera")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Files.getContentUri("external"), v) ?: return null
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(cube().toByteArray()) }
        prefs.edit().putString("lutUri", uri.toString()).apply()
        return uri
    }
}
