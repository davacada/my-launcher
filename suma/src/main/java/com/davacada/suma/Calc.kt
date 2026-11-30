package com.davacada.suma

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.*

/**
 * The expression is kept as a list of tokens (so ⌫ removes "sin(" in one go) and evaluated by a small
 * recursive-descent parser:
 *
 *   expr    := term (('+'|'−') term)*                 a + b% means a + a·b/100, like a desk calculator
 *   term    := unary (('×'|'÷'|mod|nCr|nPr|ʸ√) unary | implicit unary)*
 *   unary   := ('−'|'+') unary | power
 *   power   := postfix ('^' unary)?                    right-associative: 2^3^2 = 2^9
 *   postfix := primary ('!' | '%' | '²' | '³' | '⁻¹')*
 *   primary := number | π | e | Ans | Rand | func '(' expr ')' | '(' expr ')' | √ unary | ∛ unary | |x| …
 *
 * Unclosed brackets are closed at the end, so "sin(30" works.
 */
class Calc {
    var degrees = true
    var ans = 0.0

    class Err(msg: String) : Exception(msg)

    private var t: List<String> = emptyList()
    private var i = 0

    /** A compiled sum: its value for a given x. */
    fun interface F { fun at(x: Double): Double }

    fun evaluate(tokens: List<String>, x: Double = Double.NaN): Double {
        if (tokens.isEmpty()) throw Err("empty")
        val v = compile(tokens).at(x)
        if (v.isNaN()) throw Err("Not a number")
        if (v.isInfinite()) throw Err(if (tokens.contains("÷")) "Can't divide by 0" else "Too big")
        return v
    }

    /** Turns tokens into a function of x once, so graphs and the solver can call it thousands of times. */
    fun compile(tokens: List<String>): F {
        val st = t; val si = i
        t = closed(tokens); i = 0
        try {
            val f = expr()
            if (i < t.size) throw Err("Syntax error")
            return f
        } finally { t = st; i = si }
    }

    /** For graphs: null when it doesn't parse. */
    fun compileOrNull(tokens: List<String>): F? = try { if (tokens.isEmpty()) null else compile(tokens) } catch (e: Exception) { null }

    /** NaN instead of an error. */
    fun safe(f: F, x: Double): Double = try { f.at(x) } catch (e: Exception) { Double.NaN }

    fun valueAt(tokens: List<String>, x: Double): Double = try { compile(tokens).at(x) } catch (e: Exception) { Double.NaN }

    fun closed(tokens: List<String>): List<String> {
        val open = tokens.count { it.endsWith("(") } - tokens.count { it == ")" }
        return tokens + List(max(0, open)) { ")" }
    }

    /** "∫(" … ")" with commas at the top level: each argument compiled. */
    private fun args(): List<F> {
        val out = mutableListOf<List<String>>(); var cur = mutableListOf<String>(); var depth = 0
        while (true) {
            val s = next() ?: throw Err("Syntax error")
            when {
                s.endsWith("(") -> { depth++; cur.add(s) }
                s == ")" -> if (depth == 0) { out.add(cur); break } else { depth--; cur.add(s) }
                s == "," && depth == 0 -> { out.add(cur); cur = mutableListOf() }
                else -> cur.add(s)
            }
        }
        return out.map { if (it.isEmpty()) throw Err("Something's missing between the commas") else compile(it) }
    }

    private fun integral(f: F, a: Double, b: Double): Double {
        if (a == b) return 0.0
        // Simpson's rule, refined until it settles
        var n = 64; var prev = Double.NaN
        while (n <= 1 shl 14) {
            val h = (b - a) / n
            var sum = f.at(a) + f.at(b)
            for (k in 1 until n) sum += (if (k % 2 == 1) 4 else 2) * f.at(a + k * h)
            val v = sum * h / 3
            if (!v.isFinite()) throw Err("Doesn't converge")
            if (abs(v - prev) <= 1e-10 * max(1.0, abs(v))) return v
            prev = v; n *= 2
        }
        return prev
    }

    private fun derivative(f: F, at: Double): Double {
        val h = 1e-4 * max(1.0, abs(at))
        return (-f.at(at + 2 * h) + 8 * f.at(at + h) - 8 * f.at(at - h) + f.at(at - 2 * h)) / (12 * h)
    }

    private fun peek() = t.getOrNull(i)
    private fun next() = t.getOrNull(i++)

    private fun expr(): F {
        var v = term().first
        while (true) {
            val op = peek() ?: break
            if (op != "+" && op != "−") break
            i++
            val (r, pct) = term()
            val l = v
            v = when {
                pct && op == "+" -> F { x -> val a = l.at(x); a + a * r.at(x) }   // 200 + 10% = 220
                pct -> F { x -> val a = l.at(x); a - a * r.at(x) }
                op == "+" -> F { x -> l.at(x) + r.at(x) }
                else -> F { x -> l.at(x) - r.at(x) }
            }
        }
        return v
    }

