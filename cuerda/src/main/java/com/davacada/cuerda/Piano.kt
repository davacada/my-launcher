package com.davacada.cuerda

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/**
 * Piano tuning the way electronic tuning devices do it.
 *
 * A piano string's overtones are not exact multiples of its fundamental: partial n sits at
 * n·f₀·√(1 + B·n²), where B (the inharmonicity) depends on the string. Octaves are tuned so the
 * overtones of the two notes line up (4:2 in the middle, 2:1 in the treble, 6:3 in the low bass),
 * which is what makes a well-tuned piano "stretched". So the stretch follows from B for every note.
 *
 * B comes either from a typical Yamaha grand (C3-size) or from measuring the user's own piano.
 */
object Piano {
    /** Typical inharmonicity along a Yamaha grand (about 186 cm): lowest near the bass break, rising steeply in the treble. */
    val YAMAHA_GRAND = listOf(21 to 2.6e-4, 28 to 1.7e-4, 36 to 1.15e-4, 43 to 1.0e-4, 48 to 1.3e-4, 55 to 2.1e-4,
        60 to 3.0e-4, 69 to 4.6e-4, 72 to 5.6e-4, 84 to 1.5e-3, 96 to 4.6e-3, 108 to 1.4e-2)

    /** The keys measured when you "measure my piano": spread over the instrument. */
    val MEASURE_KEYS = listOf(33, 45, 57, 69, 81, 93)     // A1 A2 A3 A4 A5 A6

    var points: List<Pair<Int, Double>> = YAMAHA_GRAND; private set
    var label = "Yamaha grand · typical"; private set
    var measured = false; private set
    private var stretch = DoubleArray(128)

    fun load(c: Context) {
        val s = c.getSharedPreferences("cuerda", Context.MODE_PRIVATE).getString("pianoProfile", null)
        if (s != null) try {
            val o = JSONObject(s); val a = o.getJSONArray("p")
            points = List(a.length()) { a.getJSONArray(it).let { p -> p.getInt(0) to p.getDouble(1) } }
            label = o.optString("label", "your piano"); measured = true
        } catch (e: Exception) { points = YAMAHA_GRAND }
        compute()
    }

    /** Uses measured B values (key → B); outside them the Yamaha curve's shape is carried on. */
    fun setMeasured(c: Context, m: List<Pair<Int, Double>>, name: String) {
        val sorted = m.sortedBy { it.first }
        val lo = sorted.first(); val hi = sorted.last()
        fun preset(k: Int) = interp(YAMAHA_GRAND, k.toDouble())
        val out = ArrayList<Pair<Int, Double>>()
        YAMAHA_GRAND.filter { it.first < lo.first }.forEach { out.add(it.first to it.second * lo.second / preset(lo.first)) }
        out.addAll(sorted)
        YAMAHA_GRAND.filter { it.first > hi.first }.forEach { out.add(it.first to it.second * hi.second / preset(hi.first)) }
        points = out; label = name; measured = true
        val a = JSONArray(); out.forEach { a.put(JSONArray().put(it.first).put(it.second)) }
        c.getSharedPreferences("cuerda", Context.MODE_PRIVATE).edit().putString("pianoProfile", JSONObject().put("p", a).put("label", name).toString()).apply()
        compute()
    }

    fun reset(c: Context) {
        c.getSharedPreferences("cuerda", Context.MODE_PRIVATE).edit().remove("pianoProfile").apply()
        points = YAMAHA_GRAND; label = "Yamaha grand · typical"; measured = false; compute()
    }

    /** log B is interpolated linearly between the known keys (and carried on past the ends). */
    private fun interp(p: List<Pair<Int, Double>>, k: Double): Double {
        val i = p.indexOfLast { it.first <= k }.coerceIn(0, p.size - 2)
        val (k0, b0) = p[i]; val (k1, b1) = p[i + 1]
        val t = (k - k0) / (k1 - k0)
        return 10.0.pow(log10(b0) + t * (log10(b1) - log10(b0)))
    }

    fun b(midi: Int): Double = interp(points, midi.toDouble())

    /** How far partial n is pushed up: √(1 + B·n²). */
    fun s(midi: Int, n: Int) = sqrt(1 + b(midi) * n * n)

    /** Cents above equal temperament for each key, from octaves tuned by matching overtones. */
    private fun compute() {
        val f = DoubleArray(128)
        fun et(m: Int) = Notes.freq(m.toDouble())
        f[69] = et(69)
        // the temperament octave A3–A4: A3 from a 4:2 octave, the notes between spread evenly
        f[57] = f[69] * 2 * s(69, 2) / (4 * s(57, 4))
        val c57 = 1200 * log2(f[57] / et(57))
        for (m in 58..68) { val c = c57 * (69 - m) / 12.0; f[m] = et(m) * 2.0.pow(c / 1200) }
        // upwards: 4:2 octaves to C6, 2:1 above
        for (m in 70..108) {
            val (lo, hi) = if (m <= 84) 4 to 2 else 2 to 1
            f[m] = f[m - 12] * lo * s(m - 12, lo) / (hi * s(m, hi))
        }
        // downwards: 4:2 octaves to C2, 6:3 in the low bass
        for (m in 56 downTo 21) {
            val (lo, hi) = if (m >= 36) 4 to 2 else 6 to 3
            f[m] = f[m + 12] * hi * s(m + 12, hi) / (lo * s(m, lo))
        }
        // what you hear (and what the tuner reads) is partial 1, itself a little above f₀; A4 sounds at exactly A4
        val norm = et(69) / (f[69] * s(69, 1))
        stretch = DoubleArray(128) { m -> if (m in 21..108) 1200 * log2(f[m] * s(m, 1) * norm / et(m)) else 0.0 }
    }

