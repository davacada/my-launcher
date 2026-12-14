package com.davacada.roll

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Sound effects for one sound (a music or voice item, or the clips' own sound):
 * speech isolation, silence (a noise gate), a 10-band graphic EQ, compressor, reverb, balance, gain and a limiter.
 * Everything at 0 / off leaves the sound untouched.
 */
class SoundFx {
    var speech = 0f        // 0..1  isolate the voice: cut steady background noise, rumble and hiss
    var gate = 0f          // 0..1  silence: anything quieter than the threshold goes quiet
    val eq = FloatArray(10) // dB, -12..12 at 31 Hz … 16 kHz
    var comp = 0f          // 0..1  compressor amount (threshold and ratio together, with make-up gain)
    var reverb = 0f        // 0..1  wet amount
    var room = 0.55f       // 0..1  room size
    var balance = 0f       // -1 left … 1 right
    var gain = 0f          // dB, -12..12
    var limiter = false    // stops peaks at -1 dBFS

    val on get() = speech > 0f || gate > 0f || eq.any { it != 0f } || comp > 0f || reverb > 0f || balance != 0f || gain != 0f || limiter

    fun json(): JSONObject = JSONObject().put("sp", speech.toDouble()).put("ga", gate.toDouble()).put("eq", JSONArray().apply { eq.forEach { put(it.toDouble()) } })
        .put("co", comp.toDouble()).put("rv", reverb.toDouble()).put("rm", room.toDouble()).put("ba", balance.toDouble()).put("gn", gain.toDouble()).put("li", limiter)
    fun copyFrom(f: SoundFx) { speech = f.speech; gate = f.gate; f.eq.copyInto(eq); comp = f.comp; reverb = f.reverb; room = f.room; balance = f.balance; gain = f.gain; limiter = f.limiter }
    fun reset() = copyFrom(SoundFx())
    fun key() = json().toString()

    companion object {
        val BANDS = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
        val BAND_NAMES = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
        fun from(o: JSONObject?): SoundFx = SoundFx().apply {
            if (o == null) return@apply
            speech = o.optDouble("sp", 0.0).toFloat(); gate = o.optDouble("ga", 0.0).toFloat()
            o.optJSONArray("eq")?.let { a -> for (i in 0 until min(10, a.length())) eq[i] = a.optDouble(i).toFloat() }
            comp = o.optDouble("co", 0.0).toFloat(); reverb = o.optDouble("rv", 0.0).toFloat(); room = o.optDouble("rm", 0.55).toFloat()
            balance = o.optDouble("ba", 0.0).toFloat(); gain = o.optDouble("gn", 0.0).toFloat(); limiter = o.optBoolean("li")
        }

        /** Starting points: name → settings. */
        val PRESETS: List<Pair<String, (SoundFx) -> Unit>> = listOf(
            "Clean voice" to { f -> f.reset(); f.speech = 0.55f; f.gate = 0.25f; f.eq.apply { this[0] = -6f; this[1] = -4f; this[3] = -1.5f; this[6] = 2f; this[7] = 3f; this[8] = 1.5f }; f.comp = 0.45f; f.limiter = true },
            "Podcast" to { f -> f.reset(); f.speech = 0.35f; f.gate = 0.2f; f.eq.apply { this[0] = -6f; this[2] = 2f; this[3] = 1f; this[5] = -1f; this[7] = 2.5f }; f.comp = 0.7f; f.gain = 2f; f.limiter = true },
            "Interview outdoors" to { f -> f.reset(); f.speech = 0.85f; f.gate = 0.35f; f.eq.apply { this[0] = -12f; this[1] = -9f; this[2] = -3f; this[7] = 2f; this[9] = -3f }; f.comp = 0.5f; f.limiter = true },
            "Warm music" to { f -> f.reset(); f.eq.apply { this[1] = 2.5f; this[2] = 1.5f; this[6] = -1f; this[9] = 1.5f }; f.comp = 0.25f; f.limiter = true },
            "Bright music" to { f -> f.reset(); f.eq.apply { this[0] = -1f; this[3] = -1.5f; this[7] = 2f; this[8] = 3f; this[9] = 3f }; f.comp = 0.2f; f.limiter = true },
            "Radio" to { f -> f.reset(); f.eq.apply { this[0] = -12f; this[1] = -12f; this[2] = -8f; this[5] = 4f; this[6] = 5f; this[8] = -10f; this[9] = -12f }; f.comp = 0.8f; f.limiter = true },
            "Hall" to { f -> f.reset(); f.reverb = 0.45f; f.room = 0.8f },
            "Small room" to { f -> f.reset(); f.reverb = 0.25f; f.room = 0.3f },
        )
    }
}

/** Runs a [SoundFx] over interleaved stereo float samples, block by block (keeps its state between blocks). */
class FxChain(private val fx: SoundFx, private val rate: Int) {
    // ---- speech isolation: an STFT with a noise floor that follows the quietest level in each band
    private val n = 1024; private val hop = 256
    private val win = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / n)).toFloat() }
    private val inL = FloatArray(n); private val inR = FloatArray(n)
    private val outL = FloatArray(n); private val outR = FloatArray(n)
    private var fill = 0
    private val noise = FloatArray(n / 2 + 1) { -1f }
    private val gPrev = FloatArray(n / 2 + 1) { 1f }
    private val reL = FloatArray(n); private val imL = FloatArray(n); private val reR = FloatArray(n); private val imR = FloatArray(n)
    private val qL = ArrayDeque<Float>(); private val qR = ArrayDeque<Float>()
    val latency get() = if (fx.speech > 0f) n - 1 else 0

    // ---- EQ
    private val eqL = ArrayList<Biquad>(); private val eqR = ArrayList<Biquad>()
    // ---- gate / compressor / limiter state
    private var gEnv = 0f; private var gGain = 1f; private var gHold = 0
    private var cEnv = 0f
    private var lGain = 1f
    private val limD = (rate * 0.005f).toInt()
    private val limL = FloatArray(limD); private val limR = FloatArray(limD); private var limI = 0
    // ---- reverb (Freeverb)
    private val rvL = Freeverb(rate, 0); private val rvR = Freeverb(rate, 23)

    init {
        for (i in 0 until 10) if (fx.eq[i] != 0f) {
            val f = SoundFx.BANDS[i].coerceAtMost(rate * 0.45f)
            val type = when (i) { 0 -> 1; 9 -> 2; else -> 0 }
            eqL.add(Biquad.make(type, f, fx.eq[i], 1.1f, rate)); eqR.add(Biquad.make(type, f, fx.eq[i], 1.1f, rate))
        }
        rvL.room(fx.room); rvR.room(fx.room)
    }

    fun process(buf: FloatArray, frames: Int) {
        if (fx.speech > 0f) speech(buf, frames)
        val gateOn = fx.gate > 0f
        val gThr = db(-68f + fx.gate * 42f)
        val gAtt = coef(0.002f); val gRel = coef(0.12f); val holdN = (rate * 0.08f).toInt(); val gOpen = coef(0.004f); val gClose = coef(0.09f)
        val compOn = fx.comp > 0f
        val thr = -8f - fx.comp * 22f; val ratio = 1.4f + fx.comp * 4.6f
        val makeup = -thr * (1f - 1f / ratio) * 0.45f
        val cAtt = coef(0.008f); val cRel = coef(0.16f)
        val wet = fx.reverb * 0.5f; val dry = 1f - fx.reverb * 0.35f
        val pan = (fx.balance.coerceIn(-1f, 1f) + 1f) * (PI.toFloat() / 4f)
        val panL = cos(pan) * 1.41421f; val panR = sin(pan) * 1.41421f
        val gain = db(fx.gain)
        val ceil = db(-1f); val lRel = coef(0.08f)
        for (k in 0 until frames) {
            var l = buf[k * 2]; var r = buf[k * 2 + 1]
            // silence: a gate with hold
            if (gateOn) {
                val a = max(abs(l), abs(r))
                gEnv = if (a > gEnv) a + (gEnv - a) * gAtt else a + (gEnv - a) * gRel
                if (gEnv > gThr) gHold = holdN else if (gHold > 0) gHold--
                val target = if (gHold > 0) 1f else 0.001f
                gGain = if (target > gGain) target + (gGain - target) * gOpen else target + (gGain - target) * gClose
                l *= gGain; r *= gGain
            }
            for (i in eqL.indices) { l = eqL[i].run(l); r = eqR[i].run(r) }
            if (compOn) {
                val a = max(abs(l), abs(r))
                cEnv = if (a > cEnv) a + (cEnv - a) * cAtt else a + (cEnv - a) * cRel
                val lvl = 20f * log10(cEnv + 1e-9f)
                val over = lvl - thr
                val red = when { over <= -3f -> 0f; over >= 3f -> over * (1f - 1f / ratio); else -> (1f - 1f / ratio) * (over + 3f) * (over + 3f) / 12f }
                val g = db(makeup - red); l *= g; r *= g
            }
            if (wet > 0f) { val m = (l + r) * 0.5f; val wl = rvL.run(m); val wr = rvR.run(m); l = l * dry + wl * wet; r = r * dry + wr * wet }
            if (fx.balance != 0f) { l *= panL; r *= panR }
            l *= gain; r *= gain
            if (fx.limiter) {
                val a = max(abs(l), abs(r))
                val need = if (a > ceil) ceil / a else 1f
                lGain = if (need < lGain) need else need + (lGain - need) * lRel
                val dl = limL[limI]; val dr = limR[limI]; limL[limI] = l; limR[limI] = r; limI = (limI + 1) % limD
                l = (dl * lGain).coerceIn(-ceil, ceil); r = (dr * lGain).coerceIn(-ceil, ceil)
            }
            buf[k * 2] = l; buf[k * 2 + 1] = r
        }
    }

    private fun speech(buf: FloatArray, frames: Int) {
        val s = fx.speech
        val over = 1.2f + s * 2.3f; val floor = 1f - 0.92f * s
        val bin = rate.toFloat() / n
        for (k in 0 until frames) {
            inL[fill] = buf[k * 2]; inR[fill] = buf[k * 2 + 1]; fill++
            if (fill == n) {
                for (i in 0 until n) { reL[i] = inL[i] * win[i]; imL[i] = 0f; reR[i] = inR[i] * win[i]; imR[i] = 0f }
                fft(reL, imL, false); fft(reR, imR, false)
                for (b in 0..n / 2) {
                    val m = sqrt((reL[b] + reR[b]).let { it * it } + (imL[b] + imR[b]).let { it * it }) * 0.5f
                    noise[b] = if (noise[b] < 0f) m else if (m < noise[b]) noise[b] + (m - noise[b]) * 0.3f else noise[b] * 1.004f
                    val f = b * bin
                    // the voice lives between ~90 Hz and ~9 kHz
                    val band = when { f < 70f -> 0f; f < 110f -> (f - 70f) / 40f; f > 11000f -> 0.15f; f > 8000f -> 1f - (f - 8000f) / 3000f * 0.85f; else -> 1f }
                    var g = if (m > 1e-9f) (1f - over * noise[b] / m).coerceIn(0f, 1f) else 0f
                    g = max(g, floor) * (1f - s + s * band)
                    g = if (g > gPrev[b]) g else g + (gPrev[b] - g) * 0.6f   // let it fade, don't chatter
                    gPrev[b] = g
                    reL[b] *= g; imL[b] *= g; reR[b] *= g; imR[b] *= g
                    if (b in 1 until n / 2) { reL[n - b] = reL[b]; imL[n - b] = -imL[b]; reR[n - b] = reR[b]; imR[n - b] = -imR[b] }
                }
                fft(reL, imL, true); fft(reR, imR, true)
                for (i in 0 until n) { outL[i] += reL[i] * win[i] * (2f / 3f); outR[i] += reR[i] * win[i] * (2f / 3f) }
                for (i in 0 until hop) { qL.addLast(outL[i]); qR.addLast(outR[i]) }
                System.arraycopy(outL, hop, outL, 0, n - hop); java.util.Arrays.fill(outL, n - hop, n, 0f)
                System.arraycopy(outR, hop, outR, 0, n - hop); java.util.Arrays.fill(outR, n - hop, n, 0f)
                System.arraycopy(inL, hop, inL, 0, n - hop); System.arraycopy(inR, hop, inR, 0, n - hop)
                fill = n - hop
            }
            buf[k * 2] = if (qL.isEmpty()) 0f else qL.removeFirst(); buf[k * 2 + 1] = if (qR.isEmpty()) 0f else qR.removeFirst()
        }
    }

    private fun coef(sec: Float) = exp(-1f / (rate * sec))
    private fun db(v: Float) = 10f.pow(v / 20f)
    private fun log10(v: Float) = (ln(v.toDouble()) / ln(10.0)).toFloat()

    companion object {
        /** Runs [fx] over a whole stereo buffer (offline), lining the result up again when isolation adds delay. */
        fun applyAll(pcm: FloatArray, fx: SoundFx, rate: Int): FloatArray {
            if (!fx.on) return pcm
            val ch = FxChain(fx, rate)
            val lat = ch.latency
            val frames = pcm.size / 2
            val buf = FloatArray((frames + lat) * 2); System.arraycopy(pcm, 0, buf, 0, pcm.size)
            var k = 0; val block = 4096
            while (k < frames + lat) { val m = min(block, frames + lat - k); val tmp = buf.copyOfRange(k * 2, (k + m) * 2); ch.process(tmp, m); System.arraycopy(tmp, 0, buf, k * 2, m * 2); k += m }
            return buf.copyOfRange(lat * 2, lat * 2 + pcm.size)
        }

        /** In-place radix-2 FFT. */
        fun fft(re: FloatArray, im: FloatArray, inverse: Boolean) {
            val n = re.size
            var j = 0
            for (i in 1 until n) { var bit = n shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit
                if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t } }
            var len = 2
            while (len <= n) {
                val ang = 2 * PI / len * (if (inverse) 1 else -1)
                val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
                var i = 0
                while (i < n) {
                    var cr = 1f; var ci = 0f
                    for (k in 0 until len / 2) {
                        val ar = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci; val ai = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                        re[i + k + len / 2] = re[i + k] - ar; im[i + k + len / 2] = im[i + k] - ai
                        re[i + k] += ar; im[i + k] += ai
                        val t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t
                    }
                    i += len
                }
                len = len shl 1
            }
            if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
        }
    }
}