    /** The function, and whether it was a bare percentage (for a + b%). */
    private fun term(): Pair<F, Boolean> {
        var (v, pct) = unaryP()
        while (true) {
            val op = peek() ?: break
            val l = v
            when (op) {
                "×" -> { i++; val r = unaryP().first; v = F { x -> l.at(x) * r.at(x) } }
                "÷" -> { i++; val r = unaryP().first; v = F { x -> val d = r.at(x); if (d == 0.0) throw Err("Can't divide by 0"); l.at(x) / d } }
                "mod" -> { i++; val r = unaryP().first; v = F { x -> val a = l.at(x); val d = r.at(x); if (d == 0.0) throw Err("Can't divide by 0"); a - d * floor(a / d) } }
                "nCr" -> { i++; val r = unaryP().first; v = F { x -> nCr(l.at(x), r.at(x)) } }
                "nPr" -> { i++; val r = unaryP().first; v = F { x -> nPr(l.at(x), r.at(x)) } }
                "ʸ√" -> { i++; val r = unaryP().first; v = F { x -> root(r.at(x), l.at(x)) } }
                else -> if (startsOperand(op)) { val r = unaryP().first; v = F { x -> l.at(x) * r.at(x) } } else break   // 2π, 3(4), 2sin(30), 5x
            }
            pct = false
        }
        return v to pct
    }

    private fun startsOperand(s: String) = s.first().isDigit() || s.first() == '.' || s.endsWith("(") ||
        s in setOf("π", "e", "Ans", "Rand", "√", "∛", "x")

    private var lastPct = false

    private fun unaryP(): Pair<F, Boolean> { lastPct = false; val v = unary(); return v to lastPct }

    private fun unary(): F = when (peek()) {
        "−" -> { i++; val u = unary(); F { x -> -u.at(x) } }
        "+" -> { i++; unary() }
        else -> power()
    }

    private fun power(): F {
        val b = postfix()
        if (peek() == "^") {
            i++; lastPct = false
            val e = unary()
            return F { x ->
                val bb = b.at(x); val ee = e.at(x)
                val r = bb.pow(ee)
                if (bb < 0 && ee != floor(ee) && r.isNaN()) throw Err("Not a real number")
                r
            }
        }
        return b
    }

    private fun postfix(): F {
        var v = primary()
        while (true) {
            val f = v
            when (peek()) {
                "!" -> { i++; v = F { x -> fact(f.at(x)) }; lastPct = false }
                "%" -> { i++; v = F { x -> f.at(x) / 100.0 }; lastPct = true }
                "²" -> { i++; v = F { x -> val a = f.at(x); a * a }; lastPct = false }
                "³" -> { i++; v = F { x -> val a = f.at(x); a * a * a }; lastPct = false }
                "⁻¹" -> { i++; v = F { x -> val a = f.at(x); if (a == 0.0) throw Err("Can't divide by 0"); 1 / a }; lastPct = false }
                else -> return v
            }
        }
    }

    private fun const(v: Double) = F { v }

    private fun primary(): F {
        val s = next() ?: throw Err("Syntax error")
        if (s.first().isDigit() || s.first() == '.') return const(number(s))
        return when (s) {
            "π" -> const(PI)
            "e" -> const(E)
            "Ans" -> const(ans)
            "Rand" -> F { Math.random() }
            "x" -> F { x -> if (x.isNaN()) throw Err("x only works in Graph, Solve, ∫ and d/dx") else x }
            "(" -> inner()
            "√" -> { val u = unary(); F { x -> val a = u.at(x); if (a < 0) throw Err("Not a real number"); sqrt(a) } }
            "∛" -> { val u = unary(); F { x -> cbrt(u.at(x)) } }
            "∫(" -> { val a = args(); if (a.size != 3) throw Err("∫(f, from, to)"); F { x -> integral(a[0], a[1].at(x), a[2].at(x)) } }
            "d/dx(" -> { val a = args(); if (a.size != 2) throw Err("d/dx(f, at x)"); F { x -> derivative(a[0], a[1].at(x)) } }
            "Σ(" -> {
                val a = args(); if (a.size != 3) throw Err("Σ(f, from, to)")
                F { x ->
                    val lo = a[1].at(x); val hi = a[2].at(x)
                    if (lo != floor(lo) || hi != floor(hi) || hi - lo > 1_000_000) throw Err("Σ needs whole numbers")
                    var acc = 0.0; var k = lo
                    while (k <= hi) { acc += a[0].at(k); k++ }
                    acc
                }
            }
            else -> if (s.endsWith("(")) { val name = s.dropLast(1); val arg = inner(); F { x -> func(name, arg.at(x)) } } else throw Err("Syntax error")
        }
    }