    fun stretchCents(midi: Int) = stretch[midi.coerceIn(21, 108)]

    /** Where the key should sound. */
    fun target(midi: Int) = Notes.freq(midi + stretchCents(midi) / 100)

    // ---------------------------------------------------------------- listening

    /** Magnitude spectrum of a block: Hann window, zero-padded ×[pad]. Returns (magnitudes, Hz per bin). */
    fun spectrum(x: FloatArray, pad: Int = 4): Pair<DoubleArray, Double> {
        var n = 1; while (n < x.size * pad) n = n shl 1
        val re = DoubleArray(n); val im = DoubleArray(n)
        for (i in x.indices) re[i] = x[i] * (0.5 - 0.5 * cos(2 * PI * i / (x.size - 1)))
        Fft.fft(re, im)
        val mag = DoubleArray(n / 2) { hypot(re[it], im[it]) }
        return mag to RATE.toDouble() / n
    }

    /** The strongest peak within ±[cents] of [f], refined between bins; (Hz, size) or null. */
    fun peak(mag: DoubleArray, hz: Double, f: Double, cents: Double): Pair<Double, Double>? {
        val lo = (f * 2.0.pow(-cents / 1200) / hz).toInt().coerceAtLeast(2)
        val hi = (f * 2.0.pow(cents / 1200) / hz).toInt().coerceAtMost(mag.size - 3)
        if (hi <= lo) return null
        var k = lo; for (j in lo..hi) if (mag[j] > mag[k]) k = j
        if (k == lo || k == hi) return null           // still climbing: not a peak here
        // the neighbourhood's floor, to tell a partial from noise
        val w = ((hi - lo) * 2).coerceAtLeast(16)
        val around = (max(2, k - w) until min(mag.size, k + w)).map { mag[it] }.sorted()
        val floor = around[around.size / 2]
        if (mag[k] < 4 * floor + 1e-9) return null
        val a = ln(mag[k - 1] + 1e-12); val b = ln(mag[k] + 1e-12); val c = ln(mag[k + 1] + 1e-12)
        val d = (a - c) / (2 * (a - 2 * b + c))
        return (k + d.coerceIn(-0.5, 0.5)) * hz to mag[k]
    }

    /**
     * The key's fundamental, read from its overtones (as tuners listen): the bass from partials 2–6
     * (phone microphones hardly hear the lowest fundamentals), the middle from 1–3, the treble from 1.
     */
    fun read(x: FloatArray, midi: Int, guessHz: Double): Pair<Double, Double>? {
        val (mag, hz) = spectrum(x)
        val parts = when { midi < 36 -> 2..6; midi < 48 -> 1..4; midi < 84 -> 1..3; else -> 1..1 }
        var sum = 0.0; var wsum = 0.0; var count = 0
        val est = ArrayList<Pair<Double, Double>>()
        for (n in parts) {
            val expect = guessHz / s(midi, 1) * n * s(midi, n)
            if (expect > RATE / 2.2) break
            val p = peak(mag, hz, expect, 45.0) ?: continue
            val f0 = p.first / (n * s(midi, n)) * s(midi, 1)      // as partial 1 sounds
            est.add(f0 to p.second)
        }
        if (est.isEmpty()) return null
        // drop partials that disagree with the rest (a neighbouring string, a harmonic of something else)
        val med = est.map { it.first }.sorted()[est.size / 2]
        for ((f0, w) in est) if (abs(1200 * log2(f0 / med)) < 8) { sum += f0 * w; wsum += w; count++ }
        if (wsum == 0.0) return null
        return sum / wsum to (count.toDouble() / est.size)
    }

    /**
     * Inharmonicity of one key from its partials: (f_n / n)² = f₀² + f₀²·B·n², a straight line in n².
     * [spectra] are several magnitude spectra of the same ringing note, added together.
     */
    fun measureB(mag: DoubleArray, hz: Double, midi: Int): Pair<Double, Int>? {
        val f0 = Notes.freq(midi.toDouble())
        val xs = ArrayList<Double>(); val ys = ArrayList<Double>()
        var bGuess = interp(YAMAHA_GRAND, midi.toDouble())
        var fBase = f0
        for (n in 1..16) {
            val expect = fBase * n * sqrt(1 + bGuess * n * n)
            if (expect > 9000) break
            val p = peak(mag, hz, expect, if (n == 1) 60.0 else 35.0) ?: continue
            xs.add((n * n).toDouble()); ys.add((p.first / n).pow(2))
            // as partials come in, refit so the next search window is centred well
            if (xs.size >= 3) fit(xs, ys)?.let { (a, bb) -> fBase = sqrt(a); bGuess = (bb / a).coerceIn(1e-6, 0.05) }
        }
        if (xs.size < 4) return null
        val (a, bb) = fit(xs, ys) ?: return null
        val b = bb / a
        if (b !in 5e-6..0.05) return null
        return b to xs.size
    }

    private fun fit(xs: List<Double>, ys: List<Double>): Pair<Double, Double>? {
        val n = xs.size; val mx = xs.average(); val my = ys.average()
        var sxx = 0.0; var sxy = 0.0
        for (i in 0 until n) { sxx += (xs[i] - mx).pow(2); sxy += (xs[i] - mx) * (ys[i] - my) }
        if (sxx == 0.0) return null
        val slope = sxy / sxx
        return (my - slope * mx) to slope
    }
}
