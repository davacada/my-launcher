package com.davacada.roll

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlin.math.abs

/**
 * Stabilise: measures how the picture shakes. The clip is decoded once, a small grey copy of a frame every
 * [step] ms is compared with the one before (block matching), and the shifts add up to the camera's path.
 * The result is x, y per sample in fractions of the picture; [Clip.stabAt] smooths it and moves the frame against it.
 */
object Stab {
    private const val W = 160

    fun analyse(ctx: Context, c: Clip, progress: (Int) -> Unit): Pair<FloatArray, Long>? {
        val span = c.endMs - c.startMs
        val step = if (span > 40_000) 200L else 100L
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, Uri.parse(c.uri), null)
            val ti = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true } ?: return null
            ex.selectTrack(ti)
            val fmt = ex.getTrackFormat(ti)
            val dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            dec.configure(fmt, null, null, 0); dec.start()
            ex.seekTo(c.startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val info = MediaCodec.BufferInfo()
            val path = ArrayList<Float>()
            var prev: FloatArray? = null; var prevH = 0
            var px = 0f; var py = 0f
            var next = c.startMs * 1000
            var inDone = false; var outDone = false; var guard = 0
            while (!outDone && guard++ < 200_000) {
                if (!inDone) {
                    val ii = dec.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val n = ex.readSampleData(dec.getInputBuffer(ii)!!, 0)
                        if (n < 0 || ex.sampleTime > c.endMs * 1000 + 100_000) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { dec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val oi = dec.dequeueOutputBuffer(info, 5000)
                if (oi >= 0) {
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                    val t = info.presentationTimeUs
                    if (t >= next && t <= c.endMs * 1000 + 50_000) {
                        val img = try { dec.getOutputImage(oi) } catch (e: Exception) { null }
                        if (img != null) {
                            val y = img.planes[0]; val iw = img.width; val ih = img.height
                            val h = (W * ih / iw.coerceAtLeast(1)).coerceAtLeast(8)
                            val g = FloatArray(W * h)
                            val buf = y.buffer; val rs = y.rowStride; val ps = y.pixelStride
                            for (yy in 0 until h) { val sy = yy * ih / h; for (xx in 0 until W) { val sx = xx * iw / W; g[yy * W + xx] = (buf.get(sy * rs + sx * ps).toInt() and 255).toFloat() } }
                            img.close()
                            val p0 = prev
                            if (p0 != null && prevH == h) { val (dx, dy) = shift(p0, g, W, h); px += dx / W; py += dy / h }
                            path.add(px); path.add(py)
                            prev = g; prevH = h
                            next += step * 1000
                            progress((((t / 1000 - c.startMs) * 100) / span.coerceAtLeast(1)).toInt().coerceIn(0, 100))
                        }
                    }
                    dec.releaseOutputBuffer(oi, false)
                    if (t > c.endMs * 1000 + 50_000) outDone = true
                }
            }
            dec.stop(); dec.release()
            if (path.size < 4) return null
            // the clip's rotation: the decoder gives the stored (sideways) frame for portrait phone videos
            val rot = try { fmt.getInteger(MediaFormat.KEY_ROTATION) } catch (e: Exception) { 0 }
            val out = path.toFloatArray()
            if (rot == 90 || rot == 270) for (k in 0 until out.size / 2) {
                val x = out[k * 2]; val y = out[k * 2 + 1]
                if (rot == 90) { out[k * 2] = -y; out[k * 2 + 1] = x } else { out[k * 2] = y; out[k * 2 + 1] = -x }
            }
            return out to step
        } catch (e: Exception) { android.util.Log.w("Roll", "stabilise: $e"); return null }
        finally { ex.release() }
    }

    /** How far [b] moved from [a] (pixels), searching ±12 px, on the middle of the picture. */
    private fun shift(a: FloatArray, b: FloatArray, w: Int, h: Int): Pair<Float, Float> {
        val r = 12
        var best = Float.MAX_VALUE; var bx = 0; var by = 0
        val x0 = w / 8 + r; val x1 = w - w / 8 - r; val y0 = h / 8 + r; val y1 = h - h / 8 - r
        if (x1 <= x0 || y1 <= y0) return 0f to 0f
        for (dy in -r..r) for (dx in -r..r) {
            var sad = 0f
            var y = y0
            while (y < y1) { var x = x0; while (x < x1) { sad += abs(b[(y + dy) * w + x + dx] - a[y * w + x]); x += 3 }; y += 3 }
            if (sad < best) { best = sad; bx = dx; by = dy }
        }
        return bx.toFloat() to by.toFloat()
    }
}
