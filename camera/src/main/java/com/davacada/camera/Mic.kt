package com.davacada.camera

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The microphone, running whenever the camera is in video mode so the meters work before recording.
 * Picks the input (phone, USB-C, wired, Bluetooth), applies manual gain, lets you listen on headphones,
 * and hands every block of sound, with its time, to the recorder while a take is running.
 */
class Mic(private val ctx: Context) {
    val rate = 48_000
    var channels = 2
        private set

    /** Manual gain in dB (used when [auto] is off). */
    @Volatile var gainDb = 0f
    /** The phone's own level control and processing (CAMCORDER); off = clean signal and [gainDb]. */
    @Volatile var auto = true
    /** Chosen input device id, or 0 for the phone's default. */
    var deviceId = 0
    /** Listen on headphones. */
    @Volatile var monitor = false

    /** While recording: receives PCM (16-bit little endian), byte count and the block's start time (System.nanoTime clock). */
    @Volatile var sink: ((ByteArray, Int, Long) -> Unit)? = null

    /** Peak levels 0..1 (left, right), decaying. */
    @Volatile var peakL = 0f
    @Volatile var peakR = 0f
    /** Set when the signal hit full scale in the last second or so. */
    @Volatile var clipped = 0L

    val running get() = thread != null
    var lastError: String? = null
        private set

    private val am = ctx.getSystemService(AudioManager::class.java)
    private var rec: AudioRecord? = null
    private var track: AudioTrack? = null
    @Volatile private var thread: Thread? = null
    private var scoOn = false

    class Input(val id: Int, val label: String, val type: Int)

    /** Inputs worth offering, the phone's own first. */
    fun inputs(): List<Input> {
        val out = ArrayList<Input>()
        out.add(Input(0, "PHONE", AudioDeviceInfo.TYPE_BUILTIN_MIC))
        am.getDevices(AudioManager.GET_DEVICES_INPUTS).forEach { d ->
            val label = when (d.type) {
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB"
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> "WIRED"
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "BT"
                else -> if (Build.VERSION.SDK_INT >= 31 && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET) "BT" else null
            } ?: return@forEach
            if (out.none { it.label == label }) out.add(Input(d.id, label, d.type))
        }
        return out
    }

    /** True when sound would go to headphones rather than the loudspeaker (so listening can't feed back). */
    fun headphones(): Boolean = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (thread != null) return true
        val dev = if (deviceId == 0) null else am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == deviceId }
        if (deviceId != 0 && dev == null) deviceId = 0
        val bt = dev?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        if (bt) startSco()
        val source = when {
            auto && !bt -> MediaRecorder.AudioSource.CAMCORDER
            am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true" && !bt -> MediaRecorder.AudioSource.UNPROCESSED
            else -> MediaRecorder.AudioSource.MIC
        }
        // Stereo when the input has it, otherwise mono.
        val wantCh = if (bt || (dev != null && (dev.channelCounts.isNotEmpty() && dev.channelCounts.max() < 2))) 1 else 2
        var r: AudioRecord? = null
        for (ch in listOf(wantCh, 1).distinct()) {
            val mask = if (ch == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
            val min = AudioRecord.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) continue
            try {
                val a = AudioRecord(source, rate, mask, AudioFormat.ENCODING_PCM_16BIT, (min * 4).coerceAtLeast(rate / 5 * ch * 2))
                if (a.state == AudioRecord.STATE_INITIALIZED) { r = a; channels = ch; break }
                a.release()
            } catch (e: Exception) { lastError = e.message }
        }
        if (r == null) { lastError = "The microphone couldn't start."; stopSco(); return false }
        dev?.let { r.preferredDevice = it }
        try { r.startRecording() } catch (e: Exception) { r.release(); lastError = e.message; stopSco(); return false }
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); lastError = "The microphone is busy (another app may be using it)."; stopSco(); return false }
        rec = r
        lastError = null
        val t = Thread({ loop(r) }, "mic")
        thread = t
        t.start()
        return true
    }

    fun stop() {
        val t = thread ?: return
        thread = null
        try { t.join(500) } catch (e: Exception) { }
        try { rec?.stop() } catch (e: Exception) { }
        rec?.release(); rec = null
        stopTrack()
        stopSco()
        peakL = 0f; peakR = 0f
    }

    /** Applies a new input or processing choice. */
    fun restart() { if (running) { stop(); start() } }

    private fun startSco() {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }?.let { am.setCommunicationDevice(it) }
            } else @Suppress("DEPRECATION") { am.startBluetoothSco(); am.isBluetoothScoOn = true }
            scoOn = true
        } catch (e: Exception) { }
    }

    private fun stopSco() {
        if (!scoOn) return
        scoOn = false
        try {
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
            else @Suppress("DEPRECATION") { am.isBluetoothScoOn = false; am.stopBluetoothSco() }
        } catch (e: Exception) { }
    }

    private fun startTrack() {
        if (track != null) return
        try {
            val mask = if (channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
            val min = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(min * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build().also { it.play() }
        } catch (e: Exception) { track = null; Log.d("ProCamera", "monitor failed: ${e.message}") }
    }

    private fun stopTrack() {
        try { track?.stop() } catch (e: Exception) { }
        track?.release(); track = null
    }

    private fun loop(r: AudioRecord) {
        val frames = 960  // 20 ms
        val buf = ByteArray(frames * channels * 2)
        val ts = AudioTimestamp()
        var read = 0L      // frames read so far
        var lastHp = 0L
        var hp = headphones()
        while (thread === Thread.currentThread()) {
            val n = try { r.read(buf, 0, buf.size) } catch (e: Exception) { -1 }
            if (n <= 0) { if (n < 0) { lastError = "The microphone stopped."; break } else continue }
            val got = n / (2 * channels)
            // When the first frame of this block was heard, on the System.nanoTime clock.
            val startNs = if (r.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS)
                ts.nanoTime + (read - ts.framePosition) * 1_000_000_000L / rate
            else System.nanoTime() - (got.toLong() * 1_000_000_000L / rate) - 20_000_000L
            read += got

            // gain and peaks
            val g = if (auto) 1f else 10f.pow(gainDb / 20f)
            var pl = 0; var pr = 0
            var i = 0
            while (i + 1 < n) {
                var v = (buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)
                if (g != 1f) {
                    v = (v * g).roundToInt().coerceIn(-32768, 32767)
                    buf[i] = v.toByte(); buf[i + 1] = (v shr 8).toByte()
                }
                val a = abs(v)
                if (channels == 2 && (i / 2) % 2 == 1) { if (a > pr) pr = a } else { if (a > pl) pl = a }
                i += 2
            }
            if (channels == 1) pr = pl
            if (pl >= 32700 || pr >= 32700) clipped = System.currentTimeMillis()
            peakL = maxOf(pl / 32767f, peakL * 0.85f)
            peakR = maxOf(pr / 32767f, peakR * 0.85f)

            sink?.let { s -> try { s(buf, n, startNs) } catch (e: Exception) { } }

            // listening: only on headphones, never the loudspeaker
            val now = System.currentTimeMillis()
            if (now - lastHp > 1000) { lastHp = now; hp = headphones() }
            if (monitor && hp) {
                startTrack()
                track?.write(buf, 0, n, AudioTrack.WRITE_NON_BLOCKING)
            } else if (track != null) stopTrack()
        }
    }
}
