package com.davacada.forma

/**
 * One exercise. [where]: H home, G gym. [needs]: equipment for home (DB, BANDS, BAR, BENCH, KB), empty for none.
 * [avoid]: limits it's not good for (K knees, B back, S shoulders). Timed ones count seconds instead of reps.
 * Bodyweight moves get harder by stepping to [next] when the top of the rep range gets easy.
 */
class Ex(
    val id: String, val name: String, val where: String, val needs: String, val pattern: String, val avoid: String,
    val timed: Boolean, val lo: Int, val hi: Int, val weighted: Boolean, val step: Float, val next: String,
    val base: Boolean, val startKg: Float, val cues: String,
) {
    fun okFor(limits: Set<String>) = limits.none { l -> avoid.contains(l.first()) }
}

object Exercises {
    // id|name|where|needs|pattern|avoid|R/T|lo|hi|weighted|kgStep|next|base|startKg|cues
    private const val RAW = """
bw_squat|Bodyweight squat|H||SQUAT||R|10|20|0|0|jump_squat_s|1|0|Feet shoulder-width, sit back and down until thighs are level, chest up. Push through the whole foot.
jump_squat_s|Squat with pause|H||SQUAT|K|R|8|15|0|0|bulgarian|0|0|Sit into the squat, hold 2 seconds at the bottom, stand up fast.
bulgarian|Bulgarian split squat|H||SQUAT|K|R|6|12|0|0||0|0|Back foot on a chair or sofa. Drop the back knee straight down; front knee follows the toes. Reps per leg.
box_squat|Sit-to-stand from chair|H||SQUAT||R|10|20|0|0|bw_squat|1|0|Sit down slowly on a chair, touch lightly, stand without rocking. Good for sore knees.
wall_sit|Wall sit|H||SQUAT||T|30|75|0|0||1|0|Back flat on the wall, thighs level, knees over ankles. Breathe.
goblet|Goblet squat|H|DB|SQUAT||R|8|15|1|2|||1|10|Hold one dumbbell at your chest, elbows inside the knees, sit down between your heels.
kb_goblet|Kettlebell goblet squat|H|KB|SQUAT||R|8|15|1|4|||1|12|Hold the bell by the horns at your chest, sit down between your heels, stand tall.
back_squat|Barbell back squat|G||SQUAT|KB|R|5|10|1|2.5|||1|30|Bar on the upper back, brace the belly, sit down to parallel, drive up. Use the safety bars.
leg_press|Leg press|G||SQUAT||R|8|15|1|10|||1|60|Feet mid-platform, lower until knees are at 90°, press without locking the knees.
smith_squat|Smith machine squat|G||SQUAT|K|R|8|12|1|5|||1|30|Feet slightly in front, sit back and down, keep the chest up.
glute_bridge|Glute bridge|H||HINGE||R|12|20|0|0|sl_bridge|1|0|Lying on your back, feet flat, push the hips up and squeeze the glutes for a second at the top.
sl_bridge|Single-leg glute bridge|H||HINGE||R|8|15|0|0||0|0|One foot on the floor, the other leg straight. Hips level as you lift. Reps per leg.
superman|Superman hold|H||HINGE|B|T|20|45|0|0||1|0|Face down, lift arms, chest and legs a little off the floor, look at the floor.
good_morning|Hip hinge (good morning)|H||HINGE|B|R|12|20|0|0||1|0|Hands on your head, soft knees, push the hips back with a flat back until you feel the hamstrings.
db_rdl|Dumbbell Romanian deadlift|H|DB|HINGE|B|R|8|15|1|2|||1|10|Dumbbells in front of the thighs, push the hips back, slide them down to mid-shin with a flat back, stand up.
kb_swing|Kettlebell swing|H|KB|HINGE|B|R|12|25|1|4|||1|12|Hike the bell back between the legs, snap the hips forward so it floats to chest height. Arms just guide it.
band_pullthrough|Band pull-through|H|BANDS|HINGE||R|12|20|0|0|||1|0|Band anchored low behind you, between the legs. Hinge back, then squeeze the glutes to stand.
rdl|Romanian deadlift|G||HINGE|B|R|6|12|1|2.5|||1|30|Bar at the thighs, hips back, bar slides down the legs to mid-shin, flat back, stand up.
hip_thrust|Hip thrust|G||HINGE||R|8|15|1|5|||1|30|Upper back on the bench, bar on the hips (with a pad), drive up until your body is flat, squeeze.
leg_curl|Lying leg curl|G||HINGE||R|10|15|1|2.5|||1|20|Hips pressed into the pad, curl the heels up, lower slowly.
back_ext|Back extension|G||HINGE|B|R|10|20|0|0|||1|0|Hips on the pad, lower with a flat back, rise until your body is straight. Don't arch beyond.
rev_lunge|Reverse lunge|H||LUNGE|K|R|8|15|0|0|bulgarian|1|0|Step back, drop the back knee toward the floor, push through the front heel to return. Reps per leg.
step_up|Step-up onto chair|H||LUNGE||R|8|15|0|0||1|0|A sturdy chair or step. Whole foot up, push through that heel, control the way down. Reps per leg.
db_lunge|Dumbbell reverse lunge|H|DB|LUNGE|K|R|8|12|1|2|||1|8|A dumbbell in each hand, step back, knee toward the floor, drive up. Reps per leg.
walk_lunge|Walking lunges|G||LUNGE|K|R|8|14|1|2|||1|10|Dumbbells at your sides, long steps, back knee nearly touches. Reps per leg.
gym_stepup|Box step-up|G||LUNGE||R|8|12|1|2|||1|10|Dumbbells at your sides, step up onto a box with the whole foot, stand tall, step down slowly. Reps per leg.
incline_pu|Incline push-up (hands on table)|H||PUSH||R|8|20|0|0|pushup|1|0|Hands on a table or counter, body straight like a plank, lower the chest to the edge, push away.
knee_pu|Knee push-up|H||PUSH||R|8|20|0|0|pushup|0|0|Knees down, hips in line with the shoulders, chest to the floor.
pushup|Push-up|H||PUSH|S|R|6|20|0|0|decline_pu|0|0|Hands under the shoulders, body straight, elbows at about 45°, chest to the floor.
decline_pu|Decline push-up (feet on chair)|H||PUSH|S|R|6|15|0|0||0|0|Feet on a chair, body straight, chest to the floor. Harder on the upper chest.
db_floor|Dumbbell floor press|H|DB|PUSH||R|8|15|1|2|||1|10|Lying on the floor, dumbbells over the chest, lower until the elbows touch the floor, press up.
db_bench|Dumbbell bench press|H|DB,BENCH|PUSH||R|8|15|1|2|||1|10|On the bench, lower the dumbbells to the sides of the chest, press up together.
band_press|Band chest press|H|BANDS|PUSH||R|12|20|0|0|||1|0|Band behind your back (or anchored), press forward until the arms are straight, return slowly.
bench|Bench press|G||PUSH|S|R|5|10|1|2.5|||1|30|Shoulder blades pinched, feet planted, bar to the lower chest, press up. Use a spotter or safeties.
incline_db|Incline dumbbell press|G||PUSH||R|8|12|1|2|||1|12|Bench at 30°, dumbbells to the upper chest, press up and slightly together.
chest_press|Chest press machine|G||PUSH||R|10|15|1|5|||1|25|Handles at mid-chest, press out, return slowly without letting the stack rest.
pike_pu|Pike push-up|H||PRESS|S|R|6|15|0|0||1|0|Hips high like an upside-down V, lower the head toward the floor between the hands, press back.
db_press|Dumbbell shoulder press|H|DB|PRESS|S|R|8|12|1|2|||1|8|Seated or standing, dumbbells at the shoulders, press overhead, ribs down.
band_ohp|Band overhead press|H|BANDS|PRESS|S|R|10|20|0|0|||1|0|Stand on the band, press the handles overhead, lower slowly.
db_lateral|Dumbbell lateral raise|H|DB|PRESS||R|12|20|1|1|||1|4|Slight bend in the elbows, raise the arms to shoulder height, lower slowly.
ohp_machine|Shoulder press machine|G||PRESS|S|R|8|12|1|5|||1|20|Handles at shoulder height, press up, lower under control.
gym_db_press|Seated dumbbell press|G||PRESS|S|R|8|12|1|2|||1|10|Bench upright, dumbbells at the shoulders, press up, back against the pad.
lateral|Lateral raise|G||PRESS||R|12|20|1|1|||1|5|Slight bend in the elbows, lift to shoulder height, lower slowly.
face_pull|Cable face pull|G||PRESS||R|12|20|1|2.5|||1|15|Rope at face height, pull toward the eyes with the elbows high, squeeze the upper back.
towel_row|Table row (under a sturdy table)|H||ROW||R|6|15|0|0||1|0|Lie under a solid table, grip the edge, body straight, pull the chest up to it.
door_row|Doorway row|H||ROW||R|10|20|0|0|towel_row|1|0|Hold both sides of a door frame, lean back with straight arms, pull yourself in, squeeze the shoulder blades.
db_row|One-arm dumbbell row|H|DB|ROW||R|8|15|1|2|||1|12|Hand and knee on a chair or bench, pull the dumbbell to your hip, elbow close to the body. Reps per arm.
band_row|Band row|H|BANDS|ROW||R|12|20|0|0|||1|0|Band around a post or your feet, pull the handles to the ribs, squeeze the shoulder blades.
band_apart|Band pull-apart|H|BANDS|ROW||R|15|25|0|0|||1|0|Arms straight in front, pull the band apart to your chest, squeeze between the shoulder blades.
cable_row|Seated cable row|G||ROW||R|8|15|1|5|||1|30|Sit tall, pull the handle to your belly, shoulders down and back, return slowly.
chest_row|Chest-supported row|G||ROW||R|8|12|1|2|||1|12|Chest on an incline bench, dumbbells hanging, row them to the ribs.
bb_row|Barbell row|G||ROW|B|R|6|12|1|2.5|||1|30|Hinge forward with a flat back, pull the bar to the lower ribs.
pullup|Pull-up|H|BAR|PULL|S|R|3|10|0|0||1|0|Hang with straight arms, pull until the chin is over the bar, lower all the way. Use a band to help if needed.
neg_pullup|Slow negative pull-up|H|BAR|PULL|S|R|3|8|0|0|pullup|1|0|Jump to the top position and lower yourself as slowly as you can (3–5 s).
band_pulldown|Band pull-down|H|BANDS|PULL||R|12|20|0|0|||1|0|Band anchored high, pull it down to your chest with the elbows going to your sides.
db_pullover|Dumbbell pullover|H|DB|PULL|S|R|10|15|1|2|||1|8|Lying down, one dumbbell held over the chest with both hands, lower it behind the head with soft elbows, pull back.
superman_pull|Prone Y-T raise|H||PULL||R|10|15|0|0||1|0|Face down, arms out in a Y then a T, lift them off the floor with the thumbs up. Gentle on the shoulders.
pulldown|Lat pull-down|G||PULL||R|8|15|1|5|||1|30|Hands a bit wider than the shoulders, pull the bar to the upper chest, elbows down to your sides.
assist_pullup|Assisted pull-up machine|G||PULL||R|6|12|1|5|||1|30|Kneel on the pad, pull until the chin is over the bar. Less assistance = harder (the kg here is the help).
plank|Plank|H||CORE||T|20|60|0|0||1|0|Forearms down, body straight from head to heels, squeeze the glutes, breathe.
side_plank|Side plank|H||CORE|S|T|15|45|0|0||1|0|On one forearm, hips up in a straight line. Time per side.
dead_bug|Dead bug|H||CORE||R|8|16|0|0||1|0|On your back, arms and knees up. Lower the opposite arm and leg slowly, keep the lower back on the floor.
bird_dog|Bird dog|H||CORE||R|8|14|0|0||1|0|On hands and knees, reach one arm and the opposite leg out long, hold a second. Reps per side.
mountain|Mountain climbers|H||CORE|K|T|20|45|0|0||1|0|Plank position, drive the knees to the chest one after the other, quick but controlled.
hollow|Hollow hold|H||CORE|B|T|15|40|0|0||1|0|On your back, lower back pressed down, arms and legs long and just off the floor.
hang_knee|Hanging knee raise|H|BAR|CORE||R|8|15|0|0||1|0|Hang from the bar, curl the knees up to the chest without swinging.
pallof|Pallof press|G||CORE||R|10|15|1|2.5|||1|10|Side-on to the cable, press the handle straight out and hold 2 s, don't let it twist you. Reps per side.
cable_crunch|Cable crunch|G||CORE|B|R|10|20|1|2.5|||1|20|Kneel with the rope by your head, curl the ribs toward the hips.
gym_plank|Plank|G||CORE||T|20|60|0|0|||1|0|Forearms down, body straight from head to heels, squeeze the glutes, breathe.
jacks|Jumping jacks|H||CARDIO|K|T|20|40|0|0||1|0|Light on the toes, arms overhead as the feet go out.
march|Fast march in place|H||CARDIO||T|30|60|0|0||1|0|Knees up to hip height, pump the arms. Easy on the knees.
high_knees|High knees|H||CARDIO|K|T|20|40|0|0||1|0|Run in place, knees up to hip height, quick feet.
burpee|Burpees|H||CARDIO|KB|T|20|40|0|0||1|0|Squat, hands down, jump the feet back to a plank, back in, stand or jump up.
shadow_box|Shadow boxing|H||CARDIO||T|30|60|0|0||1|0|Light on your feet, quick straight punches and hooks, keep moving.
bike|Bike intervals|G||CARDIO||T|20|45|0|0||1|0|Hard pedalling for the work time, easy spinning in the rest.
rower|Rowing machine intervals|G||CARDIO|B|T|20|45|0|0||1|0|Legs, then body, then arms. Hard strokes in the work time, easy in the rest.
incline_walk|Incline treadmill walk|G||CARDIO||T|30|60|0|0||1|0|Steep incline, brisk pace, don't hold the rails.
"""