    private fun inner(): F {
        val v = expr()
        if (next() != ")") throw Err("Syntax error")
        return v
    }

    /** "1.5", "2E-3", "6.02E23" */
    private fun number(s: String): Double {
        var str = s.replace('−', '-')
        if (str.endsWith("E") || str.endsWith("E-")) str = str.substringBefore("E")
        return str.toDoubleOrNull() ?: throw Err("Syntax error")
    }

    private fun toRad(x: Double) = if (degrees) Math.toRadians(x) else x
    private fun fromRad(x: Double) = if (degrees) Math.toDegrees(x) else x

    /** sin(90°) is exactly 1, sin(180°) exactly 0, tan(90°) has no value. */
    private fun trig(name: String, x: Double): Double {
        if (degrees) {
            val d = ((x % 360) + 360) % 360
            when (name) {
                "sin" -> when (d) { 0.0, 180.0 -> return 0.0; 90.0 -> return 1.0; 270.0 -> return -1.0 }
                "cos" -> when (d) { 90.0, 270.0 -> return 0.0; 0.0 -> return 1.0; 180.0 -> return -1.0 }
                "tan" -> when (d) { 0.0, 180.0 -> return 0.0; 90.0, 270.0 -> throw Err("Not defined") }
            }
        }
        val r = toRad(x)
        return when (name) { "sin" -> sin(r); "cos" -> cos(r); else -> tan(r) }
    }

    private fun func(name: String, x: Double): Double = when (name) {
        "sin", "cos", "tan" -> trig(name, x)
        "sin⁻¹" -> { if (abs(x) > 1) throw Err("Out of range"); fromRad(asin(x)) }
        "cos⁻¹" -> { if (abs(x) > 1) throw Err("Out of range"); fromRad(acos(x)) }
        "tan⁻¹" -> fromRad(atan(x))
        "sinh" -> sinh(x); "cosh" -> cosh(x); "tanh" -> tanh(x)
        "sinh⁻¹" -> asinh(x)
        "cosh⁻¹" -> { if (x < 1) throw Err("Out of range"); acosh(x) }
        "tanh⁻¹" -> { if (abs(x) >= 1) throw Err("Out of range"); atanh(x) }
        "ln" -> { if (x <= 0) throw Err("Out of range"); ln(x) }
        "log" -> { if (x <= 0) throw Err("Out of range"); log10(x) }
        "log₂" -> { if (x <= 0) throw Err("Out of range"); log2(x) }
        "abs" -> abs(x)
        "√" -> { if (x < 0) throw Err("Not a real number"); sqrt(x) }
        "∛" -> cbrt(x)
        else -> throw Err("Syntax error")
    }

    private fun root(x: Double, n: Double): Double {
        if (n == 0.0) throw Err("Not defined")
        if (x < 0 && n % 2.0 == 1.0) return -(-x).pow(1 / n)
        if (x < 0) throw Err("Not a real number")
        return x.pow(1 / n)
    }

    private fun fact(x: Double): Double {
        if (x < 0 || x != floor(x)) {
            if (x < 0 && x == floor(x)) throw Err("Not defined")
            return gamma(x + 1)          // 0.5! = √π/2
        }
        if (x > 170) throw Err("Too big")
        var r = 1.0; var k = 2.0
        while (k <= x) { r *= k; k++ }
        return r
    }

    /** Lanczos approximation, for factorials of fractions. */
    private fun gamma(z: Double): Double {
        if (z < 0.5) return PI / (sin(PI * z) * gamma(1 - z))
        val g = 7.0
        val c = doubleArrayOf(0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313,
            -176.61503916999185, 12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7)
        val zz = z - 1
        var a = c[0]
        val tt = zz + g + 0.5
        for (k in 1 until 9) a += c[k] / (zz + k)
        return sqrt(2 * PI) * tt.pow(zz + 0.5) * exp(-tt) * a
    }

    private fun whole(x: Double, what: String): Long {
        if (x < 0 || x != floor(x)) throw Err("$what needs whole numbers")
        return x.toLong()
    }

    private fun nCr(n: Double, r: Double): Double {
        val nn = whole(n, "nCr"); val rr = whole(r, "nCr")
        if (rr > nn) return 0.0
        val k = min(rr, nn - rr)
        var v = 1.0
        for (j in 1..k) v = v * (nn - k + j) / j
        return v.roundToLong().toDouble().takeIf { abs(it - v) < 1e-6 * v + 1e-9 } ?: v
    }

