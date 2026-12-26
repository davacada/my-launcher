package com.davacada.forma

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.roundToInt

/** Everything Forma keeps, saved as one JSON file in the app's private storage. */
class Profile {
    var male = true
    var age = 35
    var heightCm = 178
    var startKg = 85f
    var goalKg = 78f
    /** 0 = mostly sitting, 1 = on your feet some of the day, 2 = on your feet most of the day, 3 = physical work */
    var activity = 1
    /** kg per week to lose: 0.25, 0.5 or 0.75 */
    var rate = 0.5f
    var minutes = 45
    /** Per weekday (Mon..Sun): 0 rest, 1 home, 2 gym */
    var days = intArrayOf(2, 0, 1, 0, 2, 1, 0)
    var equip = mutableSetOf<String>()        // DB, BANDS, BAR, BENCH, KB
    var limits = mutableSetOf<String>()       // KNEES, BACK, SHOULDERS
    var started = LocalDate.now().toString()
    var done = false

    fun toJson() = JSONObject().apply {
        put("male", male); put("age", age); put("h", heightCm); put("start", startKg.toDouble()); put("goal", goalKg.toDouble())
        put("act", activity); put("rate", rate.toDouble()); put("min", minutes)
        put("days", JSONArray(days.toList())); put("equip", JSONArray(equip.toList())); put("limits", JSONArray(limits.toList()))
        put("started", started); put("done", done)
    }

    companion object {
        fun from(j: JSONObject) = Profile().apply {
            male = j.optBoolean("male", true); age = j.optInt("age", 35); heightCm = j.optInt("h", 178)
            startKg = j.optDouble("start", 85.0).toFloat(); goalKg = j.optDouble("goal", 78.0).toFloat()
            activity = j.optInt("act", 1); rate = j.optDouble("rate", 0.5).toFloat(); minutes = j.optInt("min", 45)
            j.optJSONArray("days")?.let { a -> if (a.length() == 7) days = IntArray(7) { a.getInt(it) } }
            equip = j.optJSONArray("equip").strings().toMutableSet(); limits = j.optJSONArray("limits").strings().toMutableSet()
            started = j.optString("started", started); done = j.optBoolean("done", false)
        }
    }
}

class FoodEntry(var name: String, var grams: Float, var kcal: Float, var p: Float, var c: Float, var f: Float, var meal: Int) {
    fun toJson() = JSONObject().put("n", name).put("g", grams.toDouble()).put("k", kcal.toDouble()).put("p", p.toDouble())
        .put("c", c.toDouble()).put("f", f.toDouble()).put("m", meal)
    companion object {
        fun from(j: JSONObject) = FoodEntry(j.optString("n"), j.optDouble("g").toFloat(), j.optDouble("k").toFloat(),
            j.optDouble("p").toFloat(), j.optDouble("c").toFloat(), j.optDouble("f").toFloat(), j.optInt("m"))
    }
}

/** How far an exercise has come: the weight and reps (or seconds) to aim for next time, and its harder/easier step. */
class ExState(var kg: Float, var reps: Int, var level: Int = 0) {
    fun toJson() = JSONObject().put("kg", kg.toDouble()).put("r", reps).put("lv", level)
    companion object { fun from(j: JSONObject) = ExState(j.optDouble("kg").toFloat(), j.optInt("r"), j.optInt("lv")) }
}

/** A meal you saved, e.g. "My usual breakfast": its foods and amounts. */
class SavedMeal(var name: String, val items: List<FoodEntry>) {
    val kcal get() = items.sumOf { it.kcal.toDouble() }.toFloat()
    val p get() = items.sumOf { it.p.toDouble() }.toFloat()
    fun toJson() = JSONObject().put("n", name).put("i", JSONArray(items.map { it.toJson() }))
    companion object { fun from(j: JSONObject) = SavedMeal(j.optString("n"), j.optJSONArray("i")?.objects()?.map { FoodEntry.from(it) } ?: emptyList()) }
}