    val all: List<Ex> by lazy {
        RAW.trim().lines().map { l ->
            val p = l.split('|')
            Ex(p[0], p[1], p[2], p[3], p[4], p[5], p[6] == "T", p[7].toInt(), p[8].toInt(), p[9] == "1", p[10].toFloatOrNull() ?: 0f,
                p[11], p[12] == "1", p[13].toFloatOrNull() ?: 0f, p[14])
        }
    }
    private val byId by lazy { all.associateBy { it.id } }
    fun get(id: String) = byId[id]
}

/** A step of a session: an exercise with sets, or a timed block (warm-up, intervals). */
class Step(
    val ex: Ex?, val title: String, val sets: Int, val rest: Int,
    val slotKey: String,
    /** For intervals: seconds of work and rest. */
    val work: Int = 0, val off: Int = 0, val text: String = "",
)

class Session(val name: String, val place: Int, val steps: List<Step>) {
    val minutes: Int get() = steps.sumOf { s ->
        when {
            s.ex == null && s.work > 0 -> s.sets * (s.work + s.off) / 60
            s.ex == null -> 5
            else -> (s.sets * (45 + s.rest)) / 60
        }
    }
}

object Planner {
    private val TEMPLATES = mapOf(
        "Full body A" to listOf("SQUAT", "PUSH", "ROW", "HINGE", "PRESS", "CORE", "LUNGE"),
        "Full body B" to listOf("HINGE", "PRESS", "PULL", "LUNGE", "PUSH", "CORE", "SQUAT"),
        "Upper body A" to listOf("PUSH", "ROW", "PRESS", "PULL", "CORE", "PUSH", "ROW"),
        "Upper body B" to listOf("PRESS", "PULL", "PUSH", "ROW", "CORE", "PRESS", "PULL"),
        "Lower body A" to listOf("SQUAT", "HINGE", "LUNGE", "CORE", "HINGE", "SQUAT", "CORE"),
        "Lower body B" to listOf("HINGE", "SQUAT", "LUNGE", "CORE", "SQUAT", "HINGE", "CORE"),
        "Cardio + core" to listOf("CORE", "CORE"),
    )