/** One filter: peaking (0), low shelf (1) or high shelf (2), from the RBJ cookbook. */
class Biquad(private val b0: Float, private val b1: Float, private val b2: Float, private val a1: Float, private val a2: Float) {
    private var x1 = 0f; private var x2 = 0f; private var y1 = 0f; private var y2 = 0f
    fun run(x: Float): Float { val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2; x2 = x1; x1 = x; y2 = y1; y1 = y; return y }
    companion object {
        fun make(type: Int, f: Float, gainDb: Float, q: Float, rate: Int): Biquad {
            val a = 10.0.pow(gainDb / 40.0); val w = 2 * PI * f / rate; val cw = cos(w); val sw = sin(w)
            val alpha = sw / (2 * q)
            val (b0, b1, b2, a0, a1, a2) = when (type) {
                1 -> { val s = 2 * sqrt(a) * alpha; listOf(a * ((a + 1) - (a - 1) * cw + s), 2 * a * ((a - 1) - (a + 1) * cw), a * ((a + 1) - (a - 1) * cw - s), (a + 1) + (a - 1) * cw + s, -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - s) }
                2 -> { val s = 2 * sqrt(a) * alpha; listOf(a * ((a + 1) + (a - 1) * cw + s), -2 * a * ((a - 1) + (a + 1) * cw), a * ((a + 1) + (a - 1) * cw - s), (a + 1) - (a - 1) * cw + s, 2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - s) }
                else -> listOf(1 + alpha * a, -2 * cw, 1 - alpha * a, 1 + alpha / a, -2 * cw, 1 - alpha / a)
            }
            return Biquad((b0 / a0).toFloat(), (b1 / a0).toFloat(), (b2 / a0).toFloat(), (a1 / a0).toFloat(), (a2 / a0).toFloat())
        }
        private operator fun <T> List<T>.component6() = this[5]
        fun highPass(f: Float, rate: Int): Biquad {
            val w = 2 * PI * f / rate; val cw = cos(w); val alpha = sin(w) / (2 * 0.5)
            val a0 = 1 + alpha
            return Biquad(((1 + cw) / 2 / a0).toFloat(), (-(1 + cw) / a0).toFloat(), ((1 + cw) / 2 / a0).toFloat(), (-2 * cw / a0).toFloat(), ((1 - alpha) / a0).toFloat())
        }
    }
}

