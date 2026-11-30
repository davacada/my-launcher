package com.davacada.suma

/**
 * What's being typed, as tokens: numbers ("12.5", "6.02E−3"), operators ("+", "×", "^", "mod" …),
 * functions with their bracket ("sin(", "√("), brackets, constants and postfix marks ("!", "%", "²" …).
 */
class Entry {
    val tokens = mutableListOf<String>()
    /** Just pressed =: the next digit starts fresh, the next operator carries on from Ans. */
    var done = false

    private val binary = setOf("+", "−", "×", "÷", "^", "mod", "nCr", "nPr", "ʸ√")
    private val postfix = setOf("!", "%", "²", "³", "⁻¹")

    private fun last() = tokens.lastOrNull()
    private fun isNumber(s: String?) = s != null && (s.first().isDigit() || s.first() == '.')
    /** Something a value ends with: a number, a constant, ")" or a postfix mark. */
    private fun endsValue() = last()?.let { isNumber(it) || it == ")" || it in postfix || it in setOf("π", "e", "Ans", "Rand", "x") } == true

    private fun startFresh() { if (done) { tokens.clear(); done = false } }
    private fun carryOn() { if (done) { tokens.clear(); tokens.add("Ans"); done = false } }

    fun digit(d: String) {
        startFresh()
        val l = last()
        if (isNumber(l)) {
            if (d == "." && (l!!.contains('.') || l.contains('E'))) return
            if (l == "0" && d != ".") { tokens[tokens.size - 1] = d; return }
            tokens[tokens.size - 1] = l + d
        } else tokens.add(if (d == ".") "0." else d)
    }

    /** EE: ×10 to the power of what comes next. */
    fun exp() {
        val l = last()
        if (isNumber(l) && !l!!.contains('E')) tokens[tokens.size - 1] = l + "E"
        else if (!isNumber(l)) { startFresh(); tokens.add("1E") }
    }

    fun op(o: String) {
        carryOn()
        val l = last()
        // a minus right after EE is the exponent's sign
        if (o == "−" && l != null && isNumber(l) && l.endsWith("E")) { tokens[tokens.size - 1] = l + "−"; return }
        if (l == null) { if (o == "−") tokens.add("−"); return }
        if (l in binary || l == "−") {
            // swap the operator, but allow "×−" (times a negative)
            if (o == "−" && l != "−" && l != "+") { tokens.add("−"); return }
            if (l in binary) tokens[tokens.size - 1] = o
            return
        }
        if (l.endsWith("(")) { if (o == "−") tokens.add("−"); return }
        tokens.add(o)
    }

    fun post(p: String) {
        carryOn()
        if (endsValue()) tokens.add(p)
    }

    /** sin(, √(, ln( … or a constant: after a value they multiply (2π, 3sin(30)). */
    fun func(f: String) { startFresh(); tokens.add(f) }

    /** A separate number or constant (10 of 10ˣ, 2 of 2ˣ) — never glued onto the number before it. */
    fun value(v: String) { startFresh(); tokens.add(v) }

    /** x, the unknown (Graph, Solve, inside ∫ and d/dx). */
    fun x() { startFresh(); tokens.add("x") }

    /** Between the parts of ∫(f, a, b). */
    fun comma() { if (endsValue()) tokens.add(",") }

    /** The equals sign of an equation (Solve). */
    fun equation() { if (endsValue() && "=" !in tokens) tokens.add("=") }

    fun open() { startFresh(); tokens.add("(") }

    fun close() {
        val open = tokens.count { it.endsWith("(") } - tokens.count { it == ")" }
        if (open > 0 && endsValue()) tokens.add(")")
    }

    /** One key for both brackets: closes one when that makes sense, otherwise opens one. */
    fun bracket() {
        val open = tokens.count { it.endsWith("(") } - tokens.count { it == ")" }
        if (!done && open > 0 && endsValue()) close() else open()
    }

    fun negate() {
        if (done) carryOn()
        // flip the sign of the last number (or of what's in the last bracket)
        val l = last() ?: run { tokens.add("−"); return }
        if (isNumber(l) || l in setOf("π", "e", "Ans", "x")) {
            val k = tokens.size - 1
            if (k >= 1 && tokens[k - 1] == "−" && (k == 1 || tokens[k - 2] in binary || tokens[k - 2].endsWith("("))) tokens.removeAt(k - 1)
            else tokens.add(k, "−")
        } else if (l in binary || l.endsWith("(")) tokens.add("−")
    }

    fun back() {
        if (done) { done = false }
        val l = last() ?: return
        if (isNumber(l) && l.length > 1) tokens[tokens.size - 1] = l.dropLast(1) else tokens.removeAt(tokens.size - 1)
    }

    fun clear() { tokens.clear(); done = false }

    fun set(s: List<String>) { tokens.clear(); tokens.addAll(s); done = false }

    /** For the screen: numbers with thousands spaces, operators spaced out. */
    fun display(): String = buildString {
        for ((k, s) in tokens.withIndex()) {
            val prev = tokens.getOrNull(k - 1)
            when {
                isNumber(s) -> append(groupNumber(s))
                s in setOf("+", "×", "÷", "^", "mod", "nCr", "nPr") -> append(if (s == "^") "^" else " $s ")
                s == "ʸ√" -> append(" ʸ√ ")
                s == "," -> append(", ")
                s == "=" -> append(" = ")
                s == "−" -> append(if (prev == null || prev in binary || prev.endsWith("(") || prev == "−") "−" else " − ")
                else -> append(s)
            }
        }
    }

    private fun groupNumber(s: String): String {
        val mant = s.substringBefore('E')
        val exp = if (s.contains('E')) "E" + s.substringAfter('E') else ""
        val int = mant.substringBefore('.')
        val frac = if (mant.contains('.')) "." + mant.substringAfter('.') else ""
        return int.reversed().chunked(3).joinToString(" ").reversed() + frac + exp
    }
}