    /** Session names for the training days of the week, in order. */
    fun weekNames(trainDays: Int, week: Long): List<String> {
        val flip = week % 2 == 1L
        return when {
            trainDays <= 3 -> List(trainDays) { i -> if ((i % 2 == 0) != flip) "Full body A" else "Full body B" }
            trainDays == 4 -> listOf("Upper body A", "Lower body A", "Upper body B", "Lower body B")
            trainDays == 5 -> listOf("Upper body A", "Lower body A", "Cardio + core", "Full body A", "Full body B")
            else -> listOf("Upper body A", "Lower body A", "Cardio + core", "Upper body B", "Lower body B", "Cardio + core").take(trainDays)
        }
    }

    /** Which session falls on a date (null = rest day), and where (1 home, 2 gym). */
    fun sessionFor(st: Store, date: java.time.LocalDate): Pair<String, Int>? {
        val p = st.profile
        val dow = date.dayOfWeek.value - 1
        val planned = p.days[dow]
        if (planned == 0 && st.placeToday[date.toString()] == null) return null
        val trainIdx = (0 until 7).filter { p.days[it] > 0 }
        val week = java.time.temporal.ChronoUnit.WEEKS.between(java.time.LocalDate.parse(p.started).with(java.time.DayOfWeek.MONDAY), date.with(java.time.DayOfWeek.MONDAY))
        val names = weekNames(trainIdx.size.coerceAtLeast(1), week)
        val i = trainIdx.indexOf(dow).let { if (it < 0) 0 else it }
        val place = st.placeToday[date.toString()] ?: planned.coerceAtLeast(1)
        return names[i.coerceIn(0, names.size - 1)] to place
    }