class WorkoutLog(val date: String, val name: String, val minutes: Int, val sets: Int, val kcal: Int) {
    fun toJson() = JSONObject().put("d", date).put("n", name).put("min", minutes).put("s", sets).put("k", kcal)
    companion object { fun from(j: JSONObject) = WorkoutLog(j.optString("d"), j.optString("n"), j.optInt("min"), j.optInt("s"), j.optInt("k")) }
}

class Store(ctx: Context) {
    private val file = File(ctx.filesDir, "forma.json")
    var profile = Profile()
    val food = HashMap<String, ArrayList<FoodEntry>>()           // date -> entries
    val weights = sortedMapOf<String, Float>()                   // date -> kg
    val waists = sortedMapOf<String, Float>()                    // date -> cm
    val ex = HashMap<String, ExState>()                          // exercise id -> state
    val swaps = HashMap<String, String>()                        // "session:slot" -> exercise id
    val workouts = ArrayList<WorkoutLog>()
    val custom = ArrayList<Food>()
    val meals = ArrayList<SavedMeal>()
    val recent = ArrayList<String>()                             // food names, newest first
    val placeToday = HashMap<String, Int>()                      // date -> 1 home / 2 gym (overrides the plan)

    init { load() }

    fun load() {
        if (!file.exists()) return
        try {
            val j = JSONObject(file.readText())
            profile = Profile.from(j.optJSONObject("profile") ?: JSONObject())
            j.optJSONObject("food")?.let { o -> o.keys().forEach { d -> food[d] = o.getJSONArray(d).objects().map { FoodEntry.from(it) }.toCollection(ArrayList()) } }
            j.optJSONObject("weights")?.let { o -> o.keys().forEach { weights[it] = o.getDouble(it).toFloat() } }
            j.optJSONObject("waists")?.let { o -> o.keys().forEach { waists[it] = o.getDouble(it).toFloat() } }
            j.optJSONObject("ex")?.let { o -> o.keys().forEach { ex[it] = ExState.from(o.getJSONObject(it)) } }
            j.optJSONObject("swaps")?.let { o -> o.keys().forEach { swaps[it] = o.getString(it) } }
            j.optJSONObject("place")?.let { o -> o.keys().forEach { placeToday[it] = o.getInt(it) } }
            j.optJSONArray("workouts")?.objects()?.forEach { workouts.add(WorkoutLog.from(it)) }
            j.optJSONArray("custom")?.objects()?.forEach { custom.add(Food.from(it)) }
            recent.addAll(j.optJSONArray("recent").strings())
            j.optJSONArray("meals")?.objects()?.forEach { meals.add(SavedMeal.from(it)) }
        } catch (e: Exception) { }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("profile", profile.toJson())
        put("food", JSONObject().apply { food.forEach { (d, l) -> if (l.isNotEmpty()) put(d, JSONArray(l.map { it.toJson() })) } })
        put("weights", JSONObject().apply { weights.forEach { (d, w) -> put(d, w.toDouble()) } })
        put("waists", JSONObject().apply { waists.forEach { (d, w) -> put(d, w.toDouble()) } })
        put("ex", JSONObject().apply { ex.forEach { (k, v) -> put(k, v.toJson()) } })
        put("swaps", JSONObject().apply { swaps.forEach { (k, v) -> put(k, v) } })
        put("place", JSONObject().apply { placeToday.forEach { (k, v) -> put(k, v) } })
        put("workouts", JSONArray(workouts.map { it.toJson() }))
        put("custom", JSONArray(custom.map { it.toJson() }))
        put("recent", JSONArray(recent.take(40)))
        put("meals", JSONArray(meals.map { it.toJson() }))
    }

    fun save() {
        val tmp = File(file.parentFile, "forma.json.tmp")
        tmp.writeText(toJson().toString())
        tmp.renameTo(file)
    }

