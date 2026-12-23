package com.davacada.camera

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

/**
 * The white-balance slider's scale: 4000K is neutral (the camera's daylight balance). Lower numbers
 * make the picture cooler, higher numbers warmer, like the kelvin dial on a cinema camera.
 */
object WhiteBalance {
    const val MIN = 2500
    const val MAX = 6500
    const val STEP = 50
    const val NEUTRAL = 4000
    private const val DAYLIGHT = 5500.0

    /** Converts the slider value to a real light temperature, keeping equal steps in mireds. */
    fun realKelvin(k: Int): Double = 1e6 / (1e6 / DAYLIGHT + 1e6 / k - 1e6 / NEUTRAL)

    /** Red and blue gain multipliers (relative to daylight) for light of temperature [t]. */
    fun factors(t: Double): Pair<Float, Float> {
        val d = rgb(DAYLIGHT); val w = rgb(t)
        val r = (d[0] / w[0]) / (d[1] / w[1])
        val b = (d[2] / w[2]) / (d[1] / w[1])
        return r.toFloat() to b.toFloat()
    }

    /** Approximate colour of a black body at [t] kelvin (Tanner Helland's fit), 0..255 per channel. */
    private fun rgb(t: Double): DoubleArray {
        val x = t / 100.0
        val r = if (x <= 66) 255.0 else (329.698727446 * (x - 60).pow(-0.1332047592)).coerceIn(1.0, 255.0)
        val g = if (x <= 66) (99.4708025861 * ln(x) - 161.1195681661).coerceIn(1.0, 255.0)
                else (288.1221695283 * (x - 60).pow(-0.0755148492)).coerceIn(1.0, 255.0)
        val b = if (x >= 66) 255.0 else if (x <= 19) 1.0 else (138.5177312231 * ln(x - 10) - 305.0447927307).coerceIn(1.0, 255.0)
        return doubleArrayOf(r, g, b)
    }
}

/**
 * Slow motion: a clip shot at a high frame rate is re-timed so every frame is shown for exactly 1/[playFps]
 * of a second. Spacing the frames perfectly evenly (instead of stretching the camera's slightly uneven
 * timestamps) is what makes playback smooth. Returns the saved clip and the frame rate the camera really shot.
 */