    fun candidates(st: Store, pattern: String, place: Int): List<Ex> {
        val p = st.profile
        val w = if (place == 2) "G" else "H"
        return Exercises.all.filter { e ->
            e.base && e.pattern == pattern && e.where.contains(w) && e.okFor(p.limits) &&
                (place == 2 || e.needs.isEmpty() || e.needs.split(',').all { it in p.equip })
        }.sortedByDescending { if (place == 1) it.needs.length else 0 }   // at home, prefer the moves that use your equipment
    }

    /** The variant to show now: a bodyweight base steps up its chain as it gets easy. */
    fun current(st: Store, base: Ex): Ex {
        var e = base
        repeat(st.ex[base.id]?.level ?: 0) { e = Exercises.get(e.next)?.takeIf { it.okFor(st.profile.limits) } ?: return e }
        return e
    }

    fun build(st: Store, name: String, place: Int, date: java.time.LocalDate): Session {
        val p = st.profile
        val strengthSlots = when { p.minutes <= 20 -> 4; p.minutes <= 30 -> 5; p.minutes <= 45 -> 6; else -> 7 }
        val sets = if (p.minutes <= 20) 2 else 3
        val block = java.time.temporal.ChronoUnit.WEEKS.between(java.time.LocalDate.parse(p.started), date) / 4
        val steps = ArrayList<Step>()
        steps.add(Step(null, "Warm-up", 1, 0, "warm", text = if (place == 2)
            "5 minutes easy on the bike or rower, then: 10 arm circles each way, 10 hip circles, 10 bodyweight squats, 5 inchworms."
            else "1 minute marching in place, 10 arm circles each way, 10 hip circles, 10 bodyweight squats, 5 inchworms, 30 s easy jog in place."))
        val slots = TEMPLATES[name] ?: TEMPLATES.getValue("Full body A")
        val cardioDay = name.startsWith("Cardio")
        if (cardioDay) {
            val c = pick(st, "$name:main:$place", "CARDIO", place, block, 0)
            val mins = (p.minutes - 10).coerceIn(15, 40)
            steps.add(Step(c, if (place == 2) "Steady cardio" else "Cardio circuit", (mins * 60) / 60, 0, "$name:main:$place",
                work = 40, off = 20, text = "$mins minutes, 40 s work / 20 s easy. You should be able to talk in short sentences."))
        }
        val used = HashSet<String>()
        slots.take(if (cardioDay) 2 else strengthSlots).forEachIndexed { i, pat ->
            val key = "$name:$i:$place"
            val e = pick(st, key, pat, place, block, i, used) ?: return@forEachIndexed
            used.add(e.id)
            val big = i < 2 && !cardioDay
            steps.add(Step(current(st, e), current(st, e).name, if (big) sets + (if (p.minutes >= 60) 1 else 0) else sets, if (big) 90 else 60, key))
        }
        if (!cardioDay && p.minutes >= 30) {
            val c = pick(st, "$name:fin:$place", "CARDIO", place, block, 9)
            val rounds = when { p.minutes <= 30 -> 6; p.minutes <= 45 -> 8; else -> 10 }
            if (c != null) steps.add(Step(c, "Finisher: ${c.name}", rounds, 0, "$name:fin:$place", work = 30, off = 30,
                text = "$rounds rounds of 30 s hard, 30 s easy."))
        }
        return Session(name, place, steps)
    }