/** A mono Freeverb (8 combs + 4 all-passes); [spread] offsets the right channel's delays. */
class Freeverb(rate: Int, spread: Int) {
    private val sc = rate / 44100f
    private val combs = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617).map { Comb(((it + spread) * sc).toInt()) }
    private val alls = intArrayOf(556, 441, 341, 225).map { All(((it + spread) * sc).toInt()) }
    fun room(r: Float) { val fb = 0.7f + r.coerceIn(0f, 1f) * 0.28f; combs.forEach { it.fb = fb; it.damp = 0.2f + (1f - r) * 0.3f } }
    fun run(x: Float): Float { val inp = x * 0.03f; var o = 0f; for (c in combs) o += c.run(inp); for (a in alls) o = a.run(o); return o }
    private class Comb(size: Int) {
        val buf = FloatArray(max(1, size)); var i = 0; var store = 0f; var fb = 0.84f; var damp = 0.2f
        fun run(x: Float): Float { val y = buf[i]; store = y * (1 - damp) + store * damp; buf[i] = x + store * fb; i = (i + 1) % buf.size; return y }
    }
    private class All(size: Int) {
        val buf = FloatArray(max(1, size)); var i = 0
        fun run(x: Float): Float { val b = buf[i]; val y = -x + b; buf[i] = x + b * 0.5f; i = (i + 1) % buf.size; return y }
    }
}

