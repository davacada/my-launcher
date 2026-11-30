package com.davacada.cuenta

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/**
 * Cuenta: a calculator for children. Type a sum and see it happen with fruit (or balls, stars, ducks …):
 * groups coming together, fruit being eaten, baskets, sharing on plates, and boxes of ten for big numbers.
 * In Slovenian or English.
 */
class CuentaActivity : Activity() {

    private object C {
        const val BG = 0xFFFFF8EC.toInt()
        const val INK = 0xFF2B2B3A.toInt()
        const val SUB = 0xFF6B6B80.toInt()
        const val NUM = 0xFFFFFFFF.toInt()
        const val PLUS = 0xFF7BD88F.toInt()
        const val MINUS = 0xFF7CC4FF.toInt()
        const val TIMES = 0xFFFFC94A.toInt()
        const val DIV = 0xFFC9A8FF.toInt()
        const val EQ = 0xFFFF7A59.toInt()
        const val CLEAR = 0xFFFFB3C7.toInt()
    }

    private var a = ""          // what's typed, as text (whole numbers only)
    private var b = ""
    private var op: Char? = null
    private var done = false
    private var thingIdx = 0

    private lateinit var root: FrameLayout
    private lateinit var picture: Picture
    private lateinit var sumText: TextView
    private lateinit var sentence: TextView
    private lateinit var scroll: View
    private var anim: ValueAnimator? = null
    private var tts: TextToSpeech? = null
    private var ttsOk = false
    private lateinit var face: Typeface
    private lateinit var bold: Typeface

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float) = v * resources.displayMetrics.density
    private val prefs by lazy { getSharedPreferences("cuenta", Context.MODE_PRIVATE) }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        face = font(500); bold = font(700)
        Words.slovene = intent?.getStringExtra("lang")?.let { it == "sl" } ?: prefs.getBoolean("sl", true)
        thingIdx = prefs.getInt("thing", 0).coerceIn(0, Words.THINGS.size - 1)
        a = prefs.getString("a", "") ?: ""; b = prefs.getString("b", "") ?: ""
        op = prefs.getString("op", null)?.firstOrNull(); done = prefs.getBoolean("done", false)
        intent?.getStringExtra("sum")?.let { demo(it) }
        intent?.getIntExtra("thing", -1)?.takeIf { it >= 0 }?.let { thingIdx = it }
        window.statusBarColor = C.BG; window.navigationBarColor = C.BG
        root = FrameLayout(this).apply { setBackgroundColor(C.BG) }
        setContentView(root)
        // dark icons on the light bars — the new way on Android 11+, the old way on older phones (OnePlus 5, 6 …)
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
            root.setOnApplyWindowInsetsListener { v, ins ->
                val bars = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom); ins
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                (if (Build.VERSION.SDK_INT >= 26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
            if (Build.VERSION.SDK_INT < 26) window.navigationBarColor = Color.BLACK
        }
        build()
        tts = TextToSpeech(this) { st -> ttsOk = st == TextToSpeech.SUCCESS; setVoice() }
    }

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); build() }

    override fun onPause() {
        super.onPause()
        prefs.edit().putBoolean("sl", Words.slovene).putInt("thing", thingIdx).putString("a", a).putString("b", b)
            .putString("op", op?.toString()).putBoolean("done", done).apply()
    }

    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }

    private fun font(w: Int): Typeface = try {
        if (Build.VERSION.SDK_INT >= 26) Typeface.Builder(assets, "fonts/fredoka.ttf").setFontVariationSettings("'wght' $w").build()
        else Typeface.createFromAsset(assets, "fonts/fredoka.ttf")
    } catch (e: Exception) { Typeface.DEFAULT_BOLD }

    private fun setVoice() {
        if (!ttsOk) return
        tts?.language = if (Words.slovene) Locale("sl", "SI") else Locale.UK
    }

    // ---------------------------------------------------------------- layout

    private val sideways get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun build() {
        root.removeAllViews()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(6), dp(14), dp(10)) }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        // top: name, language, what we count. Short screens (OnePlus 5, 6 — 16:9 / 18:9) put it all in one row.
        val screenDp = resources.displayMetrics.heightPixels / resources.displayMetrics.density
        val short = !sideways && screenDp < 800
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val lang = pill(if (Words.slovene) "SL" else "EN", 0xFFFFE6A8.toInt()) {
            Words.slovene = !Words.slovene; setVoice(); build()
        }.apply { contentDescription = Words.s("Jezik: slovenščina", "Language: English") }
        if (short) {
            top.addView(thingRow(), LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(6) })
            top.addView(lang)
            col.addView(top, LinearLayout.LayoutParams(-1, dp(56)))
        } else {
            top.addView(text("Cuenta", 30f, C.EQ, bold), LinearLayout.LayoutParams(0, -2, 1f))
            top.addView(lang)
            col.addView(top, LinearLayout.LayoutParams(-1, dp(48)))
            col.addView(thingRow(), LinearLayout.LayoutParams(-1, dp(58)).apply { topMargin = dp(4) })
        }

        // the sum, its picture, its sentence
        val view = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sumText = text("", if (short) 30f else 36f, C.INK, bold).apply { gravity = Gravity.CENTER; maxLines = 1 }
        view.addView(sumText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        picture = Picture(this, face)
        view.addView(picture, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        val sayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        sentence = text("", if (short) 16f else 19f, C.INK, face).apply { setLineSpacing(0f, 1.15f) }
        sayRow.addView(sentence, LinearLayout.LayoutParams(0, -2, 1f))
        sayRow.addView(pill("🔊", 0xFFDCEBFF.toInt()) { say() }.apply { contentDescription = Words.s("Preberi na glas", "Read it aloud") },
            LinearLayout.LayoutParams(dp(56), dp(48)).apply { marginStart = dp(8) })
        view.addView(sayRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(4) })
        scroll = view

        if (sideways) {
            val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            body.addView(scroll, LinearLayout.LayoutParams(0, -1, 1.3f).apply { marginEnd = dp(14) })
            body.addView(keypad(), LinearLayout.LayoutParams(0, -1, 1f))
            col.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            col.addView(keypad(), LinearLayout.LayoutParams(-1, dp(minOf(286, (screenDp * (if (short) 0.33f else 0.36f)).toInt()))).apply { topMargin = dp(8) })
        }
        show(animate = false)
    }

    private fun thingRow(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        Words.THINGS.forEachIndexed { i, t ->
            row.addView(TextView(this).apply {
                text = t.emoji; setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f); gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (i == thingIdx) 0xFFFFE6A8.toInt() else Color.TRANSPARENT); if (i == thingIdx) setStroke(dp(3), C.EQ) }
                contentDescription = if (Words.slovene) t.sl[0] else t.en.first
                setOnClickListener { thingIdx = i; tap(); build() }
            }, LinearLayout.LayoutParams(dp(54), dp(54)).apply { marginEnd = dp(4) })
        }
        return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    private fun keypad(): View {
        val rows = listOf(
            listOf("7", "8", "9", "÷"),
            listOf("4", "5", "6", "×"),
            listOf("1", "2", "3", "−"),
            listOf("C", "0", "⌫", "+"),
            listOf("🎲", "="))
        val g = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (r in rows) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in r) {
                val color = when (k) { "+" -> C.PLUS; "−" -> C.MINUS; "×" -> C.TIMES; "÷" -> C.DIV; "=" -> C.EQ; "C" -> C.CLEAR; "🎲" -> 0xFFDCEBFF.toInt(); else -> C.NUM }
                val sign = k in setOf("+", "−", "×", "÷", "=")
                val key = text(k, if (k.length == 1 && k[0].isDigit()) 32f else if (sign) 34f else 28f, if (k == "=") Color.WHITE else C.INK,
                    if (sign) Typeface.DEFAULT_BOLD else bold).apply {
                    gravity = Gravity.CENTER
                    background = RippleDrawable(ColorStateList.valueOf(0x33000000), GradientDrawable().apply {
                        setColor(color); cornerRadius = dpf(22f); setStroke(dp(2), 0x1A000000)
                    }, null)
                    elevation = dpf(2f)
                    contentDescription = when (k) { "C" -> Words.s("Pobriši vse", "Clear"); "⌫" -> Words.s("Pobriši eno", "Delete"); "🎲" -> Words.s("Nov primer", "New example"); else -> k }
                    setOnClickListener { press(k) }
                }
                row.addView(key, LinearLayout.LayoutParams(0, -1, if (k == "=") 3f else 1f).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
            }
            g.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        return g
    }

    // ---------------------------------------------------------------- keys

    private fun press(k: String) {
        tap()
        when (k) {
            "C" -> { a = ""; b = ""; op = null; done = false }
            "⌫" -> when { done -> done = false; b.isNotEmpty() -> b = b.dropLast(1); op != null -> op = null; else -> a = a.dropLast(1) }
            "+", "−", "×", "÷" -> {
                if (done) { a = result()?.toString() ?: ""; b = ""; done = false }
                if (a.isEmpty()) return
                if (b.isEmpty()) op = k[0]
            }
            "=" -> if (a.isNotEmpty() && op != null && b.isNotEmpty()) { done = true; show(animate = true); return }
            "🎲" -> { example(); show(animate = true); return }
            else -> {
                if (done) { a = ""; b = ""; op = null; done = false }
                if (op == null) { if (a.length < 3) a = (a + k).trimStart('0').ifEmpty { "0" } }
                else if (b.length < 3) b = (b + k).trimStart('0').ifEmpty { "0" }
            }
        }
        show(animate = false)
    }

    /** A sum that draws nicely, picked at random. */
    private fun example() {
        val rnd = java.util.Random()
        when (rnd.nextInt(5)) {
            0 -> { val x = 1 + rnd.nextInt(9); val y = 1 + rnd.nextInt(9); a = "$x"; b = "$y"; op = '+' }
            1 -> { val x = 5 + rnd.nextInt(12); val y = 1 + rnd.nextInt(x); a = "$x"; b = "$y"; op = '−' }
            2 -> { val x = 2 + rnd.nextInt(4); val y = 2 + rnd.nextInt(5); a = "$x"; b = "$y"; op = '×' }
            3 -> { val y = 2 + rnd.nextInt(4); val q = 1 + rnd.nextInt(5); val r = if (rnd.nextBoolean()) 0 else rnd.nextInt(y); a = "${y * q + r}"; b = "$y"; op = '÷' }
            else -> { val x = 20 + rnd.nextInt(80); val y = 10 + rnd.nextInt(60); a = "$x"; b = "$y"; op = '+' }
        }
        thingIdx = rnd.nextInt(Words.THINGS.size)
        done = true
        build()
    }

    private fun demo(s: String) {
        val m = Regex("""(\d+)([+−×÷])(\d+)""").find(s.replace(" ", "")) ?: return
        a = m.groupValues[1]; op = m.groupValues[2][0]; b = m.groupValues[3]; done = true
    }

    private fun result(): Int? {
        val x = a.toIntOrNull() ?: return null; val y = b.toIntOrNull() ?: return null
        return when (op) { '+' -> x + y; '−' -> if (y > x) null else x - y; '×' -> x * y; '÷' -> if (y == 0) null else x / y; else -> null }
    }

    private fun tap() = root.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

    // ---------------------------------------------------------------- showing it

    private fun show(animate: Boolean) {
        val t = Words.THINGS[thingIdx]
        val x = a.toIntOrNull(); val y = b.toIntOrNull()
        picture.thing = t; picture.a = x; picture.b = y; picture.op = op; picture.done = done
        val o = op?.toString() ?: ""
        sumText.text = when {
            x == null -> "?"
            done -> "$x $o $y = " + when (op) {
                '÷' -> if (y == 0) "?" else "${x / y!!}" + (if (x % y != 0) Words.s(" ost. ", " r ") + "${x % y}" else "")
                '−' -> if (y!! > x) "?" else "${x - y}"
                else -> "${result()}"
            }
            else -> "$x $o ${b}".trim()
        }
        sentence.text = when {
            x == null -> Words.typeSum
            !done -> Words.typeSum.takeIf { op == null || y == null } ?: Words.s("Pritisni =", "Press =")
            op == '+' -> Words.add(x, y!!, t) + if (x + y > 20) "\n" + Words.places(x + y) + "." else ""
            op == '−' -> if (y!! > x) Words.notEnough else Words.sub(x, y, t)
            op == '×' -> Words.mul(x, y!!, t)
            op == '÷' -> if (y == 0) Words.noPlates else Words.div(x, y!!, t)
            else -> ""
        }
        sentence.setTextColor(if (done && ((op == '−' && y!! > x!!) || (op == '÷' && y == 0))) C.EQ else C.INK)
        anim?.cancel()
        picture.refresh()
        if (animate && done) {
            picture.progress = 0f
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = when (op) { '÷' -> 1800L; '×' -> 1400L; '−' -> 1300L; else -> 1000L }
                interpolator = DecelerateInterpolator(1.2f)
                addUpdateListener { picture.progress = it.animatedValue as Float }
                start()
            }
        } else picture.progress = 1f
    }

    private fun say() {
        if (!ttsOk) { android.widget.Toast.makeText(this, Words.s("Branje na glas ni na voljo na tem telefonu.", "Reading aloud isn't available on this phone."), android.widget.Toast.LENGTH_SHORT).show(); return }
        val s = (sumText.text.toString() + ". " + sentence.text).replace("×", Words.s(" krat ", " times ")).replace("÷", Words.s(" deljeno z ", " divided by "))
            .replace("−", Words.s(" minus ", " minus ")).replace("+", Words.s(" plus ", " plus ")).replace("=", Words.s(" je ", " equals "))
        tts?.speak(s, TextToSpeech.QUEUE_FLUSH, null, "sum")
    }

    // ---------------------------------------------------------------- views

    private fun text(s: String, sp: Float, color: Int, f: Typeface) = TextView(this).apply {
        text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color); typeface = f; includeFontPadding = false
    }

    private fun pill(s: String, color: Int, onClick: () -> Unit) = text(s, 20f, C.INK, bold).apply {
        gravity = Gravity.CENTER; setPadding(dp(16), dp(8), dp(16), dp(8))
        background = RippleDrawable(ColorStateList.valueOf(0x33000000), GradientDrawable().apply { setColor(color); cornerRadius = dpf(24f) }, null)
        setOnClickListener { onClick() }
    }
}