    private fun pick(st: Store, key: String, pattern: String, place: Int, block: Long, i: Int, used: Set<String> = emptySet()): Ex? {
        st.swaps[key]?.let { id -> Exercises.get(id)?.let { return it } }
        val c = candidates(st, pattern, place).filter { it.id !in used }
        if (c.isEmpty()) return null
        // Keep the same exercise for 4 weeks so it can progress, then rotate; at home stay on the equipment ones.
        val top = if (place == 1 && c.first().needs.isNotEmpty()) c.filter { it.needs.isNotEmpty() } else c
        return top[((block + i) % top.size).toInt()]
    }

    /** Alternatives for a step, same movement. */
    fun alternatives(st: Store, step: Step, place: Int): List<Ex> =
        step.ex?.let { e -> candidates(st, e.pattern, place).filter { it.id != e.id } } ?: emptyList()

    fun state(st: Store, e: Ex): ExState = st.ex.getOrPut(e.id) { ExState(e.startKg, e.lo) }

    /**
     * After the last set: aim higher next time if every set reached the target (more reps, then more weight or a
     * harder variant), lower if it was too hard.
     * [feel]: -1 too hard, 0 good, 1 too easy.
     */
    fun progress(st: Store, step: Step, done: List<Pair<Int, Float>>, feel: Int): String {
        val e = step.ex ?: return ""
        val s = state(st, e)
        if (done.isEmpty()) return ""
        if (e.weighted) s.kg = done.maxOf { it.second }
        val inc = if (e.timed) 5 else if (feel == 1) 2 else 1
        val allHit = done.all { it.first >= s.reps }
        val base = Exercises.all.firstOrNull { b -> b.base && b.pattern == e.pattern && current(st, b).id == e.id && b.id != e.id }
        return when {
            feel == -1 || done.any { it.first < e.lo } -> {
                if (e.weighted && s.reps <= e.lo) { s.kg = (s.kg - e.step).coerceAtLeast(0f); s.reps = e.lo; "Next time: ${fmtKg(s.kg)}" }
                else if (!e.weighted && s.reps <= e.lo && base != null) { st.ex[base.id]?.let { it.level = (it.level - 1).coerceAtLeast(0) }; "Next time: an easier version" }
                else { s.reps = (s.reps - inc).coerceAtLeast(e.lo); "Next time: ${s.reps}${if (e.timed) " s" else " reps"}" }
            }
            allHit -> {
                s.reps += inc
                if (s.reps > e.hi) {
                    if (e.weighted) { s.kg += e.step; s.reps = e.lo; "Stronger! Next time: ${fmtKg(s.kg)} × ${s.reps}" }
                    else if (e.next.isNotEmpty() && Exercises.get(e.next) != null) {
                        val b = base ?: e
                        val bs = state(st, b); bs.level += 1
                        val n = Exercises.get(e.next)!!
                        state(st, n).reps = n.lo
                        "Level up! Next time: ${n.name}"
                    } else { s.reps = e.hi; "At the top: slow the reps down to make it harder" }
                } else "Next time: ${s.reps}${if (e.timed) " s" else " reps"}${if (e.weighted) " at ${fmtKg(s.kg)}" else ""}"
            }
            else -> "Same again next time"
        }
    }

    fun fmtKg(k: Float) = if (k % 1f == 0f) "${k.toInt()} kg" else "${"%.1f".format(k)} kg"
}
