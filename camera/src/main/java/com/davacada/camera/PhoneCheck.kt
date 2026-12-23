package com.davacada.camera

import android.content.Context
import android.content.SharedPreferences
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.util.Size
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Results of "Check this phone": every lens / resolution / frame rate was recorded for two seconds
 * and the file was checked. A combination that failed is hidden from the menus from then on.
 */
object PhoneCheck {
    private var prefs: SharedPreferences? = null

    fun init(ctx: Context) {
        if (prefs == null) prefs = ctx.getSharedPreferences("phonecheck", Context.MODE_PRIVATE)
    }

    private fun key(id: String, s: Size, fps: Int) = "$id:${s.width}x${s.height}:$fps"

    /** true = recorded fine, false = failed, null = not checked yet. */
    fun result(id: String, s: Size, fps: Int): Boolean? {
        if (id.isEmpty()) return null
        val v = prefs?.getString(key(id, s, fps), null) ?: return null
        return v.startsWith("ok")
    }

    /** What the check found, e.g. "25 fps" or "got 30 fps". */
    fun note(id: String, s: Size, fps: Int): String =
        prefs?.getString(key(id, s, fps), null)?.substringAfter('|') ?: ""

    fun save(id: String, s: Size, fps: Int, ok: Boolean, note: String) {
        prefs?.edit()?.putString(key(id, s, fps), (if (ok) "ok|" else "no|") + note)
            ?.putLong("when", System.currentTimeMillis())?.apply()
    }

    fun clear() { prefs?.edit()?.clear()?.apply() }
    fun lastRun(): Long = prefs?.getLong("when", 0L) ?: 0L
    fun count(): Int = prefs?.all?.keys?.count { it.count { c -> c == ':' } == 2 } ?: 0

    class Verdict(val ok: Boolean, val note: String)

    /** Opens a test clip and checks it is long enough, plays, and runs at the frame rate asked for. */
    fun analyse(f: File, fps: Int): Verdict {
        if (!f.exists() || f.length() < 1000) return Verdict(false, "no file")
        val ex = MediaExtractor()
        try {
            ex.setDataSource(f.absolutePath)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: return Verdict(false, "no picture in the file")
            ex.selectTrack(track)
            var n = 0
            var lo = Long.MAX_VALUE
            var hi = Long.MIN_VALUE
            while (true) {
                val t = ex.sampleTime
                if (t < 0) break
                n++; if (t < lo) lo = t; if (t > hi) hi = t
                ex.advance()
            }
            if (n < 2) return Verdict(false, "empty clip")
            val span = (hi - lo).coerceAtLeast(1)
            val secs = span / 1e6
            if (secs < 1.0) return Verdict(false, "only ${"%.1f".format(secs)} s recorded")
            val got = (n - 1) * 1_000_000.0 / span
            val plays = try {
                val r = MediaMetadataRetriever()
                r.setDataSource(f.absolutePath)
                val b = r.getScaledFrameAtTime(lo + span / 2, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 90)
                r.release()
                b != null
            } catch (e: Exception) { false }
            if (!plays) return Verdict(false, "file doesn't play")
            val g = got.roundToInt()
            if (abs(got - fps) > fps * 0.1) return Verdict(false, "got $g fps")
            return Verdict(true, "$g fps")
        } catch (e: Exception) {
            return Verdict(false, "unreadable file")
        } finally {
            ex.release()
        }
    }
}