object SlowMo {
    fun save(ctx: Context, src: File, playFps: Int): Pair<Uri, Int>? {
        val ex = MediaExtractor().apply { setDataSource(src.absolutePath) }
        try {
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?: return null
            val fmt = ex.getTrackFormat(track)
            ex.selectTrack(track)

            // pass 1: every frame's presentation time, to put the frames in display order
            val times = ArrayList<Long>()
            while (true) { val t = ex.sampleTime; if (t < 0) break; times.add(t); ex.advance() }
            if (times.size < 2) return null
            val sorted = times.sorted()
            val rank = HashMap<Long, Int>(sorted.size * 2)
            sorted.forEachIndexed { i, t -> rank.putIfAbsent(t, i) }
            val shotFps = ((sorted.size - 1) * 1_000_000.0 / (sorted.last() - sorted.first()).coerceAtLeast(1)).let { Math.round(it).toInt() }
            val step = 1_000_000.0 / playFps

            fmt.setInteger(MediaFormat.KEY_FRAME_RATE, playFps)
            val rotation = try {
                MediaMetadataRetriever().run { setDataSource(src.absolutePath); val r = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION); release(); r?.toIntOrNull() ?: 0 }
            } catch (e: Exception) { 0 }

            val name = "PRO_SLOMO_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ProCamera")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: return null
            try {
                ctx.contentResolver.openFileDescriptor(uri, "rw")!!.use { pfd ->
                    val mux = MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    mux.setOrientationHint(rotation)
                    val out = mux.addTrack(fmt)
                    mux.start()
                    val cap = if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
                    val buf = ByteBuffer.allocateDirect(cap.coerceAtLeast(8 * 1024 * 1024))
                    val info = MediaCodec.BufferInfo()
                    // pass 2: copy the frames untouched, each at its evenly spaced new time
                    ex.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    while (true) {
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) break
                        val i = rank[ex.sampleTime] ?: break
                        val key = (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        info.set(0, n, Math.round(i * step), if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        mux.writeSampleData(out, buf, info)
                        ex.advance()
                    }
                    mux.stop(); mux.release()
                }
                ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                return uri to shotFps
            } catch (e: Exception) {
                ctx.contentResolver.delete(uri, null, null)
                throw e
            }
        } finally { ex.release() }
    }

    /**
     * Slow motion from a faster recording: decodes the clip, keeps every [keep]th frame and encodes those
     * to play at [playFps]. Used for 120 fps on phones whose own 120 doesn't hold its speed but 240 does.
     * Returns the saved clip and the frame rate the camera really shot at.
     */
    fun saveEvery(ctx: Context, src: File, playFps: Int, keep: Int): Pair<Uri, Int>? {
        val ex = MediaExtractor().apply { setDataSource(src.absolutePath) }
        var dec: MediaCodec? = null
        var enc: MediaCodec? = null
        try {
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?: return null
            val fmt = ex.getTrackFormat(track)
            ex.selectTrack(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            val w = fmt.getInteger(MediaFormat.KEY_WIDTH); val h = fmt.getInteger(MediaFormat.KEY_HEIGHT)

            val times = ArrayList<Long>()
            while (true) { val t = ex.sampleTime; if (t < 0) break; times.add(t); ex.advance() }
            if (times.size < 2) return null
            val shotFps = ((times.size - 1) * 1_000_000.0 / (times.max() - times.min()).coerceAtLeast(1)).let { Math.round(it).toInt() }
            ex.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val rotation = try {
                MediaMetadataRetriever().run { setDataSource(src.absolutePath); val r = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION); release(); r?.toIntOrNull() ?: 0 }
            } catch (e: Exception) { 0 }

            val ef = Rec.videoFormat(mime, android.util.Size(w, h), playFps, (w.toLong() * h * 12).toInt().coerceIn(12_000_000, 60_000_000), false)
            enc = Rec.encoderFor(ef)
            enc.configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val input = enc.createInputSurface()
            enc.start()
            dec = MediaCodec.createDecoderByType(mime)
            dec.configure(fmt, input, null, 0)
            dec.start()

            val name = "PRO_SLOMO_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ProCamera")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: return null
            try {
                ctx.contentResolver.openFileDescriptor(uri, "rw")!!.use { pfd ->
                    val mux = MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    mux.setOrientationHint(rotation)
                    var out = -1
                    var inDone = false; var decDone = false; var encDone = false
                    var shown = 0; var kept = 0
                    val stepNs = 1_000_000_000L / playFps
                    val base = 1_000_000_000L
                    val info = MediaCodec.BufferInfo()
                    var idle = 0
                    while (!encDone) {
                        var busy = false
                        if (!inDone) {
                            val i = dec.dequeueInputBuffer(0)
                            if (i >= 0) {
                                val n = ex.readSampleData(dec.getInputBuffer(i)!!, 0)
                                if (n < 0) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                                else { dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                                busy = true
                            }
                        }
                        if (!decDone) {
                            val o = dec.dequeueOutputBuffer(info, 2_000)
                            if (o >= 0) {
                                val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                                if (info.size > 0 && shown % keep == 0) { dec.releaseOutputBuffer(o, base + kept * stepNs); kept++ }
                                else dec.releaseOutputBuffer(o, false)
                                if (info.size > 0) shown++
                                if (eos) { decDone = true; enc.signalEndOfInputStream() }
                                busy = true
                            }
                        }
                        val e = enc.dequeueOutputBuffer(info, 2_000)
                        if (e == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { out = mux.addTrack(enc.outputFormat); mux.start(); busy = true }
                        else if (e >= 0) {
                            val b = enc.getOutputBuffer(e)
                            if (b != null && out >= 0 && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                info.presentationTimeUs = (info.presentationTimeUs - base / 1000).coerceAtLeast(0)
                                mux.writeSampleData(out, b, info)
                            }
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encDone = true
                            enc.releaseOutputBuffer(e, false)
                            busy = true
                        }
                        idle = if (busy) 0 else idle + 1
                        if (idle > 1500) throw IllegalStateException("slow-motion conversion stalled")
                    }
                    mux.stop(); mux.release()
                }
                ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                return uri to shotFps
            } catch (e: Exception) {
                ctx.contentResolver.delete(uri, null, null)
                throw e
            }
        } finally {
            try { dec?.stop() } catch (e: Exception) { }; dec?.release()
            try { enc?.stop() } catch (e: Exception) { }; enc?.release()
            ex.release()
        }
    }
}
