package com.davacada.suma

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/**
 * Suma: a calculator with three modes — Calc, Graph and Solve — and seven looks to pick from at any time.
 * Upright: the keypad (with a row of science keys); sideways: the full scientific keyboard.
 */
class SumaActivity : Activity() {

    private val calc = Calc()
    private val entry = Entry()               // Calc
    private val solveEntry = Entry()          // Solve
    private val fns = List(3) { Entry() }     // Graph: y = …
    private var activeFn = 0
    private var mode = "calc"
    private var theme = Theme.ALL[0]
    private var second = false
    private var error: String? = null
    private var lastSum = ""                   // the sum behind the answer on screen
    private var solveNote: String? = null
    private var solveError = false

    private lateinit var root: FrameLayout
    private var display: DisplayView? = null
    private var graph: GraphView? = null
    private val fnRows = ArrayList<TextView>()
    private val sciKeys = HashMap<String, KeyView>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float) = v * resources.displayMetrics.density
    private val prefs by lazy { getSharedPreferences("suma", Context.MODE_PRIVATE) }
    private val sideways get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val cur get() = when (mode) { "solve" -> solveEntry; "graph" -> fns[activeFn]; else -> entry }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        theme = Theme.byId(intent?.getStringExtra("theme") ?: prefs.getString("theme", null))
        mode = intent?.getStringExtra("mode") ?: prefs.getString("mode", "calc") ?: "calc"
        calc.degrees = prefs.getBoolean("deg", true)
        calc.ans = prefs.getString("ansStr", null)?.toDoubleOrNull() ?: 0.0
        fun load(key: String, e: Entry) = prefs.getString(key, null)?.let { s -> try { val a = JSONArray(s); e.set(List(a.length()) { a.getString(it) }) } catch (x: Exception) {} }
        load("tokens", entry); entry.done = prefs.getBoolean("done", false); lastSum = prefs.getString("lastSum", "") ?: ""
        load("solve", solveEntry)
        fns.forEachIndexed { i, e -> load("fn$i", e) }
        if (fns.all { it.tokens.isEmpty() }) fns[0].set(listOf("sin(", "x", ")"))
        root = FrameLayout(this)
        setContentView(root)
        root.setOnApplyWindowInsetsListener { v, ins ->
            val bars = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom); ins
        }
        if (intent?.hasExtra("demo") == true) demo()
        build()
        if (b == null && intent?.hasExtra("selftest") == true) selfTest()
    }

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); build() }

    override fun onPause() {
        super.onPause()
        val ed = prefs.edit().putString("tokens", JSONArray(entry.tokens).toString()).putBoolean("done", entry.done)
            .putString("lastSum", lastSum).putString("solve", JSONArray(solveEntry.tokens).toString())
            .putBoolean("deg", calc.degrees).putString("ansStr", calc.ans.toString()).putString("mode", mode).putString("theme", theme.id)
        fns.forEachIndexed { i, e -> ed.putString("fn$i", JSONArray(e.tokens).toString()) }
        ed.apply()
    }

    // ================================================================ layout

    private fun build() {
        val t = theme
        root.removeAllViews(); sciKeys.clear(); fnRows.clear(); display = null; graph = null
        root.setBackgroundColor(t.bg)
        window.statusBarColor = t.bg; window.navigationBarColor = t.bg
        window.insetsController?.setSystemBarsAppearance(if (t.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(2), dp(12), dp(10)) }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        col.addView(header(), LinearLayout.LayoutParams(-1, dp(46)))

        if (mode == "graph") buildGraph(col) else {
            val dv = DisplayView(this, t).also { display = it }
            hookDisplay(dv)
            col.addView(dv, LinearLayout.LayoutParams(-1, 0, if (sideways) 0.85f else 1f).apply { topMargin = dp(4); bottomMargin = dp(12) })
            if (sideways) {
                val pad = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                pad.addView(sciGrid(), LinearLayout.LayoutParams(0, -1, 1.65f).apply { marginEnd = dp(10) })
                pad.addView(basicGrid(true), LinearLayout.LayoutParams(0, -1, 1f))
                col.addView(pad, LinearLayout.LayoutParams(-1, 0, 2.3f))
            } else {
                col.addView(chipRow(), LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) })
                col.addView(basicGrid(false), LinearLayout.LayoutParams(-1, 0, 1.45f))
            }
        }
        refresh()
    }

    private fun header(): View {
        val t = theme
        val h = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        for ((id, name) in listOf("calc" to "Calc", "graph" to "Graph", "solve" to "Solve")) {
            val on = id == mode
            h.addView(text(name, 14f, if (on) (if (t.display == DisplayStyle.CARD) Color.WHITE else if (t.keys == KeyStyle.SOFT || t.display == DisplayStyle.SWISS) t.accent else t.bg) else t.sub, t.face(this, if (on) 700 else 500)).apply {
                setPadding(dp(14), dp(7), dp(14), dp(7)); gravity = Gravity.CENTER
                if (on) background = GradientDrawable().apply {
                    cornerRadius = dpf(if (t.radius < 4) 2f else 16f)
                    when {
                        t.display == DisplayStyle.CARD -> setColor(0xFF111111.toInt())
                        t.keys == KeyStyle.SOFT || t.display == DisplayStyle.SWISS -> { setColor(Color.TRANSPARENT); setStroke(dp(2), t.accent) }
                        else -> setColor(t.accent)
                    }
                }
                setOnClickListener { if (mode != id) { mode = id; error = null; second = false; tapFeel(); build() } }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(4) })
        }
        h.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        h.addView(text(if (calc.degrees) "DEG" else "RAD", 12f, t.sub, t.face(this, 600)).apply {
            letterSpacing = 0.12f; setPadding(dp(8), dp(10), dp(8), dp(10)); setOnClickListener { toggleDeg() }
        })
        if (mode == "calc") h.addView(icon("history", "History") { showHistory() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        h.addView(icon("theme", "Theme") { showThemes() },
            LinearLayout.LayoutParams(dp(42), dp(42)))
        return h
    }

    private fun hookDisplay(v: View) {
        var x0 = 0f
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> x0 = e.x
                MotionEvent.ACTION_UP -> if (x0 - e.x > dp(48)) { key { cur.back(); error = null }; return@setOnTouchListener true }
            }
            false
        }
        v.setOnLongClickListener { copyResult(); true }
    }

    // ---------------------------------------------------------------- graph mode

    private fun buildGraph(col: LinearLayout) {
        val t = theme
        val g = GraphView(this, t, calc).also { graph = it }
        val gBox = FrameLayout(this).apply {
            clipToOutline = true
            background = GradientDrawable().apply { setColor(t.bg); cornerRadius = dpf(if (t.radius < 4) 0f else 18f); if (t.borderW > 0 && t.keys == KeyStyle.BLOCK) setStroke(dp(3), t.border) else setStroke(dp(1), (t.sub and 0x00FFFFFF) or 0x40000000) }
            addView(g, FrameLayout.LayoutParams(-1, -1))
            setPadding(dp(1), dp(1), dp(1), dp(1))
        }
        val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (i in 0..2) {
            val row = text("", 18f, t.text, t.face(this, 500, t.monoFont != null)).apply {
                maxLines = 1; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(12), 0)
                setOnClickListener { activeFn = i; tapFeel(); refresh() }
                setOnLongClickListener { fns[i].clear(); activeFn = i; refresh(); true }
            }
            fnRows.add(row)
            side.addView(row, LinearLayout.LayoutParams(-1, dp(if (sideways) 32 else 42)).apply { bottomMargin = dp(if (sideways) 3 else 4) })
        }
        if (sideways) {
            val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            body.addView(gBox, LinearLayout.LayoutParams(0, -1, 1.25f).apply { marginEnd = dp(12) })
            side.addView(graphPad(), LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(4) })
            body.addView(side, LinearLayout.LayoutParams(0, -1, 1f))
            col.addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(4) })
        } else {
            col.addView(gBox, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(4); bottomMargin = dp(10) })
            col.addView(side)
            col.addView(chipRow(), LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(2); bottomMargin = dp(6) })
            col.addView(basicGrid(true), LinearLayout.LayoutParams(-1, 0, 0.9f))
        }
    }

    // ---------------------------------------------------------------- keys

    private fun basicGrid(small: Boolean): View {
        val t = theme
        val third = when (mode) { "calc" -> "%"; else -> "x" }
        val rows = listOf(
            listOf("AC", "( )", third, "÷"),
            listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "−"),
            listOf("1", "2", "3", "+"),
            listOf("±", "0", ".", if (mode == "graph") "↵" else "="))
        return grid(rows.map { r -> r.map { k ->
            val kind = when { k == "=" || k == "↵" -> 'e'; k in setOf("÷", "×", "−", "+") -> 'o'; k in setOf("AC", "( )", "%", "x") -> 'f'; else -> 'n' }
            KeyView(this, t, k, kind) { basic(k) }.apply { textSizeSp = if (small) 20f else 28f }
        } })
    }

    /** Sideways in Graph: three science columns beside the number pad, so nothing has to scroll. */
    private fun graphPad(): View {
        val t = theme
        val sciCols = listOf(listOf("sin", "cos", "tan"), listOf("x²", "xʸ", "√x"), listOf("ln", "log", "eˣ"), listOf("(", ")", "π"), listOf("|x|", "e", "1/x"))
        val basic = listOf(listOf("AC", "( )", "x", "÷"), listOf("7", "8", "9", "×"), listOf("4", "5", "6", "−"), listOf("1", "2", "3", "+"), listOf("±", "0", ".", "↵"))
        return grid(sciCols.zip(basic).map { (sc, b) ->
            sc.map { k -> KeyView(this, t, k, 's') { scientific(k) }.apply { textSizeSp = 14f } } +
            b.map { k ->
                val kind = when { k == "↵" -> 'e'; k in setOf("÷", "×", "−", "+") -> 'o'; k in setOf("AC", "( )", "x") -> 'f'; else -> 'n' }
                KeyView(this, t, k, kind) { basic(k) }.apply { textSizeSp = 17f }
            }
        })
    }

    /** The science keys sideways: (label, label with 2nd). */
    private val sci = listOf(
        listOf("2nd" to "2nd", "DEG" to "DEG", "(" to "(", ")" to ")", "mod" to "mod", "Ans" to "Ans", "x" to "x"),
        listOf("sin" to "sin⁻¹", "cos" to "cos⁻¹", "tan" to "tan⁻¹", "ln" to "log₂", "log" to "log", "√x" to "ʸ√x", "," to ","),
        listOf("sinh" to "sinh⁻¹", "cosh" to "cosh⁻¹", "tanh" to "tanh⁻¹", "eˣ" to "2ˣ", "10ˣ" to "10ˣ", "∛x" to "∛x", "∫" to "∫"),
        listOf("x²" to "x²", "x³" to "x³", "xʸ" to "xʸ", "1/x" to "1/x", "x!" to "x!", "|x|" to "|x|", "d/dx" to "d/dx"),
        listOf("π" to "π", "e" to "e", "EE" to "EE", "nCr" to "nCr", "nPr" to "nPr", "Rand" to "Rand", "Σ" to "Σ"))

    private fun sciGrid(): View = grid(sci.map { r -> r.map { (a, b) ->
        KeyView(this, theme, if (a == "DEG") (if (calc.degrees) "DEG" else "RAD") else if (second) b else a, 's') { scientific(a) }.apply {
            textSizeSp = 15f; sciKeys[a] = this; if (a == "2nd") lit = second
        }
    } })

    /** One scrolling row of science keys (upright, and in Graph). */
    private fun chipRow(): View {
        val keys = when (mode) {
            "graph" -> listOf("x²", "xʸ", "√x", "sin", "cos", "tan", "ln", "log", "eˣ", "|x|", "π", "e", "(", ")", "1/x", "x!")
            "solve" -> listOf("x²", "xʸ", "√x", "(", ")", "sin", "cos", "tan", "ln", "log", "eˣ", "π", "e", "|x|", "1/x")
            else -> listOf("(", ")", "x²", "xʸ", "√x", "sin", "cos", "tan", "ln", "log", "π", "e", "x!", "∫", "d/dx", "Σ", "x", ",")
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(2), 0, dp(4)) }
        for (k in keys) row.addView(KeyView(this, theme, k, 's') { scientific(k) }.apply { textSizeSp = 15f },
            LinearLayout.LayoutParams(dp(if (k.length > 3) 66 else 54), -1).apply { marginEnd = dp(if (theme.keys == KeyStyle.GRID) 1 else 6) })
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(row, FrameLayout.LayoutParams(-2, -1))
            if (theme.keys == KeyStyle.GRID) setBackgroundColor(theme.padBg)
        }
    }

    /** Keys in rows, spaced the theme's way (hairline grid, panel, or gaps). */
    private fun grid(rows: List<List<KeyView>>): View {
        val t = theme
        val g = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val gap = if (t.keys == KeyStyle.GRID) 0 else dp((t.gap / 2).toInt())
        val line = if (t.keys == KeyStyle.GRID) 1 else 0
        if (t.keys == KeyStyle.GRID) { g.setBackgroundColor(t.padBg); g.setPadding(0, line, 0, 0) }
        if (t.padBg != 0 && t.keys != KeyStyle.GRID) {
            g.background = GradientDrawable().apply { setColor(t.padBg); cornerRadius = dpf(18f) }
            g.setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        for ((ri, r) in rows.withIndex()) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((ci, k) in r.withIndex()) row.addView(k, LinearLayout.LayoutParams(0, -1, 1f).apply {
                setMargins(if (ci == 0) 0 else gap + line, gap, gap, gap)
            })
            g.addView(row, LinearLayout.LayoutParams(-1, 0, 1f).apply { if (ri > 0) topMargin = line })
        }
        return g
    }

    private fun basic(k: String) = key {
        error = null
        val e = cur
        when (k) {
            "AC" -> { e.clear(); if (mode == "solve") solveNote = null }
            "( )" -> e.bracket()
            "%" -> e.post("%")
            "x" -> e.x()
            "÷", "×", "−", "+" -> e.op(k)
            "±" -> e.negate()
            "=" -> if (mode == "solve") { if ("=" in e.tokens) solve() else e.equation() } else equals()
            "↵" -> activeFn = (activeFn + 1) % 3
            else -> { e.digit(k); if (mode == "solve") solveNote = null }
        }
    }

    private fun scientific(k: String) {
        if (k == "2nd") { second = !second; tapFeel(); relabel(); return }
        if (k == "DEG") { toggleDeg(); return }
        key {
            error = null
            val e = cur
            val s2 = second
            when (k) {
                "(" -> e.open()
                ")" -> e.close()
                "," -> e.comma()
                "x" -> e.x()
                "mod", "nCr", "nPr" -> e.op(k)
                "Ans" -> e.func("Ans")
                "sin", "cos", "tan", "sinh", "cosh", "tanh" -> e.func(k + (if (s2) "⁻¹" else "") + "(")
                "ln" -> e.func(if (s2) "log₂(" else "ln(")
                "log" -> e.func("log(")
                "√x" -> if (s2) e.op("ʸ√") else e.func("√(")
                "∛x" -> e.func("∛(")
                "eˣ" -> { if (s2) e.value("2") else e.func("e"); e.op("^"); e.open() }
                "10ˣ" -> { e.value("10"); e.op("^"); e.open() }
                "x²" -> e.post("²")
                "x³" -> e.post("³")
                "xʸ" -> e.op("^")
                "1/x" -> e.post("⁻¹")
                "x!" -> e.post("!")
                "|x|" -> e.func("abs(")
                "π" -> e.func("π")
                "e" -> e.func("e")
                "EE" -> e.exp()
                "Rand" -> e.func("Rand")
                // ∫(f, from, to), d/dx(f, at), Σ(f, from, to): f is written with x
                "∫" -> e.func("∫(")
                "d/dx" -> e.func("d/dx(")
                "Σ" -> e.func("Σ(")
            }
            if (mode == "solve") solveNote = null
            if (second) { second = false; relabel() }
        }
    }

    private fun relabel() {
        for (r in sci) for ((a, b) in r) sciKeys[a]?.let { v ->
            if (a == "DEG") return@let
            v.label = if (second) b else a; v.contentDescription = v.label
            if (a == "2nd") v.lit = second
            v.invalidate()
        }
    }

    private fun toggleDeg() {
        calc.degrees = !calc.degrees
        tapFeel(); build()
    }

    private fun tapFeel() = root.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

    private fun key(f: () -> Unit) { f(); refresh() }

    private fun equals() {
        if (entry.tokens.isEmpty() || entry.done) return
        try {
            val v = calc.evaluate(entry.tokens)
            lastSum = entry.display()
            addHistory(lastSum, v)
            calc.ans = v
            val s = Calc.format(v, group = false)
            entry.set(if (s.startsWith("−")) listOf("−", s.drop(1)) else listOf(s))
            entry.done = true
        } catch (e: Calc.Err) { error = e.message }
        catch (e: Exception) { error = "Error" }
    }

    private fun solve() {
        try {
            val xs = calc.solve(solveEntry.tokens)
            solveNote = xs.joinToString("   ·   ") { "x = " + Calc.format(it) }
            solveError = false
        } catch (e: Calc.Err) { solveNote = e.message; solveError = true }
        catch (e: Exception) { solveNote = "Couldn't solve that"; solveError = true }
    }

    // ---------------------------------------------------------------- screen

    private fun refresh() {
        val st = if (calc.degrees) "DEG" else "RAD"
        when (mode) {
            "graph" -> {
                graph?.funcs = fns.map { it.tokens.toList() }
                graph?.active = activeFn
                fnRows.forEachIndexed { i, v ->
                    val c = theme.curves[i % theme.curves.size]
                    v.text = "y${"₁₂₃"[i]} = " + fns[i].display().ifEmpty { "…" }
                    v.setTextColor(if (fns[i].tokens.isEmpty()) theme.sub else theme.text)
                    v.background = GradientDrawable().apply {
                        cornerRadius = dpf(if (theme.radius < 4) 0f else 12f)
                        setColor(if (i == activeFn) (c and 0x00FFFFFF) or 0x24000000 else Color.TRANSPARENT)
                        setStroke(dp(if (i == activeFn) 2 else 1), if (i == activeFn) c else (theme.sub and 0x00FFFFFF) or 0x33000000)
                    }
                    v.setCompoundDrawablesRelative(GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); setSize(dp(10), dp(10)); setBounds(0, 0, dp(10), dp(10)) }, null, null, null)
                    v.compoundDrawablePadding = dp(10)
                }
            }
            "solve" -> display?.screen = Screen(
                main = solveEntry.display().ifEmpty { "x² − 5x + 6 = 0" },
                note = solveNote ?: if (solveEntry.tokens.isEmpty()) "Type an equation with x, then = and = again" else if ("=" in solveEntry.tokens) "Press = to solve" else "Press = for the equals sign",
                error = solveError && solveNote != null, tokens = solveEntry.tokens, status = st)
            else -> {
                val hist = history().take(8).map { (x, v) -> x to Calc.format(v) }
                display?.screen = when {
                    error != null -> Screen(main = entry.display().ifEmpty { "0" }, note = error, error = true, tokens = entry.tokens, history = hist, status = st)
                    entry.done -> Screen(top = lastSum, main = entry.display(), isAnswer = true, history = hist, status = st)
                    else -> {
                        val live = if (entry.tokens.size < 2) null else try { Calc.format(calc.evaluate(entry.tokens)) } catch (e: Exception) { null }
                        Screen(main = entry.display().ifEmpty { "0" }, note = live, tokens = entry.tokens, history = hist, status = st)
                    }
                }
            }
        }
    }

    private fun copyResult() {
        val v = when (mode) { "solve" -> solveNote ?: solveEntry.display(); else -> entry.display().replace(" ", "") }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Suma", v.replace('−', '-')))
        root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        Toast.makeText(this, "Copied $v", Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------- history

    private fun history(): MutableList<Pair<String, Double>> = try {
        val a = JSONArray(prefs.getString("history", "[]"))
        MutableList(a.length()) { a.getJSONObject(it).let { o -> o.getString("x") to o.getDouble("v") } }
    } catch (e: Exception) { mutableListOf() }

    private fun addHistory(expr: String, v: Double) {
        val h = history(); h.add(0, expr to v)
        val a = JSONArray(); h.take(100).forEach { (x, y) -> a.put(JSONObject().put("x", x).put("v", y)) }
        prefs.edit().putString("history", a.toString()).apply()
    }

    private fun sheet(title: String, body: View, actions: List<Pair<String, () -> Unit>> = emptyList()): FrameLayout {
        val t = theme
        val sheet = FrameLayout(this).apply { setBackgroundColor(0xCC000000.toInt()); isClickable = true }
        val panel = if (t.dark) mix(t.bg, Color.WHITE, 0.06f) else mix(t.bg, Color.WHITE, 0.5f)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(16)); background = GradientDrawable().apply { setColor(panel); cornerRadius = dpf(22f) } }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(text(title, 20f, t.text, t.face(this, 700)), LinearLayout.LayoutParams(0, -2, 1f))
        for ((label, act) in actions) head.addView(text(label, 15f, if (!t.dark && t.accent == 0xFFFFD23F.toInt()) t.text else t.accent, t.face(this, 600)).apply { setPadding(dp(12), dp(8), dp(12), dp(8)); setOnClickListener { act() } })
        head.addView(text("Done", 15f, t.text, t.face(this, 600)).apply { setPadding(dp(12), dp(8), dp(4), dp(8)); setOnClickListener { root.removeView(sheet) } })
        col.addView(head)
        col.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        sheet.addView(col, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dp(10), dp(10), dp(10), dp(10)) })
        sheet.setOnClickListener { root.removeView(sheet) }
        root.addView(sheet, FrameLayout.LayoutParams(-1, -1))
        return sheet
    }

    private fun showHistory() {
        val t = theme
        val h = history()
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var sh: FrameLayout? = null
        if (h.isEmpty()) list.addView(text("Your sums will be listed here.", 15f, t.sub, t.face(this, 400)).apply { setPadding(0, dp(24), 0, dp(24)) })
        for ((x, v) in h) {
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.END; setPadding(dp(4), dp(12), dp(4), dp(12))
                background = RippleDrawable(ColorStateList.valueOf(0x22888888), null, null)
                addView(text(x, 15f, t.sub, t.face(this@SumaActivity, 400)).apply { gravity = Gravity.END })
                addView(text("= " + Calc.format(v), 22f, t.text, t.face(this@SumaActivity, 500)).apply { gravity = Gravity.END })
                // tap: use the answer in the sum you're typing
                setOnClickListener {
                    sh?.let { root.removeView(it) }
                    val s = Calc.format(v, false)
                    if (entry.done) entry.clear()
                    entry.value(s.removePrefix("−")); if (s.startsWith("−")) entry.tokens.add(entry.tokens.size - 1, "−")
                    error = null; refresh()
                }
            })
            list.addView(View(this).apply { setBackgroundColor((t.sub and 0x00FFFFFF) or 0x22000000) }, LinearLayout.LayoutParams(-1, 1))
        }
        sh = sheet("History", ScrollView(this).apply { addView(list) },
            if (h.isEmpty()) emptyList() else listOf("Clear" to { prefs.edit().remove("history").apply(); sh?.let { root.removeView(it) }; Unit }))
    }

    /** Seven looks, each shown with its own display and a few of its keys. */
    private fun showThemes() {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, 0) }
        var sh: FrameLayout? = null
        fun pick(th: Theme) { theme = th; tapFeel(); sh?.let { root.removeView(it) }; build() }
        val perRow = if (sideways) 4 else 2
        Theme.ALL.chunked(perRow).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (th in chunk) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(12), dp(12), dp(10))
                    val ring = if (th.id == theme.id) (if (theme.accent == th.bg) th.text else theme.accent) else 0x33888888
                    background = GradientDrawable().apply { setColor(th.bg); cornerRadius = dpf(18f); setStroke(dp(if (th.id == theme.id) 3 else 1), ring) }
                    val sample = DisplayView(this@SumaActivity, th).apply { screen = Screen(main = "153.6", isAnswer = true, top = "1 280 × 12%", history = listOf("1 280 × 12%" to "153.6", "48 × 3.5" to "168")) }
                    addView(sample, LinearLayout.LayoutParams(-1, dp(96)))
                    val keys = LinearLayout(this@SumaActivity).apply { orientation = LinearLayout.HORIZONTAL }
                    for ((k, kind) in listOf("7" to 'n', "×" to 'o', "=" to 'e')) keys.addView(KeyView(this@SumaActivity, th, k, kind) { pick(th) }.apply { textSizeSp = 18f },
                        LinearLayout.LayoutParams(0, dp(50), 1f).apply { setMargins(dp(if (th.keys == KeyStyle.GRID) 0 else 2), dp(4), dp(if (th.keys == KeyStyle.GRID) 1 else 2), 0) })
                    if (th.keys == KeyStyle.GRID) keys.setBackgroundColor(th.padBg)
                    addView(keys)
                    addView(text(th.name, 14f, th.text, th.face(this@SumaActivity, 600)).apply { setPadding(dp(2), dp(10), 0, 0) })
                    setOnClickListener { pick(th) }
                }
                row.addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
            }
            repeat(perRow - chunk.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            grid.addView(row)
        }
        sh = sheet("Themes", ScrollView(this).apply { addView(grid) })
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (root.childCount > 1) root.removeViewAt(root.childCount - 1)
        else if (mode != "calc") { mode = "calc"; build() }
        else super.onBackPressed()
    }

    // ---------------------------------------------------------------- views

    private fun text(s: String, size: Float, color: Int, face: Typeface) = TextView(this).apply {
        text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, size); setTextColor(color); typeface = face; includeFontPadding = false
    }

    /** An icon button: "history" (lines of sums) or "theme" (a palette), drawn in a 24-unit box. */
    private fun icon(kind: String, desc: String, onClick: () -> Unit): View {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND; color = theme.sub
        }
        return object : View(this) {
            override fun onDraw(c: android.graphics.Canvas) {
                val s = minOf(width, height) * 0.55f / 24f
                c.save(); c.translate((width - 24 * s) / 2, (height - 24 * s) / 2); c.scale(s, s)
                if (kind == "history") { c.drawLine(4f, 7f, 16f, 7f, paint); c.drawLine(4f, 12f, 20f, 12f, paint); c.drawLine(4f, 17f, 12f, 17f, paint) }
                else {
                    c.drawCircle(12f, 12f, 9f, paint)
                    paint.style = android.graphics.Paint.Style.FILL
                    c.drawCircle(8f, 9.5f, 1.6f, paint); c.drawCircle(12.5f, 7.5f, 1.6f, paint); c.drawCircle(16f, 10.5f, 1.6f, paint)
                    paint.style = android.graphics.Paint.Style.STROKE
                    c.drawCircle(13f, 16f, 2.2f, paint)
                }
                c.restore()
            }
        }.apply {
            contentDescription = desc; isClickable = true
            background = RippleDrawable(ColorStateList.valueOf(0x33888888), null, GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dpf(21f) })
            setOnClickListener { onClick() }
        }
    }

    private fun mix(a: Int, b: Int, k: Float): Int {
        fun ch(s: Int) = (((a shr s) and 255) * (1 - k) + ((b shr s) and 255) * k).toInt() shl s
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }

    // ================================================================ tests and demo

    /** Sample content for screenshots: a sum, two curves, an equation. */
    private fun demo() {
        entry.clear(); "1280".forEach { entry.digit(it.toString()) }; entry.op("×"); "12".forEach { entry.digit(it.toString()) }; entry.post("%")
        fns[0].set(listOf("sin(", "x", ")", "×", "x")); fns[1].set(listOf("x", "²", "÷", "4", "−", "2")); fns[2].clear()
        calc.degrees = false
        solveEntry.set(listOf("x", "³", "−", "6", "x", "²", "+", "11", "x", "−", "6", "=", "0"))
        if (mode == "solve") solve()
        if (intent?.hasExtra("answer") == true) equals()
    }

    private fun selfTest() {
        val c = Calc()
        val sb = StringBuilder()
        fun chk(name: String, got: String, want: String) { sb.append(if (got == want) "ok  " else "BAD ").append(name).append(" = ").append(got).append(if (got == want) "" else "   (want $want)").append('\n') }
        fun ev(t: List<String>) = try { Calc.format(c.evaluate(t)) } catch (e: Calc.Err) { e.message ?: "?" }
        fun sv(t: List<String>) = try { c.solve(t).joinToString(", ") { Calc.format(it) } } catch (e: Calc.Err) { e.message ?: "?" }
        chk("0.1+0.2", ev(listOf("0.1", "+", "0.2")), "0.3")
        chk("200+10%", ev(listOf("200", "+", "10", "%")), "220")
        chk("2^3^2", ev(listOf("2", "^", "3", "^", "2")), "512")
        chk("sin(30)", ev(listOf("sin(", "30", ")")), "0.5")
        chk("∫(x², 0, 3)", ev(listOf("∫(", "x", "²", ",", "0", ",", "3", ")")), "9")
        chk("∫(sin(x), 0, 180) deg", ev(listOf("∫(", "sin(", "x", ")", ",", "0", ",", "180", ")")), Calc.format(360 / Math.PI))
        chk("d/dx(x³, 2)", ev(listOf("d/dx(", "x", "³", ",", "2", ")")), "12")
        chk("Σ(x, 1, 100)", ev(listOf("Σ(", "x", ",", "1", ",", "100", ")")), "5 050")
        chk("Σ(1÷x!, 0, 20)", ev(listOf("Σ(", "1", "÷", "x", "!", ",", "0", ",", "20", ")")), Calc.format(Math.E))
        chk("x²−5x+6=0", sv(listOf("x", "²", "−", "5", "x", "+", "6", "=", "0")), "2, 3")
        chk("x²=2", sv(listOf("x", "²", "=", "2")), "−1.41421356237, 1.41421356237")
        chk("2^x=1024", sv(listOf("2", "^", "x", "=", "1024")), "10")
        chk("x³−6x²+11x−6=0", sv(listOf("x", "³", "−", "6", "x", "²", "+", "11", "x", "−", "6", "=", "0")), "1, 2, 3")
        chk("(x−1)²=0", sv(listOf("(", "x", "−", "1", ")", "²", "=", "0")), "1")
        chk("x²=−1", sv(listOf("x", "²", "=", "−", "1")), "No real solution found")
        chk("ln(x)=1", sv(listOf("ln(", "x", ")", "=", "1")), Calc.format(Math.E))
        chk("3x+4=19", sv(listOf("3", "x", "+", "4", "=", "19")), "5")
        android.util.Log.i("SUMATEST", "\n$sb")
    }
}
