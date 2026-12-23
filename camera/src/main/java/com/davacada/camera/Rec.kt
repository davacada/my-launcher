package com.davacada.camera

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Size
import android.view.Surface
import java.io.FileDescriptor
import java.nio.ByteBuffer
import kotlin.math.abs

/**
 * Records the camera's video stream (from its persistent input surface) and the [Mic] into one MP4,
 * with Android's encoders and muxer directly. Unlike MediaRecorder this can do 10-bit HLG and use any microphone.
 */
class Rec(
    private val surface: Surface,
    private val size: Size,
    private val fps: Int,
    private val mime: String,
    private val bitrate: Int,
    private val tenBit: Boolean,
    private val rotation: Int,
    private val fd: FileDescriptor,
    private val mic: Mic?,
    private val log: (String) -> Unit,
) {
    companion object {
        fun videoFormat(mime: String, size: Size, fps: Int, bitrate: Int, tenBit: Boolean): MediaFormat =
            MediaFormat.createVideoFormat(mime, size.width, size.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                if (tenBit) {
                    setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10)
                    setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
                    setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_HLG)
                    setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                }
            }

        fun encoderFor(fmt: MediaFormat): MediaCodec {
            val name = try { MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(fmt) } catch (e: Exception) { null }
            return if (name != null) MediaCodec.createByCodecName(name) else MediaCodec.createEncoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        }

        /** Gives a persistent surface the encoder's size and (10-bit) format before the camera session uses it. */
        fun probe(surface: Surface, mime: String, size: Size, fps: Int, bitrate: Int, tenBit: Boolean) {
            val fmt = videoFormat(mime, size, fps, bitrate, tenBit)
            val c = encoderFor(fmt)
            try {
                c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                c.setInputSurface(surface)
            } finally { c.release() }
        }
    }

    private class Sample(val track: Int, val data: ByteBuffer, val info: MediaCodec.BufferInfo)

    private lateinit var venc: MediaCodec
    private var aenc: MediaCodec? = null
    private lateinit var mux: MediaMuxer
    private val lock = Object()
    private var vTrack = -1
    private var aTrack = -1
    private var muxing = false
    private var v0 = -1L            // first video time (µs, camera clock)
    private var offsetUs = 0L       // camera clock minus System.nanoTime clock
    private val last = longArrayOf(-1, -1)
    private val pending = ArrayList<Sample>()
    private var vThread: Thread? = null
    private var aThread: Thread? = null
    @Volatile private var audioEos = false
    private var lastAudioUs = 0L
    @Volatile var videoFrames = 0
        private set
    @Volatile var failed: String? = null
        private set

    fun start() {
        val fmt = videoFormat(mime, size, fps, bitrate, tenBit)
        venc = encoderFor(fmt)
        venc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        venc.setInputSurface(surface)
        mux = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        mux.setOrientationHint(rotation)
        if (mic != null && mic.running) {
            val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, mic.rate, mic.channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, if (mic.channels == 2) 320_000 else 192_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }
            aenc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); start()
            }
        }
        venc.start()
        vThread = Thread({ drain(venc, 0) }, "rec-video").also { it.start() }
        aenc?.let { a ->
            aThread = Thread({ drain(a, 1) }, "rec-audio").also { it.start() }
            mic!!.sink = { pcm, n, ns -> feed(pcm, n, ns) }
        }
        log("recording: ${if (tenBit) "10-bit HLG " else ""}${mime.substringAfter('/')} ${bitrate / 1_000_000} Mb/s" +
            (aenc?.let { ", sound ${mic!!.channels} ch" } ?: ", no sound"))
    }

    private class Pcm(val data: ByteArray, val n: Int, val ns: Long)
    private val queue = java.util.concurrent.LinkedBlockingQueue<Pcm>()
    private var part: Pcm? = null
    private var partOff = 0

    /** From the mic thread: one block of PCM, queued (never dropped) for the audio encoder. */
    private fun feed(pcm: ByteArray, n: Int, startNs: Long) {
        if (!audioEos) queue.offer(Pcm(pcm.copyOf(n), n, startNs))
    }

    /** On the audio thread: moves queued sound into the encoder; at the end, marks the end of the stream. */
    private fun pump(a: MediaCodec) {
        val bytesPerFrame = 2 * mic!!.channels
        while (true) {
            val p = part ?: queue.poll()?.also { part = it; partOff = 0 }
            if (p == null) {
                if (audioEos && !eosQueued) {
                    val i = a.dequeueInputBuffer(0)
                    if (i >= 0) { a.queueInputBuffer(i, 0, 0, lastAudioUs + 1, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eosQueued = true }
                }
                return
            }
            val i = a.dequeueInputBuffer(0)
            if (i < 0) return
            val buf = a.getInputBuffer(i) ?: return
            buf.clear()
            val len = minOf(buf.remaining(), p.n - partOff) / bytesPerFrame * bytesPerFrame
            buf.put(p.data, partOff, len)
            val ns = p.ns + (partOff / bytesPerFrame) * 1_000_000_000L / mic.rate
            lastAudioUs = ns / 1000
            a.queueInputBuffer(i, 0, len, lastAudioUs, 0)
            partOff += len
            if (partOff >= p.n) part = null
        }
    }
    private var eosQueued = false

    private fun drain(codec: MediaCodec, kind: Int) {
        val info = MediaCodec.BufferInfo()
        var deadline = 0L
        try {
            while (true) {
                if (kind == 1) pump(codec)
                val i = codec.dequeueOutputBuffer(info, if (kind == 1) 5_000 else 10_000)
                when {
                    i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> addTrack(kind, codec.outputFormat)
                    i >= 0 -> {
                        val buf = codec.getOutputBuffer(i)
                        if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) write(kind, buf, info)
                        codec.releaseOutputBuffer(i, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                    }
                    else -> {
                        if (stopping) {
                            if (deadline == 0L) deadline = System.currentTimeMillis() + 3000
                            else if (System.currentTimeMillis() > deadline) { log("${if (kind == 0) "video" else "audio"} end not reached"); return }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            failed = e.message ?: "encoder error"
            log("encoder failed: ${e.message}")
        }
    }

    @Volatile private var stopping = false

    private fun addTrack(kind: Int, fmt: MediaFormat) {
        synchronized(lock) {
            if (kind == 0) vTrack = mux.addTrack(fmt) else aTrack = mux.addTrack(fmt)
            if (vTrack >= 0 && (aenc == null || aTrack >= 0)) { mux.start(); muxing = true; flush() }
        }
    }

    private fun write(kind: Int, buf: ByteBuffer, info: MediaCodec.BufferInfo) {
        synchronized(lock) {
            if (kind == 0 && v0 < 0) {
                v0 = info.presentationTimeUs
                // The camera's clock should be System.nanoTime; if it plainly isn't, line the sound up from now.
                val now = System.nanoTime() / 1000
                offsetUs = if (abs(v0 - now) > 5_000_000) v0 - now else 0
                if (offsetUs != 0L) log("camera clock offset ${offsetUs / 1000} ms")
            }
            if (!muxing || v0 < 0) {
                val copy = ByteBuffer.allocateDirect(info.size)
                buf.position(info.offset); buf.limit(info.offset + info.size); copy.put(buf); copy.flip()
                pending.add(Sample(kind, copy, MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }))
                return
            }
            flush()
            writeNow(kind, buf, info)
        }
    }

    private fun flush() {
        if (!muxing || v0 < 0 || pending.isEmpty()) return
        pending.sortedBy { it.info.presentationTimeUs }.forEach { writeNow(it.track, it.data, it.info) }
        pending.clear()
    }

    private fun writeNow(kind: Int, buf: ByteBuffer, info: MediaCodec.BufferInfo) {
        val t = if (kind == 0) info.presentationTimeUs - v0 else info.presentationTimeUs + offsetUs - v0
        if (t < 0 && kind == 1) return            // sound from before the first picture
        var pts = t.coerceAtLeast(0)
        if (pts <= last[kind]) pts = last[kind] + 1
        last[kind] = pts
        val out = MediaCodec.BufferInfo().apply { set(info.offset, info.size, pts, info.flags) }
        mux.writeSampleData(if (kind == 0) vTrack else aTrack, buf, out)
        if (kind == 0) videoFrames++
    }

    /** Ends the take. True when the file is complete and has pictures in it. */
    fun stop(): Boolean {
        stopping = true
        mic?.sink = null
        try { venc.signalEndOfInputStream() } catch (e: Exception) { log("end of video failed: ${e.message}") }
        audioEos = true   // the audio thread sends what's queued, then the end of the stream
        vThread?.join(5000)
        aThread?.join(4000)
        var ok = failed == null && muxing && videoFrames > 0
        synchronized(lock) {
            try { if (muxing) mux.stop() } catch (e: Exception) { ok = false; log("muxer stop failed: ${e.message}") }
            try { mux.release() } catch (e: Exception) { }
        }
        try { venc.stop() } catch (e: Exception) { }
        venc.release()
        aenc?.let { try { it.stop() } catch (e: Exception) { }; it.release() }
        log("recording ended: $videoFrames frames" + (failed?.let { ", error $it" } ?: ""))
        return ok
    }

    /** If start() threw: give everything back. */
    fun release() {
        mic?.sink = null
        try { venc.release() } catch (e: Exception) { }
        try { aenc?.release() } catch (e: Exception) { }
        try { mux.release() } catch (e: Exception) { }
    }
}