/** Plays the clips' sound through their effects in the editor (16-bit PCM, mono or stereo). */
@UnstableApi
class FxProcessor : BaseAudioProcessor() {
    @Volatile var fx: SoundFx? = null
    private var chain: FxChain? = null; private var key = ""
    private var tmp = FloatArray(0)

    override fun onConfigure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (f.encoding != C.ENCODING_PCM_16BIT || f.channelCount > 2) throw AudioProcessor.UnhandledAudioFormatException(f)
        return f
    }

    private var bytes = ByteArray(0)
    override fun queueInput(input: ByteBuffer) {
        // read everything first: the buffer we write into can be the very one we were given
        val size = input.remaining()
        if (bytes.size < size) bytes = ByteArray(size)
        input.get(bytes, 0, size)
        val f = fx
        if (f == null || !f.on) { chain = null; val out = replaceOutputBuffer(size); out.put(bytes, 0, size); out.flip(); return }
        val k = f.key() + inputAudioFormat.sampleRate
        if (k != key || chain == null) { key = k; chain = FxChain(SoundFx().apply { copyFrom(f) }, inputAudioFormat.sampleRate) }
        val ch = inputAudioFormat.channelCount
        val frames = size / 2 / ch
        if (tmp.size < frames * 2) tmp = FloatArray(frames * 2)
        val sb = ByteBuffer.wrap(bytes, 0, frames * 2 * ch).order(ByteOrder.nativeOrder()).asShortBuffer()
        for (i in 0 until frames) { val l = sb.get() / 32768f; val r = if (ch == 2) sb.get() / 32768f else l; tmp[i * 2] = l; tmp[i * 2 + 1] = r }
        chain!!.process(tmp, frames)
        val out = replaceOutputBuffer(frames * 2 * ch).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            if (ch == 2) { out.putShort(s16(tmp[i * 2])); out.putShort(s16(tmp[i * 2 + 1])) } else out.putShort(s16((tmp[i * 2] + tmp[i * 2 + 1]) * 0.5f))
        }
        out.flip()
    }
    private fun s16(v: Float) = (v * 32767f).toInt().coerceIn(-32768, 32767).toShort()
    override fun onFlush() { chain = null }
}