    private fun nPr(n: Double, r: Double): Double {
        val nn = whole(n, "nPr"); val rr = whole(r, "nPr")
        if (rr > nn) return 0.0
        var v = 1.0
        for (j in 0 until rr) v *= (nn - j)
        return v
    }

    /**
     * Real solutions of left = right in x: scans for sign changes and near-touches over wide ranges,
     * then narrows each one down. Up to 12, sorted.
     */
    fun solve(tokens: List<String>): List<Double> {
        val k = tokens.indexOf("=")
        val left = if (k < 0) tokens else tokens.subList(0, k)
        val right = if (k < 0) listOf("0") else tokens.subList(k + 1, tokens.size)
        if (left.isEmpty() || right.isEmpty()) throw Err("Write both sides of =")
        if ("x" !in tokens) throw Err("Use x for the unknown")
        val lf = compile(left); val rf = compile(right)
        fun lv(x: Double) = safe(lf, x)
        fun rv(x: Double) = safe(rf, x)
        fun f(x: Double) = lv(x) - rv(x)
        val found = ArrayList<Double>()
        fun add(x: Double) {
            val v = f(x)
            if (!v.isFinite()) return
            val scale = max(1.0, abs(lv(x)) + abs(rv(x)))
            if (abs(v) > 1e-7 * scale) return
            val nice = Calc.tidy(x)
            if (found.none { abs(it - nice) <= 1e-7 * max(1.0, abs(nice)) }) found.add(nice)
        }
        for ((lo, hi, n) in listOf(Triple(-10.0, 10.0, 4000), Triple(-1000.0, 1000.0, 8000), Triple(-1e6, 1e6, 4000))) {
            val h = (hi - lo) / n
            var x0 = lo; var y0 = f(x0)
            var yPrev = Double.NaN
            for (s in 1..n) {
                val x1 = lo + s * h; val y1 = f(x1)
                if (y0.isFinite() && y1.isFinite()) {
                    if (y0 == 0.0) add(x0)
                    else if (y0 * y1 < 0) {
                        // bisect; skip poles (the value blows up instead of shrinking)
                        var a = x0; var b = x1; var fa = y0
                        repeat(200) { val m = (a + b) / 2; val fm = f(m); if (!fm.isFinite()) return@repeat; if (fa * fm <= 0) b = m else { a = m; fa = fm } }
                        val m = (a + b) / 2
                        if (abs(f(m)) < 1e3 * max(abs(y0), abs(y1))) add(m)
                    } else if (yPrev.isFinite() && abs(y0) < abs(yPrev) && abs(y0) < abs(y1)) {
                        // touches zero without crossing (x² = 0): polish the minimum of |f|
                        var a = x0 - h; var b = x1
                        repeat(120) { val m1 = a + (b - a) / 3; val m2 = b - (b - a) / 3; if (abs(f(m1)) < abs(f(m2))) b = m2 else a = m1 }
                        add((a + b) / 2)
                    }
                }
                yPrev = y0; x0 = x1; y0 = y1
                if (found.size >= 12) break
            }
        }
        if (found.isEmpty()) throw Err("No real solution found")
        return found.sorted()
    }

    companion object {
        /** 1.9999999999 → 2, 0.333333333334 → itself. */
        fun tidy(x: Double): Double {
            val r = Math.round(x).toDouble()
            if (abs(x - r) < 1e-9 * max(1.0, abs(x))) return if (r == 0.0) 0.0 else r
            return BigDecimal(x).round(MathContext(12)).toDouble()
        }

        /** 12 significant digits, no float noise (0.1 + 0.2 = 0.3), scientific when it has to be. */
        fun format(v: Double, group: Boolean = true): String {
            if (v == 0.0) return "0"
            val a = abs(v)
            if (a >= 1e15 || a < 1e-9) {
                val bd = BigDecimal(v).round(MathContext(10, RoundingMode.HALF_EVEN))
                val s = String.format(java.util.Locale.US, "%.9E", bd.toDouble())
                val (m, e) = s.split("E")
                val mant = m.trimEnd('0').trimEnd('.')
                return mant.replace('-', '−') + "E" + e.toInt().toString().replace('-', '−')
            }
            var bd = BigDecimal(v).round(MathContext(12, RoundingMode.HALF_EVEN)).stripTrailingZeros()
            if (bd.scale() < 0) bd = bd.setScale(0)
            val plain = bd.toPlainString()
            val neg = plain.startsWith("-")
            val body = plain.removePrefix("-")
            val int = body.substringBefore('.')
            val frac = if (body.contains('.')) "." + body.substringAfter('.') else ""
            val grouped = if (group) int.reversed().chunked(3).joinToString(" ").reversed() else int
            return (if (neg) "−" else "") + grouped + frac
        }
    }
}