    fun restore(text: String): Boolean = try {
        JSONObject(text).getJSONObject("profile")
        file.writeText(text)
        food.clear(); weights.clear(); waists.clear(); ex.clear(); swaps.clear(); workouts.clear(); custom.clear(); recent.clear(); placeToday.clear(); meals.clear()
        load(); true
    } catch (e: Exception) { false }

    fun day(d: LocalDate) = food.getOrPut(d.toString()) { ArrayList() }

    // ------------------------------------------------------------------ weight trend

    /** Latest known weight (trend if there are weigh-ins, otherwise the start weight). */
    fun currentKg(): Float = trend().lastOrNull()?.second ?: profile.startKg

    /** A smoothed weight line: each weigh-in moves the trend 1/7 of the way (daily water swings fade out). */
    fun trend(): List<Pair<LocalDate, Float>> {
        val out = ArrayList<Pair<LocalDate, Float>>()
        var t = Float.NaN
        weights.forEach { (d, w) -> t = if (t.isNaN()) w else t + (w - t) / 7f; out.add(LocalDate.parse(d) to t) }
        return out
    }

    /** Trend change in kg per week over the last [days] days (negative = losing), or null with too little data. */
    fun ratePerWeek(days: Int = 21): Float? {
        val tr = trend()
        if (tr.size < 4) return null
        val end = tr.last()
        val from = end.first.minusDays(days.toLong())
        val start = tr.firstOrNull { !it.first.isBefore(from) } ?: return null
        val span = java.time.temporal.ChronoUnit.DAYS.between(start.first, end.first)
        if (span < 7) return null
        return (end.second - start.second) / span * 7f
    }

    // ------------------------------------------------------------------ targets

    fun bmr(kg: Float = currentKg()): Float {
        val p = profile
        return 10f * kg + 6.25f * p.heightCm - 5f * p.age + if (p.male) 5f else -161f
    }

    /** Energy used per day, from the formula. */
    fun formulaTdee(): Float = bmr() * floatArrayOf(1.35f, 1.5f, 1.65f, 1.8f)[profile.activity.coerceIn(0, 3)]

    /**
     * Energy used per day measured from your own logs: what you ate on average minus what the weight trend says
     * you lost (7700 kcal per kg). Needs two weeks with most days logged; kept within 20% of the formula.
     */
    fun measuredTdee(): Float? {
        val today = LocalDate.now()
        val days = (1..21).map { today.minusDays(it.toLong()) }
        val logged = days.mapNotNull { d -> food[d.toString()]?.takeIf { it.isNotEmpty() }?.sumOf { it.kcal.toDouble() } }
        if (logged.size < 12) return null
        val rate = ratePerWeek(21) ?: return null
        val est = (logged.average() - rate / 7.0 * 7700.0).toFloat()
        val f = formulaTdee()
        return est.coerceIn(f * 0.8f, f * 1.2f)
    }

    fun tdee(): Float = measuredTdee() ?: formulaTdee()

    /** Daily calories: a steady deficit for the chosen pace, never more than 25% and never below a safe floor. */
    fun kcalTarget(): Int {
        val t = tdee()
        if (currentKg() <= profile.goalKg) return (t / 10).roundToInt() * 10        // at goal: maintain
        val deficit = minOf(profile.rate * 7700f / 7f, t * 0.25f)
        val floor = max(bmr(), if (profile.male) 1500f else 1200f)
        return (max(t - deficit, floor) / 10).roundToInt() * 10
    }

    /** Protein keeps muscle while losing fat: about 1.8 g per kg of goal weight. */
    fun proteinTarget(): Int = (1.8f * profile.goalKg).roundToInt()
    fun fatTarget(): Int = (0.8f * profile.goalKg).roundToInt()
    fun carbTarget(): Int = ((kcalTarget() - proteinTarget() * 4 - fatTarget() * 9) / 4).coerceAtLeast(50)
}

fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }
fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