/** A graphic EQ: ten bands, drag each up or down (±12 dB); a smooth curve through them. */
class EqView(ctx: android.content.Context, private val eq: FloatArray, private val onMove: () -> Unit) : android.view.View(ctx) {
    private val d = resources.displayMetrics.density
    private val grid = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x1FFFFFFF; strokeWidth = d }
    private val zero = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF; strokeWidth = d }
    private val curve = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = com.davacada.roll.C.AMBER; strokeWidth = 2.2f * d; style = android.graphics.Paint.Style.STROKE }
    private val area = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Themes.alpha(com.davacada.roll.C.AMBER, 0.15f) }
    private val knob = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = com.davacada.roll.C.TEXT }
    private val lab = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = com.davacada.roll.C.SUB; textSize = 10.5f * d; textAlign = android.graphics.Paint.Align.CENTER; typeface = android.graphics.Typeface.MONOSPACE }
    private val num = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = com.davacada.roll.C.AMBER; textSize = 10.5f * d; textAlign = android.graphics.Paint.Align.CENTER; typeface = android.graphics.Typeface.MONOSPACE }
    private var drag = -1
    private val top get() = 18f * d
    private val bot get() = height - 22f * d
    private fun x(i: Int) = paddingLeft + 14f * d + i * (width - paddingLeft - paddingRight - 28f * d) / 9f
    private fun y(db: Float) = top + (bot - top) * (0.5f - db / 24f)

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (190 * d).toInt())

    override fun onDraw(c: android.graphics.Canvas) {
        for (db in listOf(-12f, -6f, 6f, 12f)) c.drawLine(x(0), y(db), x(9), y(db), grid)
        c.drawLine(x(0), y(0f), x(9), y(0f), zero)
        for (i in 0 until 10) c.drawLine(x(i), top, x(i), bot, grid)
        val path = android.graphics.Path(); path.moveTo(x(0), y(eq[0]))
        for (i in 1 until 10) { val mx = (x(i - 1) + x(i)) / 2; path.cubicTo(mx, y(eq[i - 1]), mx, y(eq[i]), x(i), y(eq[i])) }
        val fillPath = android.graphics.Path(path).apply { lineTo(x(9), y(0f)); lineTo(x(0), y(0f)); close() }
        c.drawPath(fillPath, area); c.drawPath(path, curve)
        for (i in 0 until 10) {
            c.drawCircle(x(i), y(eq[i]), (if (i == drag) 9f else 6.5f) * d, knob)
            c.drawText(SoundFx.BAND_NAMES[i], x(i), height - 6f * d, lab)
            if (eq[i] != 0f || i == drag) c.drawText("%+.0f".format(eq[i]), x(i), top - 6f * d, num)
        }
    }

    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> { drag = (0 until 10).minByOrNull { abs(x(it) - e.x) } ?: -1; parent?.requestDisallowInterceptTouchEvent(true) }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> { drag = -1; invalidate(); onMove(); return true }
        }
        if (drag >= 0) {
            var v = ((0.5f - (e.y - top) / (bot - top)) * 24f).coerceIn(-12f, 12f)
            v = (v * 2).toInt() / 2f; if (abs(v) < 0.75f) v = 0f
            eq[drag] = v; invalidate()
        }
        return true
    }
}

