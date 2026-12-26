package com.davacada.forma

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.Normalizer
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class FormaActivity : Activity() {
    private lateinit var st: Store
    private lateinit var root: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var nav: LinearLayout
    private lateinit var updater: Updater
    private var tab = 0
    private var foodDate = LocalDate.now()
    private val main = Handler(Looper.getMainLooper())

    private val dp = { v: Int -> (v * resources.displayMetrics.density).roundToInt() }
    private val dpf = { v: Float -> v * resources.displayMetrics.density }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        st = Store(this)
        updater = Updater(this) { if (tab == 3 && workout == null) show(3) }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(C.BG) }
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, dp(4))
            background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply { setColor(C.BG); setStroke(dp(1), C.LINE) }, -dp(3), 0, -dp(3), -dp(3))
        }
        root.addView(nav, LinearLayout.LayoutParams(-1, -2))
        listOf("TODAY", "FOOD", "STATS", "PLAN").forEachIndexed { i, t ->
            nav.addView(TextView(this).apply {
                text = t; gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); letterSpacing = 0.1f
                typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { show(i) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        setContentView(root)
        keepClearOfSystemBars()
        if (intent?.action == Updater.ACTION_INSTALLED) updater.onResult(intent)
        // test hook: adb shell am start ... --ez demo true (fills in sample data once)
        if (intent?.getBooleanExtra("demo", false) == true && !st.profile.done) demo()
        if (!st.profile.done) setup(first = true) else show(intent?.getIntExtra("tab", 0) ?: 0)
    }

    private fun demo() {
        val p = st.profile
        p.done = true; p.equip.addAll(listOf("DB", "BANDS")); p.started = LocalDate.now().minusDays(30).toString()
        var w = 86f
        for (i in 30 downTo 0 step 1) {
            if (i % 3 == 1) continue
            w -= 0.07f
            st.weights[LocalDate.now().minusDays(i.toLong()).toString()] = w + listOf(0.4f, -0.3f, 0.1f, 0.6f, -0.2f)[i % 5]
        }
        val f = Foods.all
        st.day(LocalDate.now()).apply {
            add(f.first { it.name == "Oats" }.entry(60f, 0)); add(f.first { it.name == "Banana" }.entry(120f, 0))
            add(f.first { it.name == "Chicken breast, cooked" }.entry(160f, 1)); add(f.first { it.name == "Rice, cooked" }.entry(200f, 1))
            add(f.first { it.name == "Greek yogurt 0%" }.entry(170f, 3))
        }
        st.workouts.add(WorkoutLog(LocalDate.now().minusDays(2).toString(), "Full body A · gym", 48, 20, 340))
        st.save()
    }

    /**
     * The status bar (clock, icons) and the navigation bar stay clear of any text or button, on every Android
     * version (15+ draws apps under them unless the app keeps the space), and the screen moves up for the keyboard.
     */
    private fun keepClearOfSystemBars() {
        if (android.os.Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        else @Suppress("DEPRECATION") {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        root.setOnApplyWindowInsetsListener { v, ins ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                val ime = ins.getInsets(android.view.WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            } else @Suppress("DEPRECATION") {
                v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
            }
            ins
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Updater.ACTION_INSTALLED) updater.onResult(intent)
    }

    override fun onPause() { st.save(); super.onPause() }

    override fun onBackPressed() {
        when {
            overlay != null -> closeOverlay()
            workout != null -> quitWorkout()
            tab != 0 -> show(0)
            else -> super.onBackPressed()
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun text(s: String, sp: Float = 15f, color: Int = C.TEXT, bold: Boolean = false) = TextView(this).apply {
        text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color)
        if (bold && sp >= 20f) {
            // Track style: big bold text is set in the tall poster type, in capitals.
            typeface = Type.big(this@FormaActivity); isAllCaps = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * 1.25f); setLineSpacing(0f, 0.95f)
        } else if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun label(s: String) = text(s.uppercase(), 11f, C.DIM, true).apply { letterSpacing = 0.12f; setPadding(0, dp(18), 0, dp(8)) }

    private fun round(color: Int, r: Float = 16f, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dpf(minOf(r, 3f)); if (stroke != 0) setStroke(dp(1), stroke)
    }

    /** A section: a ruled line on top, no box (Track style). */
    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply { setStroke(dp(1), C.LINE) }, -dp(3), 0, -dp(3), -dp(3))
        setPadding(0, dp(14), 0, dp(10))
    }

    private fun button(s: String, primary: Boolean = true, onClick: () -> Unit) = TextView(this).apply {
        text = s; gravity = Gravity.CENTER; typeface = Type.big(this@FormaActivity); isAllCaps = true
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f); letterSpacing = 0.04f
        setTextColor(if (primary) C.ACCENT_INK else C.TEXT)
        background = if (primary) round(C.ACCENT, 0f) else round(C.BG, 0f, 0xFF555555.toInt())
        setPadding(dp(16), dp(11), dp(16), dp(11))
        setOnClickListener { onClick() }
    }

    private fun chip(s: String, on: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = s; gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); typeface = Typeface.DEFAULT_BOLD
        isAllCaps = true; letterSpacing = 0.08f
        setTextColor(if (on) C.ACCENT_INK else C.TEXT)
        background = if (on) round(C.ACCENT, 0f) else round(C.BG, 0f, 0xFF444444.toInt())
        setPadding(dp(14), dp(10), dp(14), dp(10))
        setOnClickListener { onClick() }
    }

    private fun row(vararg v: View, gap: Int = 8, weights: Boolean = false) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        v.forEachIndexed { i, c ->
            addView(c, LinearLayout.LayoutParams(if (weights) 0 else -2, -2, if (weights) 1f else 0f).apply { if (i > 0) marginStart = dp(gap) })
        }
    }

    private fun wrapRow(items: List<View>) = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(row(*items.toTypedArray()))
    }

    private fun page(build: LinearLayout.() -> Unit): ScrollView {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(20), dp(18), dp(28)) }
        col.build()
        return ScrollView(this).apply { addView(col); isVerticalScrollBarEnabled = false }
    }

    private fun LinearLayout.gap(h: Int = 12) = addView(View(context), LinearLayout.LayoutParams(1, dp(h)))

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun fmt(f: Float) = if (abs(f - f.roundToInt()) < 0.05f) f.roundToInt().toString() else "%.1f".format(f)

    private fun numberDialog(title: String, start: Float, decimals: Boolean, hint: String = "", done: (Float) -> Unit) {
        val e = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or (if (decimals) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
            setText(if (start > 0) fmt(start) else ""); setSelectAllOnFocus(true); this.hint = hint
            setTextColor(C.TEXT); setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f); gravity = Gravity.CENTER
        }
        val d = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title).setView(FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0); addView(e)
        }).setPositiveButton("OK") { _, _ -> e.text.toString().replace(',', '.').toFloatOrNull()?.let(done) }
            .setNegativeButton("Cancel", null).create()
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.show()
        e.requestFocus()
    }

    // ------------------------------------------------------------------ navigation

    private fun show(t: Int) {
        tab = t
        overlay = null
        nav.visibility = View.VISIBLE
        for (i in 0 until nav.childCount) (nav.getChildAt(i) as TextView).setTextColor(if (i == t) C.TEXT else 0xFF666666.toInt())
        content.removeAllViews()
        content.addView(when (t) { 0 -> todayPage(); 1 -> foodPage(); 2 -> progressPage(); else -> planPage() })
    }

    // ------------------------------------------------------------------ setup

    private fun setup(first: Boolean) {
        nav.visibility = View.GONE
        content.removeAllViews()
        val p = st.profile
        lateinit var refresh: () -> Unit
        val holder = FrameLayout(this)
        refresh = {
            holder.removeAllViews()
            holder.addView(page {
                addView(text(if (first) "Welcome to Forma" else "Your details", 28f, bold = true))
                addView(text("A plan for home and the gym, built around you, and food tracking to match. Takes a minute.", 15f, C.DIM).apply { setPadding(0, dp(6), 0, 0) })

                fun stepper(name: String, value: String, minus: () -> Unit, plus: () -> Unit, tap: () -> Unit) {
                    addView(label(name))
                    addView(row(button("−", false) { minus(); refresh() }, text(value, 22f, bold = true).apply {
                        gravity = Gravity.CENTER; setOnClickListener { tap() }
                    }, button("+", false) { plus(); refresh() }, weights = true))
                }
                addView(label("I am"))
                addView(row(chip("Man", p.male) { p.male = true; refresh() }, chip("Woman", !p.male) { p.male = false; refresh() }))
                stepper("Age", "${p.age}", { p.age = (p.age - 1).coerceAtLeast(16) }, { p.age = (p.age + 1).coerceAtMost(90) }) {
                    numberDialog("Age", p.age.toFloat(), false) { p.age = it.toInt().coerceIn(16, 90); refresh() }
                }
                stepper("Height", "${p.heightCm} cm", { p.heightCm-- }, { p.heightCm++ }) {
                    numberDialog("Height (cm)", p.heightCm.toFloat(), false) { p.heightCm = it.toInt().coerceIn(120, 230); refresh() }
                }
                stepper("Weight now", "${fmt(p.startKg)} kg", { p.startKg -= 0.5f }, { p.startKg += 0.5f }) {
                    numberDialog("Weight now (kg)", p.startKg, true) { p.startKg = it.coerceIn(35f, 250f); refresh() }
                }
                stepper("Goal weight", "${fmt(p.goalKg)} kg", { p.goalKg -= 0.5f }, { p.goalKg += 0.5f }) {
                    numberDialog("Goal weight (kg)", p.goalKg, true) { p.goalKg = it.coerceIn(35f, 250f); refresh() }
                }
                val bmiGoal = p.goalKg / (p.heightCm / 100f).let { it * it }
                if (bmiGoal < 18.5f) addView(text("That goal is below a healthy weight for your height (BMI ${"%.1f".format(bmiGoal)}). Forma will treat ${fmt(18.5f * (p.heightCm / 100f).let { it * it })} kg as the lowest goal.", 13f, C.WARN))

                addView(label("Your day, outside workouts"))
                val acts = listOf("Mostly sitting", "On my feet some of the day", "On my feet most of the day", "Physical work")
                acts.forEachIndexed { i, a -> addView(chip(a, p.activity == i) { p.activity = i; refresh() }.apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }) }

                addView(label("Pace"))
                addView(row(*listOf(0.25f to "Gentle\n0.25 kg/wk", 0.5f to "Steady\n0.5 kg/wk", 0.75f to "Faster\n0.75 kg/wk").map { (r, s) ->
                    chip(s, p.rate == r) { p.rate = r; refresh() }
                }.toTypedArray(), weights = true))

                addView(label("Workout length"))
                addView(row(*listOf(20, 30, 45, 60).map { m -> chip("$m min", p.minutes == m) { p.minutes = m; refresh() } }.toTypedArray(), weights = true))

                addView(label("My week · tap a day: rest → home → gym"))
                val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                addView(row(*names.indices.map { i ->
                    LinearLayout(this@FormaActivity).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                        val v = p.days[i]
                        background = round(when (v) { 0 -> C.CARD2; 1 -> dimColor(C.ACCENT, 90); else -> C.ACCENT }, 14f)
                        setPadding(0, dp(10), 0, dp(10))
                        addView(text(names[i], 13f, if (v == 2) C.ACCENT_INK else C.TEXT, true).apply { gravity = Gravity.CENTER })
                        addView(text(listOf("rest", "home", "gym")[v], 11f, if (v == 2) C.ACCENT_INK else C.DIM).apply { gravity = Gravity.CENTER })
                        setOnClickListener { p.days[i] = (p.days[i] + 1) % 3; refresh() }
                    }
                }.toTypedArray(), gap = 5, weights = true))
                val n = p.days.count { it > 0 }
                addView(text(when (n) {
                    0 -> "Pick at least 2 training days."
                    1 -> "One day is a start; 2–4 works best for losing fat and keeping muscle."
                    in 2..3 -> "$n days: full-body sessions."
                    4 -> "4 days: upper and lower body sessions."
                    else -> "$n days: strength sessions plus cardio days."
                }, 13f, C.DIM).apply { setPadding(0, dp(8), 0, 0) })

                addView(label("Equipment at home"))
                addView(wrapRow(listOf("DB" to "Dumbbells", "KB" to "Kettlebell", "BANDS" to "Bands", "BAR" to "Pull-up bar", "BENCH" to "Bench").map { (k, s) ->
                    chip(s, k in p.equip) { if (!p.equip.add(k)) p.equip.remove(k); refresh() }
                }))
                addView(label("Go easy on"))
                addView(row(*listOf("KNEES" to "Knees", "BACK" to "Lower back", "SHOULDERS" to "Shoulders").map { (k, s) ->
                    chip(s, k in p.limits) { if (!p.limits.add(k)) p.limits.remove(k); refresh() }
                }.toTypedArray()))
                gap(24)
                addView(button(if (first) "BUILD MY PLAN" else "SAVE") {
                    if (p.days.count { it > 0 } == 0) { toast("Pick at least one training day."); return@button }
                    val minGoal = 18.5f * (p.heightCm / 100f).let { it * it }
                    if (p.goalKg < minGoal) p.goalKg = (minGoal * 2).roundToInt() / 2f
                    if (first) { p.started = LocalDate.now().toString(); st.weights[LocalDate.now().toString()] = p.startKg }
                    p.done = true
                    st.save()
                    show(if (first) 0 else 3)
                    if (first) toast("Your plan is ready: ${st.kcalTarget()} kcal and ${st.proteinTarget()} g protein a day.")
                })
                if (!first) { gap(10); addView(button("CANCEL", false) { st.load(); show(3) }) }
                gap(10)
                addView(text("Forma gives general guidance. If you have a medical condition, are on medication or have had an injury, check with a doctor before starting.", 12f, C.DIM))
            })
        }
        refresh()
        content.addView(holder)
    }

    // ------------------------------------------------------------------ today

    private fun todayPage() = page {
        val today = LocalDate.now()
        val dayN = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(st.profile.started), today) + 1
        addView(text((today.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + today.dayOfMonth + "." + today.monthValue + " · DAY " + dayN).uppercase(),
            11f, C.ACCENT, true).apply { letterSpacing = 0.15f })
        addView(text(greeting(), 26f, bold = true).apply { setPadding(0, dp(2), 0, dp(14)) })

        val ses = Planner.sessionFor(st, today)
        val done = st.workouts.any { it.date == today.toString() }
        addView(card().apply {
            if (ses == null) {
                addView(text("REST DAY", 11f, C.ACCENT, true).apply { letterSpacing = 0.12f })
                addView(text("Recover and walk", 22f, bold = true).apply { setPadding(0, dp(4), 0, dp(4)) })
                addView(text("Muscles grow on rest days. A 30–45 minute walk still helps the fat loss.", 14f, C.DIM))
                gap(14)
                addView(row(button("TRAIN AT HOME", false) { st.placeToday[today.toString()] = 1; show(0) },
                    button("AT THE GYM", false) { st.placeToday[today.toString()] = 2; show(0) }, weights = true))
            } else {
                val (name, place) = ses
                val s = Planner.build(st, name, place, today)
                addView(row(text(if (done) "DONE TODAY ✓" else "TODAY'S WORKOUT", 11f, C.ACCENT, true).apply { letterSpacing = 0.12f }))
                addView(text(name, 24f, bold = true).apply { setPadding(0, dp(4), 0, 0) })
                addView(text("${if (place == 2) "Gym" else "Home"} · about ${st.profile.minutes} min · ${s.steps.count { it.ex != null }} exercises", 14f, C.DIM))
                gap(10)
                addView(row(chip("Home", place == 1) { st.placeToday[today.toString()] = 1; show(0) },
                    chip("Gym", place == 2) { st.placeToday[today.toString()] = 2; show(0) }))
                gap(8)
                s.steps.filter { it.ex != null }.forEach { stp ->
                    val e = stp.ex!!
                    val target = if (stp.work > 0) stp.text else targetText(e, stp.sets)
                    addView(row(text("•", 15f, C.ACCENT), text(e.name, 15f), weights = false).apply { setPadding(0, dp(6), 0, 0) })
                    addView(text(target, 13f, C.DIM).apply { setPadding(dp(16), 0, 0, 0) })
                }
                gap(16)
                addView(button(if (done) "DO IT AGAIN" else "START WORKOUT") { startWorkout(s) })
            }
        })
        gap(14)

        // food summary
        val eaten = st.day(today)
        addView(card().apply {
            setOnClickListener { foodDate = LocalDate.now(); show(1) }
            addView(text("FOOD TODAY", 11f, C.DIM, true).apply { letterSpacing = 0.12f })
            val ring = RingView(this@FormaActivity).apply { this.eaten = eaten.sumOf { it.kcal.toDouble() }.toFloat(); target = st.kcalTarget().toFloat() }
            val bars = LinearLayout(this@FormaActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(BarView(this@FormaActivity, "Protein", C.PROTEIN).apply { value = eaten.sumOf { it.p.toDouble() }.toFloat(); target = st.proteinTarget().toFloat() })
                addView(BarView(this@FormaActivity, "Carbs", C.CARBS).apply { value = eaten.sumOf { it.c.toDouble() }.toFloat(); target = st.carbTarget().toFloat() })
                addView(BarView(this@FormaActivity, "Fat", C.FAT).apply { value = eaten.sumOf { it.f.toDouble() }.toFloat(); target = st.fatTarget().toFloat() })
            }
            addView(ring)
            addView(bars, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            gap(6)
            addView(button("+ LOG FOOD", false) { foodDate = LocalDate.now(); show(1); addFood(mealNow()) })
        })
        gap(14)

        // weigh-in
        addView(card().apply {
            val w = st.weights[today.toString()]
            addView(text("WEIGHT", 11f, C.DIM, true).apply { letterSpacing = 0.12f })
            addView(text(if (w != null) "${fmt(w)} kg today" else "Not weighed in today", 20f, bold = true).apply { setPadding(0, dp(4), 0, dp(2)) })
            addView(text("Trend ${fmt(st.currentKg())} kg · goal ${fmt(st.profile.goalKg)} kg", 14f, C.DIM))
            gap(12)
            addView(button(if (w != null) "CHANGE" else "WEIGH IN", w != null) { weighIn() })
            addView(text("Best: mornings, after the toilet, before eating. Daily ups and downs are water; the trend is what counts.", 12f, C.DIM).apply { setPadding(0, dp(10), 0, 0) })
        })
    }

    private fun greeting(): String {
        val h = java.time.LocalTime.now().hour
        return when { h < 5 -> "Late night"; h < 12 -> "Good morning"; h < 18 -> "Good afternoon"; else -> "Good evening" }
    }

    private fun targetText(e: Ex, sets: Int): String {
        val s = Planner.state(st, e)
        return if (e.timed) "$sets × ${s.reps} s" else "$sets × ${s.reps} reps" + if (e.weighted) " · ${Planner.fmtKg(s.kg)}" else ""
    }

    private fun weighIn() {
        val today = LocalDate.now().toString()
        numberDialog("Weight (kg)", st.weights[today] ?: st.weights.values.lastOrNull() ?: st.profile.startKg, true) { kg ->
            if (kg !in 30f..300f) return@numberDialog
            st.weights[today] = kg; st.save()
            show(tab)
        }
    }

    // ------------------------------------------------------------------ workout player

    private var workout: Session? = null
    private var wStep = 0
    private var wSet = 0
    private var wStart = 0L
    private var wSets = 0
    private val wLog = ArrayList<Pair<Int, Float>>()
    private var reps = 0
    private var kg = 0f
    private var timerEnd = 0L
    private var timerTotal = 0f
    private var timerPaused = -1L
    private var timerTick: Runnable? = null
    private val tone by lazy { try { ToneGenerator(AudioManager.STREAM_MUSIC, 70) } catch (e: Exception) { null } }

    private fun startWorkout(s: Session) {
        workout = s; wStep = 0; wSet = 0; wStart = System.currentTimeMillis(); wSets = 0; wLog.clear()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        nav.visibility = View.GONE
        stepScreen()
    }

    private fun quitWorkout() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Stop the workout?")
            .setMessage("Sets you finished still count towards your progress.")
            .setPositiveButton("Stop") { _, _ -> endWorkout(save = wSets > 0) }
            .setNegativeButton("Keep going", null).show()
    }

    private fun endWorkout(save: Boolean) {
        val s = workout ?: return
        stopTimer()
        if (save) {
            val mins = ((System.currentTimeMillis() - wStart) / 60000).toInt().coerceAtLeast(1)
            // ~5 METs for weights with short rests
            val kcal = (5.0 * st.currentKg() * mins / 60.0).roundToInt()
            st.workouts.add(WorkoutLog(LocalDate.now().toString(), s.name + if (s.place == 2) " · gym" else " · home", mins, wSets, kcal))
            st.save()
        }
        workout = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        show(0)
    }

    private fun beep(long: Boolean = false) {
        try { tone?.startTone(if (long) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP, if (long) 400 else 120) } catch (e: Exception) { }
        if (long) try {
            getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) { }
    }

    private fun stopTimer() { timerTick?.let { main.removeCallbacks(it) }; timerTick = null; timerPaused = -1L }

    /** Runs a countdown into [view]; beeps for the last 3 seconds and at the end. */
    private fun countdown(view: TimerView, secs: Int, done: () -> Unit) {
        stopTimer()
        timerTotal = secs.toFloat(); timerEnd = System.currentTimeMillis() + secs * 1000L
        view.total = timerTotal
        var lastBeep = -1
        val r = object : Runnable {
            override fun run() {
                if (timerPaused >= 0) { main.postDelayed(this, 200); return }
                val left = (timerEnd - System.currentTimeMillis()) / 1000f
                view.left = left; view.invalidate()
                val s = kotlin.math.ceil(left.toDouble()).toInt()
                if (s in 1..3 && s != lastBeep) { lastBeep = s; beep() }
                if (left <= 0f) { timerTick = null; beep(true); done(); return }
                main.postDelayed(this, 100)
            }
        }
        timerTick = r; main.post(r)
    }

    private fun workoutHeader(col: LinearLayout, s: Session) {
        val exSteps = s.steps.size
        col.addView(row(text("${wStep + 1} / $exSteps · ${s.name}", 13f, C.DIM, true),
            android.widget.Space(this), text("✕", 22f, C.DIM).apply { setPadding(dp(12), dp(4), dp(4), dp(4)); setOnClickListener { quitWorkout() } }, weights = false).apply {
            (getChildAt(1).layoutParams as LinearLayout.LayoutParams).apply { width = 0; weight = 1f }
        })
        // progress strip
        col.addView(LinearLayout(this).apply {
            s.steps.forEachIndexed { i, _ ->
                addView(View(this@FormaActivity).apply { background = round(if (i < wStep) C.ACCENT else if (i == wStep) dimColor(C.ACCENT, 140) else C.CARD2, 2f) },
                    LinearLayout.LayoutParams(0, dp(4), 1f).apply { if (i > 0) marginStart = dp(3) })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(18) })
    }

    private fun stepScreen() {
        val s = workout ?: return
        if (wStep >= s.steps.size) { finishScreen(); return }
        stopTimer()
        val step = s.steps[wStep]
        content.removeAllViews()
        content.addView(page {
            workoutHeader(this, s)
            val e = step.ex
            when {
                e == null -> {   // warm-up
                    addView(text(step.title, 30f, bold = true))
                    addView(text(step.text, 16f, C.DIM).apply { setPadding(0, dp(10), 0, dp(24)); setLineSpacing(0f, 1.2f) })
                    val tv = TimerView(this@FormaActivity).apply { total = 300f; left = 300f; label = "WARM-UP" }
                    addView(tv, LinearLayout.LayoutParams(-1, dp(240)))
                    gap(20)
                    addView(button("START 5 MIN") { countdown(tv, 300) { next() } })
                    gap(10)
                    addView(button("SKIP WARM-UP", false) { next() })
                }
                step.work > 0 -> intervalScreen(this, step)
                else -> setScreen(this, step, e)
            }
        })
    }

    /**
     * The exercise's two photos (start and end position, soft grey), flipping like a short animation.
     * Tap to see it big with the form tips. Null when the library has no photos for this move.
     */
    private fun exAnim(e: Ex, heightDp: Int): View? {
        fun load(i: Int) = try { assets.open("ex/${e.id}_$i.jpg").use { android.graphics.BitmapFactory.decodeStream(it) } } catch (x: Exception) { null }
        val a = load(0) ?: return null
        val b = load(1) ?: a
        val iv = android.widget.ImageView(this).apply {
            setImageBitmap(a); scaleType = android.widget.ImageView.ScaleType.FIT_CENTER; setBackgroundColor(C.BG)
            layoutParams = LinearLayout.LayoutParams(-1, dp(heightDp))
        }
        var flip = false
        var seen = false
        val r = object : Runnable {
            override fun run() {
                if (iv.isAttachedToWindow) seen = true else if (seen) return
                flip = !flip; iv.setImageBitmap(if (flip) b else a)
                main.postDelayed(this, 850)
            }
        }
        main.postDelayed(r, 850)
        iv.setOnClickListener {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), 0)
                exAnim(e, 320)?.let { addView(it) }
                addView(text(e.cues, 15f, C.DIM).apply { setPadding(0, dp(12), 0, 0); setLineSpacing(0f, 1.2f) })
            }
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(e.name).setView(col)
                .setPositiveButton("OK", null).show()
        }
        return iv
    }

    private fun next() { stopTimer(); wStep++; wSet = 0; wLog.clear(); stepScreen() }

    private fun setScreen(col: LinearLayout, step: Step, e: Ex) {
        val state = Planner.state(st, e)
        if (wSet == 0 && wLog.isEmpty()) { reps = state.reps; kg = state.kg }
        col.apply {
            addView(text(e.name, 28f, bold = true))
            addView(text("Set ${wSet + 1} of ${step.sets} · aim ${state.reps}${if (e.timed) " s" else " reps"}${if (e.weighted) " × ${Planner.fmtKg(state.kg)}" else ""} (range ${e.lo}–${e.hi})",
                14f, C.ACCENT, true).apply { setPadding(0, dp(6), 0, dp(10)) })
            exAnim(e, 210)?.let { addView(it); gap(10) }
            addView(text(e.cues, 15f, C.DIM).apply { setLineSpacing(0f, 1.2f) })
            gap(22)
            if (e.timed) {
                val tv = TimerView(this@FormaActivity).apply { total = reps.toFloat(); left = reps.toFloat(); label = "HOLD" }
                addView(tv, LinearLayout.LayoutParams(-1, dp(230)))
                gap(16)
                addView(button("START ${reps} S") {
                    countdown(tv, reps) { logSet(step, e, reps) }
                })
                gap(10)
                addView(button("I STOPPED EARLY", false) {
                    val held = if (timerTick != null) (timerTotal - (timerEnd - System.currentTimeMillis()) / 1000f).roundToInt().coerceIn(0, reps) else 0
                    stopTimer(); logSet(step, e, held)
                })
            } else {
                fun counter(name: String, value: () -> String, minus: () -> Unit, plus: () -> Unit, tap: () -> Unit): View {
                    val v = text(value(), 44f, bold = true).apply { gravity = Gravity.CENTER; setOnClickListener { tap() } }
                    return LinearLayout(this@FormaActivity).apply {
                        orientation = LinearLayout.VERTICAL; background = round(C.BG, 0f, C.LINE); setPadding(dp(10), dp(12), dp(10), dp(12))
                        addView(text(name, 11f, C.DIM, true).apply { gravity = Gravity.CENTER; letterSpacing = 0.12f })
                        addView(v)
                        addView(row(button("−", false) { minus(); v.text = value() }, button("+", false) { plus(); v.text = value() }, weights = true))
                    }
                }
                val cells = ArrayList<View>()
                cells.add(counter("REPS", { "$reps" }, { reps = (reps - 1).coerceAtLeast(0) }, { reps++ }) {
                    numberDialog("Reps", reps.toFloat(), false) { reps = it.toInt().coerceAtLeast(0); stepScreen() }
                })
                if (e.weighted) cells.add(counter("KG", { fmt(kg) }, { kg = (kg - e.step).coerceAtLeast(0f) }, { kg += e.step }) {
                    numberDialog("Weight (kg)", kg, true) { kg = it.coerceAtLeast(0f); stepScreen() }
                })
                addView(row(*cells.toTypedArray(), gap = 10, weights = true))
                gap(18)
                addView(button("SET DONE ✓") { logSet(step, e, reps) })
            }
            gap(10)
            addView(row(button("SWAP", false) { swap(step) }, button("SKIP", false) { finishExercise(step, 0) }, weights = true))
        }
    }

    private fun logSet(step: Step, e: Ex, done: Int) {
        wLog.add(done to kg); wSets++; wSet++
        if (wSet >= step.sets) { feelScreen(step); return }
        restScreen(step, e)
    }

    private fun restScreen(step: Step, e: Ex) {
        val s = workout ?: return
        content.removeAllViews()
        // The whole screen goes orange so the countdown reads from across the gym.
        val pg = page {
            val tv = TimerView(this@FormaActivity).apply { label = "REST"; ink = C.ACCENT_INK }
            gap(20)
            addView(tv, LinearLayout.LayoutParams(-1, dp(300)))
            gap(18)
            addView(text("NEXT", 11f, C.ACCENT_INK, true).apply { letterSpacing = 0.15f })
            addView(text("Set ${wSet + 1} · " + Planner.state(st, e).let { if (e.timed) "${it.reps} s" else "${it.reps} reps" + if (e.weighted) " × ${Planner.fmtKg(kg)}" else "" }, 20f, C.ACCENT_INK, true))
            addView(text(e.name, 14f, C.ACCENT_INK))
            gap(22)
            val plus = button("+15 s", false) { timerEnd += 15000; tv.total += 15f }.apply { setTextColor(C.ACCENT_INK); background = round(C.ACCENT, 0f, C.ACCENT_INK).apply { setStroke(dp(2), C.ACCENT_INK) } }
            val skip = button("Skip", false) { stopTimer(); stepScreen() }.apply { setTextColor(C.ACCENT); background = round(C.ACCENT_INK, 0f) }
            addView(row(plus, skip, gap = 10, weights = true))
            countdown(tv, step.rest) { stepScreen() }
        }
        pg.setBackgroundColor(C.ACCENT)
        content.addView(pg)
    }

    private fun feelScreen(step: Step) {
        val s = workout ?: return
        content.removeAllViews()
        content.addView(page {
            workoutHeader(this, s)
            addView(text("How was that?", 28f, bold = true))
            addView(text(step.ex?.name ?: "", 15f, C.DIM).apply { setPadding(0, dp(4), 0, dp(20)) })
            listOf(1 to "Too easy", 0 to "Just right — hard last reps", -1 to "Too hard").forEach { (f, t) ->
                addView(button(t, f == 0) { finishExercise(step, f) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            }
        })
    }

    private fun finishExercise(step: Step, feel: Int) {
        val msg = Planner.progress(st, step, wLog.toList(), feel)
        st.save()
        if (msg.isNotEmpty()) toast(msg)
        next()
    }

    private fun swap(step: Step) {
        val s = workout ?: return
        val alts = Planner.alternatives(st, step, s.place)
        if (alts.isEmpty()) { toast("No other exercise for this movement with your equipment."); return }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Swap for")
            .setItems(alts.map { it.name }.toTypedArray()) { _, i ->
                st.swaps[step.slotKey] = alts[i].id; st.save()
                val list = s.steps.toMutableList()
                list[wStep] = Step(Planner.current(st, alts[i]), alts[i].name, step.sets, step.rest, step.slotKey)
                workout = Session(s.name, s.place, list)
                wSet = 0; wLog.clear(); stepScreen()
            }.show()
    }

    private fun intervalScreen(col: LinearLayout, step: Step) {
        val e = step.ex!!
        var round = 0
        col.apply {
            addView(text(step.title, 26f, bold = true))
            exAnim(e, 180)?.let { gap(8); addView(it) }
            addView(text(step.text + "\n" + e.cues, 15f, C.DIM).apply { setPadding(0, dp(6), 0, dp(16)); setLineSpacing(0f, 1.2f) })
            val tv = TimerView(this@FormaActivity).apply { total = step.work.toFloat(); left = step.work.toFloat(); label = "ROUND 1 / ${step.sets}" }
            addView(tv, LinearLayout.LayoutParams(-1, dp(260)))
            gap(16)
            lateinit var work: () -> Unit
            val rest: () -> Unit = {
                tv.label = "EASY · ROUND ${round + 1} / ${step.sets}"; tv.color = C.DIM
                countdown(tv, step.off) { round++; if (round >= step.sets) { wSets++; finishExercise(step, 0) } else work() }
            }
            work = {
                tv.label = "GO · ROUND ${round + 1} / ${step.sets}"; tv.color = C.ACCENT
                countdown(tv, step.work) { if (round + 1 >= step.sets) { wSets++; finishExercise(step, 0) } else rest() }
            }
            val startBtn = button("START") {}
            startBtn.setOnClickListener {
                when {
                    timerTick == null -> { work(); startBtn.text = "PAUSE" }
                    timerPaused < 0 -> { timerPaused = System.currentTimeMillis(); startBtn.text = "RESUME" }
                    else -> { timerEnd += System.currentTimeMillis() - timerPaused; timerPaused = -1L; startBtn.text = "PAUSE" }
                }
            }
            addView(startBtn)
            gap(10)
            addView(row(button("SWAP", false) { swap(step) }, button("SKIP", false) { next() }, weights = true))
        }
    }

    private fun finishScreen() {
        val s = workout ?: return
        stopTimer()
        val mins = ((System.currentTimeMillis() - wStart) / 60000).toInt().coerceAtLeast(1)
        content.removeAllViews()
        content.addView(page {
            gap(30)
            addView(text("Done.", 40f, C.ACCENT, bold = true))
            addView(text(s.name, 16f, C.DIM).apply { setPadding(0, dp(4), 0, dp(24)) })
            addView(card().apply {
                addView(text("$mins min · $wSets sets", 22f, bold = true))
                addView(text("About ${(5.0 * st.currentKg() * mins / 60.0).roundToInt()} kcal. That's already counted in your daily target, so no need to eat it back.", 14f, C.DIM).apply { setPadding(0, dp(6), 0, 0) })
            })
            gap(20)
            addView(button("FINISH") { endWorkout(save = true) })
        })
    }

    // ------------------------------------------------------------------ food

    private val MEALS = listOf("Breakfast", "Lunch", "Dinner", "Snacks")
    private fun mealNow(): Int { val h = java.time.LocalTime.now().hour; return when { h < 11 -> 0; h < 16 -> 1; h < 21 -> 2; else -> 3 } }

    private fun foodPage() = page {
        val d = foodDate
        val list = st.day(d)
        addView(row(text("‹", 30f, C.TEXT).apply { setPadding(dp(4), 0, dp(16), 0); setOnClickListener { foodDate = foodDate.minusDays(1); show(1) } },
            text(when (d) { LocalDate.now() -> "Today"; LocalDate.now().minusDays(1) -> "Yesterday"; LocalDate.now().plusDays(1) -> "Tomorrow"
                else -> d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + d.dayOfMonth + "." + d.monthValue + "." }, 22f, bold = true).apply { gravity = Gravity.CENTER },
            // Plan ahead up to a week.
            text("›", 30f, if (d < LocalDate.now().plusDays(7)) C.TEXT else C.LINE).apply { setPadding(dp(16), 0, dp(4), 0); setOnClickListener { if (foodDate < LocalDate.now().plusDays(7)) { foodDate = foodDate.plusDays(1); show(1) } } },
            weights = false).apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).apply { width = 0; weight = 1f } })
        gap(12)
        addView(card().apply {
            val ring = RingView(this@FormaActivity).apply { eaten = list.sumOf { it.kcal.toDouble() }.toFloat(); target = st.kcalTarget().toFloat() }
            val bars = LinearLayout(this@FormaActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(BarView(this@FormaActivity, "Protein", C.PROTEIN).apply { value = list.sumOf { it.p.toDouble() }.toFloat(); target = st.proteinTarget().toFloat() })
                addView(BarView(this@FormaActivity, "Carbs", C.CARBS).apply { value = list.sumOf { it.c.toDouble() }.toFloat(); target = st.carbTarget().toFloat() })
                addView(BarView(this@FormaActivity, "Fat", C.FAT).apply { value = list.sumOf { it.f.toDouble() }.toFloat(); target = st.fatTarget().toFloat() })
            }
            addView(ring)
            addView(bars, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        })
        if (d > LocalDate.now()) addView(text("PLANNED · counts when the day comes", 11f, C.ACCENT, true).apply { letterSpacing = 0.12f; setPadding(0, dp(8), 0, 0) })
        gap(10)
        addView(button("BUILD A MEAL", false) { builder(mealNow()) })
        MEALS.forEachIndexed { m, name ->
            val items = list.filter { it.meal == m }
            gap(14)
            addView(card().apply {
                addView(row(text(name, 17f, bold = true), android.widget.Space(this@FormaActivity), text("${items.sumOf { it.kcal.toDouble() }.roundToInt()} kcal", 14f, C.DIM),
                    text("  +  ", 22f, C.ACCENT, true).apply { setOnClickListener { addFood(m) } }).apply {
                    (getChildAt(1).layoutParams as LinearLayout.LayoutParams).apply { width = 0; weight = 1f }
                })
                items.forEach { it2 ->
                    addView(row(LinearLayout(this@FormaActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(text(it2.name, 15f))
                        addView(text(if (it2.grams > 0) "${fmt(it2.grams)} g · P ${fmt(it2.p)} g" else "quick add · P ${fmt(it2.p)} g", 12f, C.DIM))
                    }, text("${it2.kcal.roundToInt()}", 15f, C.TEXT, true), weights = false).apply {
                        (getChildAt(0).layoutParams as LinearLayout.LayoutParams).apply { width = 0; weight = 1f }
                        setPadding(0, dp(10), 0, 0)
                        setOnClickListener { editEntry(it2) }
                    })
                }
                if (items.isEmpty()) addView(text("Nothing yet", 13f, C.DIM).apply { setPadding(0, dp(6), 0, 0) })
            })
        }
        gap(16)
        val yesterday = st.food[d.minusDays(1).toString()]
        if (!yesterday.isNullOrEmpty() && list.isEmpty()) addView(button("COPY YESTERDAY'S FOOD", false) {
            yesterday.forEach { list.add(FoodEntry(it.name, it.grams, it.kcal, it.p, it.c, it.f, it.meal)) }
            st.save(); show(1)
        })
    }

    private fun editEntry(e: FoodEntry) {
        val opts = arrayOf("Change amount", "Move to another meal", "Delete")
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(e.name).setItems(opts) { _, i ->
            when (i) {
                0 -> if (e.grams > 0) numberDialog("Grams", e.grams, true) { g ->
                    if (g <= 0) return@numberDialog
                    val f = g / e.grams
                    e.kcal *= f; e.p *= f; e.c *= f; e.f *= f; e.grams = g; st.save(); show(1)
                } else numberDialog("Calories", e.kcal, false) { k -> e.kcal = k; st.save(); show(1) }
                1 -> AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setItems(MEALS.toTypedArray()) { _, m -> e.meal = m; st.save(); show(1) }.show()
                2 -> { st.day(foodDate).remove(e); st.save(); show(1) }
            }
        }.show()
    }

    // overlay: search and add food
    private var overlay: View? = null
    private fun closeOverlay() {
        overlay?.let { v -> (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0) }
        overlay = null; show(tab)
    }

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    private fun addFood(meal: Int) {
        val all = st.custom + Foods.all
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(C.BG); setPadding(dp(18), dp(16), dp(18), 0) }
        box.addView(row(text("Add to ${MEALS[meal]}", 22f, bold = true), android.widget.Space(this), text("✕", 22f, C.DIM).apply { setPadding(dp(12), 0, 0, 0); setOnClickListener { closeOverlay() } }).apply {
            (getChildAt(1).layoutParams as LinearLayout.LayoutParams).apply { width = 0; weight = 1f }
        })
        val search = EditText(this).apply {
            hint = "Search food"; setHintTextColor(C.DIM); setTextColor(C.TEXT); setSingleLine()
            background = round(C.CARD, 14f); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        box.addView(search, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        box.addView(row(button("QUICK ADD", false) { quickAdd(meal) }, button("NEW FOOD", false) { newFood(meal) }, weights = true),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        box.addView(button("BUILD A MEAL", true) { builder(meal) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(this).apply { addView(list) }
        box.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        fun fill(q: String) {
            list.removeAllViews()
            val n = norm(q.trim())
            if (n.isEmpty() && st.meals.isNotEmpty()) {
                list.addView(label("My meals · tap to add, hold to change"))
                st.meals.forEach { sm ->
                    list.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, dp(10))
                        addView(text(sm.name, 16f, C.ACCENT, true))
                        addView(text("${sm.kcal.roundToInt()} kcal · P ${fmt(sm.p)} g · " + sm.items.joinToString(", ") { it.name.substringBefore(',') }, 12f, C.DIM))
                        setOnClickListener {
                            sm.items.forEach { e -> st.day(foodDate).add(FoodEntry(e.name, e.grams, e.kcal, e.p, e.c, e.f, meal)) }
                            st.save(); toast("${sm.name} added"); closeOverlay()
                        }
                        setOnLongClickListener { mealMenu(sm, meal); true }
                    })
                }
            }
            val items = if (n.isEmpty()) {
                val rec = st.recent.mapNotNull { r -> all.firstOrNull { it.name == r } }
                if (rec.isNotEmpty()) list.addView(label("Recent"))
                rec + listOf<Food?>(null) + all.filter { it !in rec }
            } else all.filter { norm(it.name).contains(n) }.sortedBy { if (norm(it.name).startsWith(n)) 0 else 1 }
            items.take(120).forEach { f ->
                if (f == null) { list.addView(label("All foods")); return@forEach }
                list.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, dp(10))
                    addView(text(f.name, 16f))
                    addView(text("${f.kcal.roundToInt()} kcal · P ${fmt(f.p)} · C ${fmt(f.c)} · F ${fmt(f.f)} per 100 g" +
                        if (f.serveG > 0) " · ${f.serveName} ${fmt(f.serveG)} g" else "", 12f, C.DIM))
                    setOnClickListener { amount(f, meal) }
                })
            }
            if (items.isEmpty()) list.addView(text("Not found. Tap NEW FOOD to add it with the values from the label.", 14f, C.DIM).apply { setPadding(0, dp(16), 0, 0) })
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = fill(s.toString())
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        fill("")
        nav.visibility = View.GONE
        content.removeAllViews()
        overlay = box
        content.addView(box, FrameLayout.LayoutParams(-1, -1))
        search.postDelayed({
            search.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(search, 0)
        }, 150)
    }

    private fun mealMenu(sm: SavedMeal, meal: Int) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(sm.name)
            .setItems(arrayOf("Change it", "Delete")) { _, i ->
                if (i == 0) builder(meal, sm.items.map { e -> foodOf(e) to e.grams }, sm)
                else { st.meals.remove(sm); st.save(); closeOverlay() }
            }.show()
    }

    /** A food (per 100 g) from a logged entry. */
    private fun foodOf(e: FoodEntry): Food =
        (st.custom + Foods.all).firstOrNull { it.name == e.name }
            ?: if (e.grams > 0) Food(e.name, e.kcal * 100 / e.grams, e.p * 100 / e.grams, e.c * 100 / e.grams, e.f * 100 / e.grams)
            else Food(e.name, e.kcal, e.p, e.c, e.f, 100f, "portion")

    /**
     * Meal builder: pick foods, set each amount with − / +, and see calories and protein add up against what's
     * left for the day. Then add it to a meal, or save it to add in one tap next time.
     */
    private fun builder(startMeal: Int, start: List<Pair<Food, Float>> = emptyList(), editing: SavedMeal? = null) {
        val all = st.custom + Foods.all
        val sel = start.map { it.first to it.second }.toMutableList()
        var meal = startMeal
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(C.BG); setPadding(dp(18), dp(16), dp(18), dp(10)) }
        box.addView(row(text(editing?.name ?: "Build a meal", 22f, bold = true), android.widget.Space(this), text("✕", 22f, C.DIM).apply { setPadding(dp(12), 0, 0, 0); setOnClickListener { closeOverlay() } }).apply {
            (getChildAt(1).layoutParams as LinearLayout.LayoutParams).apply { width = 0; weight = 1f }
        })
        val total = text("", 34f, bold = true)
        val macros = text("", 13f, C.TEXT)
        val left = text("", 12f, C.DIM)
        box.addView(total); box.addView(macros); box.addView(left)
        val search = EditText(this).apply {
            hint = "Search food to add"; setHintTextColor(C.DIM); setTextColor(C.TEXT); setSingleLine()
            background = round(C.CARD, 0f); setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        box.addView(search, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        val selBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(selBox); addView(list) }
        val sv = ScrollView(this).apply { addView(inner) }
        box.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        val chips = LinearLayout(this)
        box.addView(chips, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val addBtn = button("", true) {}
        box.addView(row(button(if (editing != null) "SAVE CHANGES" else "SAVE MEAL", false) {
            if (sel.isEmpty()) { toast("Add some food first."); return@button }
            val entries = sel.map { (f, g) -> f.entry(g, 0) }
            if (editing != null) {
                val i = st.meals.indexOf(editing)
                val nm = SavedMeal(editing.name, entries)
                if (i >= 0) st.meals[i] = nm else st.meals.add(nm)
                st.save(); toast("Saved"); closeOverlay(); return@button
            }
            val name = EditText(this).apply { hint = "e.g. My usual breakfast"; setText(MEALS[meal]); setSelectAllOnFocus(true); setTextColor(C.TEXT); setSingleLine() }
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Name this meal")
                .setView(FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(name) })
                .setPositiveButton("SAVE") { _, _ ->
                    st.meals.add(0, SavedMeal(name.text.toString().ifBlank { MEALS[meal] }, entries)); st.save()
                    toast("Saved. Find it at the top when you tap + on a meal.")
                }.setNegativeButton("Cancel", null).show()
        }, addBtn, gap = 8, weights = true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        fun step(f: Food) = if (f.serveG in 10f..150f) f.serveG else if (f.serveG > 150f) 50f else 10f
        lateinit var renderSel: () -> Unit
        fun renderChips() {
            chips.removeAllViews()
            MEALS.forEachIndexed { i, mname ->
                chips.addView(chip(mname, i == meal) { meal = i; renderChips(); renderSel() }.apply {
                    maxLines = 1; setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); letterSpacing = 0.02f; setPadding(dp(2), dp(10), dp(2), dp(10))
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(4) })
            }
        }
        renderSel = {
            selBox.removeAllViews()
            val k = sel.sumOf { (f, g) -> (f.kcal * g / 100).toDouble() }.toFloat()
            val p = sel.sumOf { (f, g) -> (f.p * g / 100).toDouble() }.toFloat()
            val c = sel.sumOf { (f, g) -> (f.c * g / 100).toDouble() }.toFloat()
            val fa = sel.sumOf { (f, g) -> (f.f * g / 100).toDouble() }.toFloat()
            total.text = "${k.roundToInt()} kcal"
            macros.text = "Protein ${fmt(p)} g · carbs ${fmt(c)} g · fat ${fmt(fa)} g"
            val day = st.day(foodDate)
            val kLeft = st.kcalTarget() - day.sumOf { it.kcal.toDouble() }.toFloat() - k
            val pLeft = st.proteinTarget() - day.sumOf { it.p.toDouble() }.toFloat() - p
            left.text = (if (kLeft >= 0) "Leaves ${kLeft.roundToInt()} kcal" else "${(-kLeft).roundToInt()} kcal over your day") +
                (if (pLeft > 0) " and ${pLeft.roundToInt()} g protein to go" else " · protein target reached") + " for ${if (foodDate == LocalDate.now()) "today" else "that day"}"
            left.setTextColor(if (kLeft < 0) C.WARN else C.DIM)
            addBtn.text = "ADD TO ${MEALS[meal].uppercase()}"
            if (sel.isEmpty()) selBox.addView(text("Tap foods below to add them. Use − and + to set how much.", 13f, C.DIM).apply { setPadding(0, dp(10), 0, dp(4)) })
            else selBox.addView(label("In this meal"))
            sel.forEachIndexed { i, (f, g) ->
                val gv = text("${fmt(g)} g", 15f, C.TEXT, true).apply {
                    gravity = Gravity.CENTER; minWidth = dp(64)
                    setOnClickListener { numberDialog("${f.name} (grams)", g, true) { v -> if (v > 0) { sel[i] = f to v; renderSel() } } }
                }
                val r = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
                    addView(LinearLayout(this@FormaActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(text(f.name, 15f))
                        val portion = if (f.serveG > 0 && abs(g / f.serveG - (g / f.serveG).roundToInt()) < 0.01f) " · ${fmt(g / f.serveG)} × ${f.serveName.removePrefix("1 ")}" else ""
                        addView(text("${(f.kcal * g / 100).roundToInt()} kcal · P ${fmt(f.p * g / 100)} g$portion", 12f, C.DIM))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(text("−", 24f, C.TEXT).apply { setPadding(dp(12), 0, dp(6), 0); setOnClickListener {
                        val ng = g - step(f); if (ng <= 0) sel.removeAt(i) else sel[i] = f to ng; renderSel() } })
                    addView(gv)
                    addView(text("+", 24f, C.ACCENT).apply { setPadding(dp(6), 0, dp(10), 0); setOnClickListener { sel[i] = f to (g + step(f)); renderSel() } })
                    addView(text("✕", 16f, C.DIM).apply { setPadding(dp(6), 0, 0, 0); setOnClickListener { sel.removeAt(i); renderSel() } })
                }
                selBox.addView(r)
            }
        }
        fun fill(q: String) {
            list.removeAllViews()
            val n = norm(q.trim())
            list.addView(label(if (n.isEmpty()) "Add foods" else "Results"))
            val rec = st.recent.mapNotNull { r -> all.firstOrNull { it.name == r } }
            val items = if (n.isEmpty()) rec + all.filter { it !in rec } else all.filter { norm(it.name).contains(n) }.sortedBy { if (norm(it.name).startsWith(n)) 0 else 1 }
            items.take(150).forEach { f ->
                list.addView(row(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(text(f.name, 15f))
                    addView(text("${f.kcal.roundToInt()} kcal · P ${fmt(f.p)} per 100 g" + if (f.serveG > 0) " · ${f.serveName} ${fmt(f.serveG)} g" else "", 12f, C.DIM))
                }, text("+", 24f, C.ACCENT)).apply {
                    (getChildAt(0).layoutParams as LinearLayout.LayoutParams).apply { width = 0; weight = 1f }
                    setPadding(0, dp(8), 0, dp(8))
                    setOnClickListener {
                        val i = sel.indexOfFirst { it.first.name == f.name }
                        if (i >= 0) sel[i] = f to (sel[i].second + step(f)) else sel.add(f to if (f.serveG > 0) f.serveG else 100f)
                        renderSel(); sv.post { sv.smoothScrollTo(0, 0) }
                    }
                })
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = fill(s.toString())
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        addBtn.setOnClickListener {
            if (sel.isEmpty()) { toast("Add some food first."); return@setOnClickListener }
            sel.forEach { (f, g) ->
                st.day(foodDate).add(f.entry(g, meal))
                st.recent.remove(f.name); st.recent.add(0, f.name)
            }
            st.save(); tab = 1; closeOverlay()
        }
        renderChips(); renderSel(); fill("")
        nav.visibility = View.GONE
        content.removeAllViews()
        overlay = box
        content.addView(box, FrameLayout.LayoutParams(-1, -1))
    }

    private fun amount(f: Food, meal: Int) {
        val e = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(fmt(if (f.serveG > 0) f.serveG else 100f)); setSelectAllOnFocus(true)
            setTextColor(C.TEXT); setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f); gravity = Gravity.CENTER
        }
        val info = text("", 14f, C.DIM).apply { gravity = Gravity.CENTER }
        fun upd() {
            val g = e.text.toString().replace(',', '.').toFloatOrNull() ?: 0f
            info.text = "${(f.kcal * g / 100).roundToInt()} kcal · protein ${fmt(f.p * g / 100)} g"
        }
        e.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = upd()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        upd()
        val portions = ArrayList<Pair<String, Float>>()
        if (f.serveG > 0) { portions.add("1 · ${f.serveName}" to f.serveG); portions.add("2×" to f.serveG * 2) }
        listOf(50f, 100f, 150f, 200f).forEach { portions.add("${it.toInt()} g" to it) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0)
            addView(text("grams", 12f, C.DIM).apply { gravity = Gravity.CENTER })
            addView(e); addView(info)
            gap(10)
            addView(wrapRow(portions.map { (l, g) -> chip(l, false) { e.setText(fmt(g)) } }))
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(f.name).setView(col)
            .setPositiveButton("ADD") { _, _ ->
                val g = e.text.toString().replace(',', '.').toFloatOrNull() ?: return@setPositiveButton
                if (g <= 0) return@setPositiveButton
                st.day(foodDate).add(f.entry(g, meal))
                st.recent.remove(f.name); st.recent.add(0, f.name)
                st.save(); closeOverlay()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun field(hint: String, number: Boolean = true) = EditText(this).apply {
        this.hint = hint; setHintTextColor(C.DIM); setTextColor(C.TEXT); setSingleLine()
        if (number) inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    }

    private fun EditText.num() = text.toString().replace(',', '.').toFloatOrNull() ?: 0f

    private fun quickAdd(meal: Int) {
        val name = field("What (optional)", false); val k = field("Calories"); val p = field("Protein g (optional)")
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0); addView(name); addView(k); addView(p) }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Quick add").setView(col)
            .setPositiveButton("ADD") { _, _ ->
                if (k.num() <= 0) return@setPositiveButton
                st.day(foodDate).add(FoodEntry(name.text.toString().ifBlank { "Quick add" }, 0f, k.num(), p.num(), 0f, 0f, meal))
                st.save(); closeOverlay()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun newFood(meal: Int) {
        val n = field("Name", false); val k = field("Calories per 100 g"); val p = field("Protein per 100 g")
        val c = field("Carbs per 100 g"); val f = field("Fat per 100 g"); val sg = field("Usual portion in grams (optional)")
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0)
            addView(text("Copy the values from the label (per 100 g).", 13f, C.DIM)); listOf(n, k, p, c, f, sg).forEach { addView(it) }
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("New food").setView(ScrollView(this).apply { addView(col) })
            .setPositiveButton("SAVE") { _, _ ->
                if (n.text.isBlank() || k.num() <= 0) { toast("A name and calories are needed."); return@setPositiveButton }
                val food = Food(n.text.toString().trim(), k.num(), p.num(), c.num(), f.num(), sg.num(), if (sg.num() > 0) "portion" else "")
                st.custom.removeAll { it.name == food.name }; st.custom.add(0, food); st.save()
                amount(food, meal)
            }.setNegativeButton("Cancel", null).show()
    }

    // ------------------------------------------------------------------ progress

    private fun progressPage() = page {
        addView(text("Progress", 28f, bold = true))
        gap(12)
        val tr = st.trend()
        val cur = st.currentKg()
        addView(card().apply {
            addView(row(text("WEIGHT TREND", 11f, C.DIM, true).apply { letterSpacing = 0.12f }))
            addView(text("${fmt(cur)} kg", 30f, bold = true).apply { setPadding(0, dp(2), 0, dp(8)) })
            val from = LocalDate.now().minusDays(90)
            addView(TrendChart(this@FormaActivity).apply {
                points = st.weights.entries.map { LocalDate.parse(it.key) to it.value }.filter { !it.first.isBefore(from) }
                trend = tr.filter { !it.first.isBefore(from) }
                goal = st.profile.goalKg
            }, LinearLayout.LayoutParams(-1, dp(190)))
            gap(10)
            addView(button("WEIGH IN", false) { weighIn() })
        })
        gap(14)
        val rate = st.ratePerWeek()
        val lost = st.profile.startKg - cur
        val toGo = cur - st.profile.goalKg
        fun stat(v: String, l: String) = LinearLayout(this@FormaActivity).apply {
            orientation = LinearLayout.VERTICAL; background = round(C.BG, 0f, C.LINE); setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(text(v, 20f, bold = true)); addView(text(l, 12f, C.DIM))
        }
        addView(row(stat((if (lost >= 0) "−" else "+") + "${fmt(abs(lost))} kg", "since you started"),
            stat(if (toGo > 0) "${fmt(toGo)} kg" else "Goal! 🎉", "to your goal"), gap = 10, weights = true))
        gap(10)
        val eta = if (rate != null && rate < -0.05f && toGo > 0) LocalDate.now().plusDays((toGo / -rate * 7).toLong()) else null
        addView(row(stat(rate?.let { (if (it <= 0) "−" else "+") + "${"%.2f".format(abs(it))} kg" } ?: "—", "per week (last 3 weeks)"),
            stat(eta?.let { "${it.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} ${it.year}" } ?: "—", "goal at this pace"), gap = 10, weights = true))
        if (rate != null) {
            gap(10)
            addView(text(when {
                rate < -1.0f -> "That's faster than planned. Losing over 1 kg a week costs muscle and energy; eating a little more is fine."
                rate > 0.1f && st.measuredTdee() != null -> "The trend is going up. Your target has been adjusted from your own logs; keep logging honestly for a week."
                rate > -0.1f -> "Holding steady. Check portions of oils, drinks and snacks, they add up fastest."
                else -> "Right on track. Keep going."
            }, 14f, C.DIM))
        }

        // this week
        gap(6)
        addView(label("This week"))
        val monday = LocalDate.now().with(java.time.DayOfWeek.MONDAY)
        val wk = st.workouts.filter { !LocalDate.parse(it.date).isBefore(monday) }
        val planned = st.profile.days.count { it > 0 }
        val foodDays = (0..6).map { monday.plusDays(it.toLong()) }.filter { !it.isAfter(LocalDate.now()) }
            .mapNotNull { d -> st.food[d.toString()]?.takeIf { it.isNotEmpty() }?.sumOf { e -> e.kcal.toDouble() } }
        addView(row(stat("${wk.size} / $planned", "workouts"), stat(if (foodDays.isEmpty()) "—" else "${foodDays.average().roundToInt()}", "avg kcal (${foodDays.size} days)"), gap = 10, weights = true))
        gap(10)
        addView(row(stat(streak().toString(), "weeks in a row with all workouts"), stat("${st.workouts.size}", "workouts in total"), gap = 10, weights = true))

        if (st.workouts.isNotEmpty()) {
            addView(label("Recent workouts"))
            st.workouts.takeLast(10).reversed().forEach { w ->
                val d = LocalDate.parse(w.date)
                addView(row(LinearLayout(this@FormaActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(text(w.name, 15f))
                    addView(text("${d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} ${d.dayOfMonth}.${d.monthValue}. · ${w.minutes} min · ${w.sets} sets", 12f, C.DIM))
                }).apply { setPadding(0, dp(8), 0, dp(8)) })
            }
        }
        if (st.ex.isNotEmpty()) {
            addView(label("Strength"))
            st.ex.entries.mapNotNull { (id, s) -> Exercises.get(id)?.takeIf { it.weighted && s.kg > 0 }?.let { it to s } }.sortedByDescending { it.second.kg }.take(8).forEach { (e, s) ->
                addView(row(text(e.name, 15f), android.widget.Space(this@FormaActivity), text("${Planner.fmtKg(s.kg)} × ${s.reps}", 15f, C.ACCENT, true)).apply {
                    (getChildAt(1).layoutParams as LinearLayout.LayoutParams).apply { width = 0; weight = 1f }
                    setPadding(0, dp(6), 0, dp(6))
                })
            }
        }
    }

    private fun streak(): Int {
        val planned = st.profile.days.count { it > 0 }
        if (planned == 0) return 0
        var n = 0
        var monday = LocalDate.now().with(java.time.DayOfWeek.MONDAY).minusWeeks(1)
        while (true) {
            val end = monday.plusDays(6)
            val c = st.workouts.count { val d = LocalDate.parse(it.date); !d.isBefore(monday) && !d.isAfter(end) }
            if (c >= planned) { n++; monday = monday.minusWeeks(1) } else break
            if (n > 200) break
        }
        return n
    }

    // ------------------------------------------------------------------ plan

    private fun planPage() = page {
        addView(text("My plan", 28f, bold = true))
        gap(12)
        addView(card().apply {
            addView(text("DAILY TARGETS", 11f, C.DIM, true).apply { letterSpacing = 0.12f })
            addView(text("${st.kcalTarget()} kcal", 30f, bold = true).apply { setPadding(0, dp(2), 0, dp(6)) })
            addView(text("Protein ${st.proteinTarget()} g · carbs ${st.carbTarget()} g · fat ${st.fatTarget()} g", 15f))
            val measured = st.measuredTdee()
            addView(text(if (measured != null)
                "Measured from your last 3 weeks of food and weight: you burn about ${measured.roundToInt()} kcal a day. Targets follow your real numbers."
                else "Estimated: you burn about ${st.formulaTdee().roundToInt()} kcal a day. After 2–3 weeks of logging food and weighing in, Forma switches to your real numbers.",
                13f, C.DIM).apply { setPadding(0, dp(10), 0, 0) })
            addView(text("Aiming for about ${fmt(st.profile.rate)} kg a week. Protein keeps your muscle while the fat goes.", 13f, C.DIM).apply { setPadding(0, dp(6), 0, 0) })
        })
        addView(label("This week"))
        val monday = LocalDate.now().with(java.time.DayOfWeek.MONDAY)
        (0..6).forEach { i ->
            val d = monday.plusDays(i.toLong())
            val ses = Planner.sessionFor(st, d)
            val done = st.workouts.any { it.date == d.toString() }
            addView(row(text(d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), 14f, if (d == LocalDate.now()) C.ACCENT else C.DIM, true).apply { minWidth = dp(48) },
                text(ses?.first ?: "Rest", 15f, if (ses == null) C.DIM else C.TEXT), android.widget.Space(this@FormaActivity),
                text(if (done) "✓" else ses?.let { if (it.second == 2) "gym" else "home" } ?: "", 13f, if (done) C.ACCENT else C.DIM, true)).apply {
                (getChildAt(2).layoutParams as LinearLayout.LayoutParams).apply { width = 0; weight = 1f }
                setPadding(0, dp(9), 0, dp(9))
            })
        }
        gap(16)
        addView(button("EDIT MY DETAILS", false) { setup(first = false) })
        gap(10)
        addView(button("BACK UP MY DATA", false) {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "forma-backup-${LocalDate.now()}.json"), 41)
        })
        gap(10)
        addView(button("RESTORE A BACKUP", false) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 42)
        })
        addView(label("Update"))
        addView(card().apply {
            addView(text("Forma ${updater.versionName}", 15f, bold = true))
            if (updater.message.isNotEmpty()) addView(text(updater.message, 13f, C.DIM).apply { setPadding(0, dp(4), 0, 0) })
            gap(10)
            addView(button(if (updater.step == Updater.Step.AVAILABLE) "INSTALL BUILD ${updater.newBuild}" else "CHECK FOR UPDATE",
                updater.step == Updater.Step.AVAILABLE) {
                if (updater.step == Updater.Step.AVAILABLE) updater.install() else updater.check()
            })
        })
        gap(14)
        addView(text("Forma gives general guidance, not medical advice. If something hurts (not just burns), stop that exercise and swap it.", 12f, C.DIM))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        try {
            when (requestCode) {
                41 -> { contentResolver.openOutputStream(uri)?.use { it.write(st.toJson().toString(2).toByteArray()) }; toast("Backup saved.") }
                42 -> {
                    val txt = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return
                    if (st.restore(txt)) { toast("Backup restored."); show(0) } else toast("That file isn't a Forma backup.")
                }
            }
        } catch (e: Exception) { toast("Couldn't do that: ${e.message}") }
    }
}
