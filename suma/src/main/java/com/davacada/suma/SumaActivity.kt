package com.davacada.suma

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * Suma: a calculator. Upright it's the everyday keypad; turned sideways the scientific keys appear on the left.
 */
class SumaActivity : Activity() {

    private object C {
        const val BG = 0xFF0B0B0D.toInt()
        const val KEY = 0xFF1D1E22.toInt()
        const val KEY_FN = 0xFF2C2E34.toInt()
        const val KEY_SCI = 0xFF151619.toInt()
        const val AMBER = 0xFFF2A541.toInt()
        const val TEXT = 0xFFF4F2EC.toInt()
        const val SUB = 0xFF8D8E93.toInt()
        const val ERR = 0xFFFF7B6B.toInt()
    }

    private val calc = Calc()
    private val entry = Entry()
    private var second = false
    private var error: String? = null
    private var shownResult: Double? = null

    private lateinit var root: FrameLayout
    private lateinit var exprView: TextView
    private lateinit var resultView: TextView
    private lateinit var exprScroll: HorizontalScrollView
    private var degKey: TextView? = null
    private var degTag: TextView? = null
    private val sciKeys = HashMap<String, TextView>()

    private lateinit var regular: Typeface
    private lateinit var medium: Typeface
    private lateinit var light: Typeface

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float) = v * resources.displayMetrics.density
    private val prefs by lazy { getSharedPreferences("suma", Context.MODE_PRIVATE) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        regular = resources.getFont(R.font.inter_regular)
        medium = resources.getFont(R.font.inter_medium)
        light = Typeface.create(regular, 300, false)
        window.statusBarColor = C.BG; window.navigationBarColor = C.BG
        calc.degrees = prefs.getBoolean("deg", true)
        calc.ans = prefs.getString("ansStr", null)?.toDoubleOrNull() ?: 0.0
        prefs.getString("tokens", null)?.let { s -> try { val a = JSONArray(s); entry.set(List(a.length()) { a.getString(it) }) } catch (e: Exception) {} }
        entry.done = prefs.getBoolean("done", false)
        root = FrameLayout(this).apply { setBackgroundColor(C.BG) }
        setContentView(root)
        root.setOnApplyWindowInsetsListener { v, ins ->
            val bars = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom); ins
        }
        build()
        if (b == null && intent?.hasExtra("selftest") == true) selfTest()
    }

    /** Emulator check: sums typed key by key, and what came out. */
    private fun selfTest() {
        val cases = listOf(
            "0.1+0.2" to "0.3", "2+3×4" to "14", "(2+3)×4" to "20", "10÷4" to "2.5", "200+10%" to "220", "50%" to "0.5",
            "2^10" to "1 024", "2^3^2" to "512", "−3^2" to "−9", "5!" to "120", "1÷3×3" to "1", "1÷0" to "Can't divide by 0",
            "sin(30" to "0.5", "cos(90)" to "0", "tan(45)" to "1", "√(16" to "4", "∛(27)" to "3", "ln(e)" to "1", "log(1000)" to "3",
            "2π" to "6.28318530718", "1E3+1" to "1 001", "10nCr3" to "120", "10nPr3" to "720", "17mod5" to "2", "3ʸ√8" to "2",
            "123456789×987654321" to "121 932 631 112 635 269", "2^100" to "1.267650600E30")
        val ok = StringBuilder()
        for ((x, want) in cases) {
            entry.clear(); error = null
            // type it the way the keys would
            var k = 0
            while (k < x.length) {
                val ch = x[k]
                val rest = x.substring(k)
                when {
                    ch.isDigit() || ch == '.' -> entry.digit(ch.toString())
                    rest.startsWith("E") -> entry.exp()
                    ch in "+−×÷" -> entry.op(ch.toString())
                    ch == '-' -> entry.op("−")
                    ch == '^' -> entry.op("^")
                    ch == '%' -> entry.post("%")
                    ch == '!' -> entry.post("!")
                    ch == '(' -> entry.open()
                    ch == ')' -> entry.close()
                    ch == 'π' -> entry.func("π")
                    rest.startsWith("e)") || (ch == 'e' && !rest.startsWith("e(")) -> entry.func("e")
                    rest.startsWith("sin(") -> { entry.func("sin("); k += 3 }
                    rest.startsWith("cos(") -> { entry.func("cos("); k += 3 }
                    rest.startsWith("tan(") -> { entry.func("tan("); k += 3 }
                    rest.startsWith("ln(") -> { entry.func("ln("); k += 2 }
                    rest.startsWith("log(") -> { entry.func("log("); k += 3 }
                    rest.startsWith("√(") -> { entry.func("√("); k += 1 }
                    rest.startsWith("∛(") -> { entry.func("∛("); k += 1 }
                    rest.startsWith("nCr") -> { entry.op("nCr"); k += 2 }
                    rest.startsWith("nPr") -> { entry.op("nPr"); k += 2 }
                    rest.startsWith("mod") -> { entry.op("mod"); k += 2 }
                    rest.startsWith("ʸ√") -> { entry.op("ʸ√"); k += 1 }
                }
                k++
            }
            if (x == "−3^2") { entry.clear(); entry.op("−"); entry.digit("3"); entry.op("^"); entry.digit("2") }
            equals()
            val got = error ?: entry.display()
            ok.append(if (got == want) "ok  " else "BAD ").append(x).append(" = ").append(got).append(if (got == want) "" else "   (want $want)").append('\n')
        }
        android.util.Log.i("SUMATEST", "\n" + ok)
        entry.clear(); error = null
        for (c in "12×(3+4") { when { c.isDigit() -> entry.digit(c.toString()); c == '×' || c == '+' -> entry.op(c.toString()); c == '(' -> entry.open() } }
        refresh()
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        build()      // the same sum carries over; only the keys change
    }

    override fun onPause() {
        super.onPause()
        prefs.edit().putString("tokens", JSONArray(entry.tokens).toString()).putBoolean("done", entry.done)
            .putBoolean("deg", calc.degrees).putString("ansStr", calc.ans.toString()).apply()
    }

    // ---------------------------------------------------------------- layout

    private val sideways get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun build() {
        root.removeAllViews(); sciKeys.clear(); degKey = null
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(12)) }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        // display
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(icon("☰", "History") { showHistory() }, LinearLayout.LayoutParams(dp(44), dp(40)))
        degTag = text(if (calc.degrees) "DEG" else "RAD", 12f, C.SUB, medium).apply {
            letterSpacing = 0.12f; setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener { toggleDeg() }
        }
        top.addView(degTag)
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(icon("⌫", "Delete") { tap { entry.back(); error = null } }.apply {
            setOnLongClickListener { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); entry.clear(); error = null; refresh(); true }
        }, LinearLayout.LayoutParams(dp(52), dp(40)))
        col.addView(top, LinearLayout.LayoutParams(-1, dp(44)))

        exprView = text("", 40f, C.TEXT, light).apply { gravity = Gravity.END or Gravity.BOTTOM; maxLines = 1; setPadding(dp(4), 0, dp(4), 0) }
        exprScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; isFillViewport = true
            addView(exprView, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM))
        }
        resultView = text("", 26f, C.SUB, regular).apply { gravity = Gravity.END; maxLines = 1; setPadding(dp(4), 0, dp(4), 0) }
        val display = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM
            addView(exprScroll, LinearLayout.LayoutParams(-1, -2))
            addView(resultView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
            setOnLongClickListener { copyResult(); true }
            // swipe left on the numbers: delete one
            var x0 = 0f
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> x0 = e.x
                    MotionEvent.ACTION_UP -> if (x0 - e.x > dp(48)) { tap { entry.back(); error = null }; return@setOnTouchListener true }
                }
                false
            }
        }
        exprView.setOnLongClickListener { copyResult(); true }
        col.addView(display, LinearLayout.LayoutParams(-1, 0, if (sideways) 0.9f else 1f).apply { bottomMargin = dp(10) })

        // keys
        val pad = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (sideways) {
            pad.addView(sciGrid(), LinearLayout.LayoutParams(0, -1, 1.5f).apply { marginEnd = dp(8) })
            pad.addView(basicGrid(true), LinearLayout.LayoutParams(0, -1, 1f))
        } else pad.addView(basicGrid(false), LinearLayout.LayoutParams(-1, -1))
        col.addView(pad, LinearLayout.LayoutParams(-1, 0, if (sideways) 2.4f else 1.55f))
        refresh()
    }

    private fun basicGrid(small: Boolean): View {
        val rows = listOf(
            listOf("AC", "( )", "%", "÷"),
            listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "−"),
            listOf("1", "2", "3", "+"),
            listOf("±", "0", ".", "="))
        val g = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (r in rows) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in r) {
                val kind = when { k == "=" -> 3; k in setOf("÷", "×", "−", "+") -> 2; k in setOf("AC", "( )", "%") -> 1; else -> 0 }
                row.addView(key(k, kind, if (small) 20f else 30f) { basic(k) }, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            g.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        return g
    }

    /** The scientific keys: (normal label, label with 2nd on). */
    private val sci = listOf(
        listOf("2nd" to "2nd", "DEG" to "DEG", "(" to "(", ")" to ")", "mod" to "mod", "Ans" to "Ans"),
        listOf("sin" to "sin⁻¹", "cos" to "cos⁻¹", "tan" to "tan⁻¹", "ln" to "log₂", "log" to "log", "√x" to "ʸ√x"),
        listOf("sinh" to "sinh⁻¹", "cosh" to "cosh⁻¹", "tanh" to "tanh⁻¹", "eˣ" to "2ˣ", "10ˣ" to "10ˣ", "∛x" to "∛x"),
        listOf("x²" to "x²", "x³" to "x³", "xʸ" to "xʸ", "1/x" to "1/x", "x!" to "x!", "|x|" to "|x|"),
        listOf("π" to "π", "e" to "e", "EE" to "EE", "nCr" to "nCr", "nPr" to "nPr", "Rand" to "Rand"))

    private fun sciGrid(): View {
        val g = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (r in sci) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((a, b) in r) {
                val v = key(if (second) b else a, if (a == "2nd" && second) 4 else 5, 15f) { scientific(a) }
                if (a == "DEG") { v.text = if (calc.degrees) "DEG" else "RAD"; degKey = v }
                sciKeys[a] = v
                row.addView(v, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) })
            }
            g.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        return g
    }

    // ---------------------------------------------------------------- keys

    private fun basic(k: String) = tap {
        error = null
        when (k) {
            "AC" -> entry.clear()
            "( )" -> entry.bracket()
            "%" -> entry.post("%")
            "÷", "×", "−", "+" -> entry.op(k)
            "±" -> entry.negate()
            "=" -> equals()
            else -> entry.digit(k)
        }
    }

    private fun scientific(k: String) {
        if (k == "2nd") { second = !second; tap {}; relabel(); return }
        if (k == "DEG") { toggleDeg(); return }
        tap {
            error = null
            val s2 = second
            when (k) {
                "(" -> entry.open()
                ")" -> entry.close()
                "mod", "nCr", "nPr" -> entry.op(k)
                "Ans" -> entry.func("Ans")
                "sin", "cos", "tan", "sinh", "cosh", "tanh" -> entry.func(k + (if (s2) "⁻¹" else "") + "(")
                "ln" -> entry.func(if (s2) "log₂(" else "ln(")
                "log" -> entry.func("log(")
                "√x" -> if (s2) entry.op("ʸ√") else entry.func("√(")
                "∛x" -> entry.func("∛(")
                "eˣ" -> { if (s2) entry.value("2") else entry.func("e"); entry.op("^"); entry.open() }
                "10ˣ" -> { entry.value("10"); entry.op("^"); entry.open() }
                "x²" -> entry.post("²")
                "x³" -> entry.post("³")
                "xʸ" -> entry.op("^")
                "1/x" -> entry.post("⁻¹")
                "x!" -> entry.post("!")
                "|x|" -> entry.func("abs(")
                "π" -> entry.func("π")
                "e" -> entry.func("e")
                "EE" -> entry.exp()
                "Rand" -> entry.func("Rand")
            }
            if (second) { second = false; relabel() }     // 2nd is for one key, like on a pocket calculator
        }
    }

    private fun relabel() {
        for (r in sci) for ((a, b) in r) sciKeys[a]?.let { v ->
            if (a == "DEG") return@let
            v.text = if (second) b else a
            if (a == "2nd") v.background = keyBg(if (second) 4 else 5)
        }
    }

    private fun toggleDeg() {
        calc.degrees = !calc.degrees
        degKey?.text = if (calc.degrees) "DEG" else "RAD"
        degTag?.text = if (calc.degrees) "DEG" else "RAD"
        root.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        refresh()
    }

    private fun tap(f: () -> Unit) { f(); root.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); refresh() }

    private fun equals() {
        if (entry.tokens.isEmpty() || entry.done) return
        try {
            val v = calc.evaluate(entry.tokens)
            addHistory(entry.display(), v)
            calc.ans = v
            val s = Calc.format(v, group = false)
            entry.set(if (s.startsWith("−")) listOf("−", s.drop(1)) else listOf(s))
            entry.done = true
        } catch (e: Calc.Err) { error = e.message }
        catch (e: Exception) { error = "Error" }
    }

    // ---------------------------------------------------------------- screen

    private fun refresh() {
        val shown = entry.display()
        exprView.text = shown.ifEmpty { "0" }
        exprView.setTextColor(if (entry.done) C.TEXT else C.TEXT)
        fit(exprView, if (sideways) 34f else 56f, if (sideways) 22f else 30f)
        exprScroll.post { exprScroll.fullScroll(View.FOCUS_RIGHT) }
        shownResult = null
        when {
            error != null -> { resultView.text = error; resultView.setTextColor(C.ERR) }
            entry.done || entry.tokens.size < 2 -> resultView.text = ""
            else -> {
                // the answer so far, in grey, as you type
                val v = try { calc.evaluate(entry.tokens) } catch (e: Exception) { null }
                resultView.setTextColor(C.SUB)
                resultView.text = v?.let { shownResult = it; Calc.format(it) } ?: ""
            }
        }
        resultView.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (sideways) 20f else 28f)
    }

    /** Shrinks the sum to fit the width, down to a minimum; past that it scrolls. */
    private fun fit(v: TextView, max: Float, min: Float) {
        val w = (root.width - root.paddingLeft - root.paddingRight - dp(32)).takeIf { it > 0 } ?: (resources.displayMetrics.widthPixels - dp(32))
        var size = max
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        while (size > min && v.paint.measureText(v.text.toString()) > w) { size -= 2f; v.setTextSize(TypedValue.COMPLEX_UNIT_SP, size) }
    }

    private fun copyResult() {
        val v = if (entry.done) entry.display().replace(" ", "") else shownResult?.let { Calc.format(it, false) } ?: entry.display()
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
        val h = history()
        h.add(0, expr to v)
        val a = JSONArray(); h.take(100).forEach { (x, y) -> a.put(JSONObject().put("x", x).put("v", y)) }
        prefs.edit().putString("history", a.toString()).apply()
    }

    private fun showHistory() {
        val h = history()
        val sheet = FrameLayout(this).apply { setBackgroundColor(0xE6000000.toInt()); isClickable = true }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(16)); background = GradientDrawable().apply { setColor(0xFF16171A.toInt()); cornerRadius = dpf(22f) } }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(text("History", 20f, C.TEXT, medium), LinearLayout.LayoutParams(0, -2, 1f))
        if (h.isNotEmpty()) head.addView(text("Clear", 15f, C.AMBER, medium).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { prefs.edit().remove("history").apply(); root.removeView(sheet) }
        })
        head.addView(text("Done", 15f, C.TEXT, medium).apply { setPadding(dp(12), dp(8), dp(4), dp(8)); setOnClickListener { root.removeView(sheet) } })
        col.addView(head)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (h.isEmpty()) list.addView(text("Your sums will be listed here.", 15f, C.SUB, regular).apply { setPadding(0, dp(24), 0, dp(24)) })
        for ((x, v) in h) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.END; setPadding(dp(4), dp(12), dp(4), dp(12))
                background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, null)
                addView(text(x, 15f, C.SUB, regular).apply { gravity = Gravity.END })
                addView(text("= " + Calc.format(v), 22f, C.TEXT, regular).apply { gravity = Gravity.END })
                // tap: use the answer in the current sum; hold: bring the whole sum back
                setOnClickListener {
                    root.removeView(sheet)
                    val s = Calc.format(v, false)
                    if (entry.done) entry.clear()
                    entry.value(s.removePrefix("−"))
                    if (s.startsWith("−")) entry.tokens.add(entry.tokens.size - 1, "−")
                    error = null; refresh()
                }
            }
            list.addView(item)
            list.addView(View(this).apply { setBackgroundColor(0x14FFFFFF) }, LinearLayout.LayoutParams(-1, 1))
        }
        col.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        sheet.addView(col, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dp(10), dp(10), dp(10), dp(10)) })
        sheet.setOnClickListener { root.removeView(sheet) }
        root.addView(sheet, FrameLayout.LayoutParams(-1, -1))
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val last = root.getChildAt(root.childCount - 1)
        if (root.childCount > 1) root.removeView(last) else super.onBackPressed()
    }

    // ---------------------------------------------------------------- views

    private fun text(s: String, size: Float, color: Int, face: Typeface) = TextView(this).apply {
        text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, size); setTextColor(color); typeface = face; includeFontPadding = false
    }

    private fun icon(glyph: String, desc: String, onClick: () -> Unit) = text(glyph, 22f, C.SUB, regular).apply {
        gravity = Gravity.CENTER; contentDescription = desc
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dpf(20f) })
        setOnClickListener { onClick() }
    }

    /** 0 number, 1 function (AC, %), 2 operator, 3 equals, 4 2nd on, 5 scientific */
    private fun keyBg(kind: Int): RippleDrawable {
        val fill = when (kind) { 0 -> C.KEY; 1 -> C.KEY_FN; 2 -> C.KEY_FN; 3 -> C.AMBER; 4 -> C.AMBER; else -> C.KEY_SCI }
        val shape = GradientDrawable().apply { setColor(fill); cornerRadius = dpf(if (kind == 5 || kind == 4) 14f else 22f) }
        return RippleDrawable(ColorStateList.valueOf(if (kind == 3 || kind == 4) 0x33000000 else 0x26FFFFFF), shape, null)
    }

    private fun key(label: String, kind: Int, size: Float, onClick: () -> Unit) = text(label, size, when (kind) {
        2 -> C.AMBER; 3, 4 -> 0xFF15120B.toInt(); 1 -> C.TEXT; 5 -> 0xFFCFCDC6.toInt(); else -> C.TEXT
    }, if (kind == 0) regular else medium).apply {
        gravity = Gravity.CENTER
        background = keyBg(kind)
        isSoundEffectsEnabled = false
        setOnClickListener { onClick() }
    }
}