/** A speed ramp: six points, 0.1× at the bottom, 10× at the top (log scale), a smooth line through them. */
class RampView(ctx: android.content.Context, private val r: FloatArray, private val done: () -> Unit) : android.view.View(ctx) {
    private val d = resources.displayMetrics.density
    private val grid = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = com.davacada.roll.Themes.alpha(com.davacada.roll.C.TEXT, 0.12f); strokeWidth = d }
    private val curve = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = com.davacada.roll.C.AMBER; strokeWidth = 2.4f * d; style = android.graphics.Paint.Style.STROKE }
    private val knob = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = com.davacada.roll.C.TEXT }
    private val lab = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = com.davacada.roll.C.SUB; textSize = 10.5f * d; typeface = android.graphics.Typeface.MONOSPACE }
    private val num = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = com.davacada.roll.C.AMBER; textSize = 11f * d; textAlign = android.graphics.Paint.Align.CENTER; typeface = android.graphics.Typeface.MONOSPACE }
    private var drag = -1
    private val top get() = 20f * d
    private val bot get() = height - 10f * d
    private fun x(i: Int) = 34f * d + i * (width - 48f * d) / (r.size - 1)
    private fun y(v: Float) = top + (bot - top) * (1f - ((ln(v.coerceIn(0.1f, 10f).toDouble()) - ln(0.1)) / (ln(10.0) - ln(0.1))).toFloat())
    private fun v(yy: Float): Float { val f = 1f - ((yy - top) / (bot - top)).coerceIn(0f, 1f); return Math.exp(ln(0.1) + f * (ln(10.0) - ln(0.1))).toFloat() }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (180 * d).toInt())
    override fun onDraw(c: android.graphics.Canvas) {
        for ((v, t) in listOf(10f to "10×", 2f to "2×", 1f to "1×", 0.5f to ".5×", 0.1f to ".1×")) { c.drawLine(x(0), y(v), x(r.size - 1), y(v), grid); c.drawText(t, 2f * d, y(v) + 4 * d, lab) }
        val path = android.graphics.Path(); path.moveTo(x(0), y(r[0]))
        for (i in 1 until r.size) { val mx = (x(i - 1) + x(i)) / 2; path.cubicTo(mx, y(r[i - 1]), mx, y(r[i]), x(i), y(r[i])) }
        c.drawPath(path, curve)
        for (i in r.indices) {
            c.drawCircle(x(i), y(r[i]), (if (i == drag) 10f else 7f) * d, knob)
            if (i == drag) c.drawText("%.2f×".format(r[i]), x(i), top - 6 * d, num)
        }
    }
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> { drag = r.indices.minByOrNull { abs(x(it) - e.x) } ?: -1; parent?.requestDisallowInterceptTouchEvent(true) }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> { drag = -1; invalidate(); done(); return true }
        }
        if (drag >= 0) { var nv = v(e.y); if (abs(nv - 1f) < 0.06f) nv = 1f; r[drag] = (nv * 100).toInt() / 100f; invalidate() }
        return true
    }
}
