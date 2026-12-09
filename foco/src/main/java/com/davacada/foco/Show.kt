package com.davacada.foco

import android.content.SharedPreferences

/** A cue the user keeps on the phone: its step number in the main playback and a name. */
class Cue(var step: Int, var name: String)

/** A group of channels, named on the phone. */
class Group(var name: String, val channels: MutableList<Int>, val id: Long = System.nanoTime()) {
    /** Its level when it's on a fader (0–1). */
    var level = 0f
}

/**
 * A look: what a set of channels should do — level, colour, where moving heads point.
 * Anything left null is left alone when the look is recalled.
 */
class Preset(var name: String, val channels: MutableList<Int>, var level: Float?, var colour: Pair<Float, Float>?, var position: Pair<Float, Float>?)

/** What Foco remembers between uses: the console, the theme, the macro numbers, cue names and saved positions. */
class Show(private val p: SharedPreferences) {
    var host = p.getString("host", "") ?: ""
    // Congo's defaults: it listens on 8000 (Input Port) and sends to 7000 (Output Port)
    var sendPort = p.getInt("sendPort", 8000)
    /** Consoles used before, newest first. */
    val recentHosts = ArrayList((p.getString("recent", "") ?: "").split(',').filter { it.isNotBlank() })
    var listenPort = p.getInt("listenPort", 7000)

    init {
        // early builds had the two ports the wrong way round: swap them once
        if (!p.getBoolean("ports2", false)) {
            if (sendPort == 7000 && listenPort == 8000) { sendPort = 8000; listenPort = 7000 }
            p.edit().putBoolean("ports2", true).putInt("sendPort", sendPort).putInt("listenPort", listenPort).apply()
        }
    }
    var theme = p.getString("theme", "clay") ?: "clay"
    // the Congo Kid has 40 masters: four banks of 10
    var masters = p.getInt("masters", 40).let { if (!p.getBoolean("masters40", false) && it == 10) 40 else it }
    /** Which bank of 10 the Faders tab shows: 0 = 1–10, 1 = 11–20, 2 = 21–30, 3 = 31–40. */
    var masterBank = p.getInt("mBank", 0)
    /** Masters marked "in use" by hand, by "page:master" (for when the desk doesn't report them). */
    val usedMasters = HashSet((p.getString("usedM", "") ?: "").split(';').filter { it.isNotBlank() })
    var macroRecord = p.getInt("mRec", 901)
    var macroUpdate = p.getInt("mUpd", 902)
    var macroGroup = p.getInt("mGrp", 903)
    var macroClear = p.getInt("mClr", 904)
    var macroPreset = p.getInt("mPre", 905)
    val looks = ArrayList<Preset>()
    var beamPage = p.getInt("beamPage2", 5)
    var focusPage = p.getInt("focusPage", 4)
    /** The pad is a view of the stage from above: up = back. These turn it round if the heads hang the other way. */
    var flipTilt = p.getBoolean("flipTilt", true)
    var flipPan = p.getBoolean("flipPan", false)
    /** Heads hung sideways: up/down on the pad moves pan, left/right moves tilt. */
    var swapAxes = p.getBoolean("swapAxes", true)
    /** Where Foco last pointed the heads (pad coordinates), kept between uses. */
    var lastPan = p.getFloat("lastPan", 0.5f)
    var lastTilt = p.getFloat("lastTilt", 0.5f)
    var moveSection = p.getString("moveSection", "position") ?: "position"
    /** How many of the console's 5 direct-select pages hold channels (40 each): 5 → channels 1–200. */
    var channelPages = p.getInt("chPages", 5)
    /**
     * Where each direct-select page starts (40 channels each). The default fits IKC Šentjur's rig:
     * circuits R1–R77 on pages 1–2, the RGBW LEDs (CH131–CH241) on pages 3–5.
     */
    val bankStart = (p.getString("banks", null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 5 } ?: listOf(1, 41, 131, 171, 211)).toIntArray()
    /** The direct-select page (1–5) that holds channel [n], or null if it's on none of the channel pages. */
    /** Cobalt 7.3 or newer: channels are selected by number (no direct-select pages needed). */
    var cobalt73 = p.getBoolean("cobalt73", true)
    /** Record, Update, groups and presets with the desk's own keys (Cobalt 7.3+), instead of macros. */
    var deskKeys = p.getBoolean("deskKeys", true)
    val direct get() = cobalt73 && deskKeys
    /** Can Foco select channel [n] on the console? */
    fun canSelect(n: Int) = if (cobalt73) n in 1..512 else bankOf(n) != null
    fun bankOf(n: Int): Int? = (0 until channelPages).firstOrNull { n >= bankStart[it] && n < bankStart[it] + 40 }?.plus(1)
    /** Lights on the Stage tab given another console channel than the plan's number, by id ("R19", "CH131"). */
    val fixtureChannel = HashMap<String, Int>()
    val channelNames = HashMap<Int, String>()
    val groups = ArrayList<Group>()
    /** Names given to master faders on the phone, by "page:master". */
    val masterNames = HashMap<String, String>()
    /** Faders given a group instead of a console master, by "page:master" → group id. */
    val faderGroups = HashMap<String, Long>()
    fun groupOn(page: Int, x: Int): Group? = faderGroups["$page:$x"]?.let { id -> groups.firstOrNull { it.id == id } }
    var masterPage = p.getInt("mPage", 1)
    var selectPage = p.getInt("sPage", 1)
    var tab = p.getString("tab", "cues") ?: "cues"
    var fadeTime: Float? = p.getFloat("fade", -1f).takeIf { it >= 0f }
    val cues = ArrayList<Cue>()
    /** Eight saved pan/tilt spots, null when empty. */
    val spots = arrayOfNulls<Pair<Float, Float>>(8)

    init {
        p.getString("cues", null)?.lines()?.forEach { l ->
            val t = l.split('\t'); t.getOrNull(0)?.toIntOrNull()?.let { cues.add(Cue(it, t.getOrElse(1) { "" })) }
        }
        p.getString("spots", null)?.split(';')?.forEachIndexed { i, s ->
            if (i < 8) s.split(',').let { if (it.size == 2) spots[i] = (it[0].toFloatOrNull() ?: 0.5f) to (it[1].toFloatOrNull() ?: 0.5f) }
        }
        cues.sortBy { it.step }
        p.getString("chNames", null)?.lines()?.forEach { l -> val t = l.split('\t'); t.getOrNull(0)?.toIntOrNull()?.let { n -> t.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { channelNames[n] = it } } }
        p.getString("groups", null)?.lines()?.forEach { l ->
            val t = l.split('\t')
            if (t.size >= 2) groups.add(Group(t[0], t[1].split(',').mapNotNull { it.toIntOrNull() }.toMutableList(), t.getOrNull(2)?.toLongOrNull() ?: (System.nanoTime() + groups.size)).apply { level = t.getOrNull(3)?.toFloatOrNull() ?: 0f })
        }
        p.getString("looks", null)?.lines()?.forEach { l ->
            val t = l.split('\t')
            fun pair(x: String?) = x?.split(',')?.takeIf { it.size == 2 }?.let { (a, b) -> (a.toFloatOrNull() ?: return@let null) to (b.toFloatOrNull() ?: return@let null) }
            if (t.size >= 5) looks.add(Preset(t[0], t[1].split(',').mapNotNull { it.toIntOrNull() }.toMutableList(), t[2].toFloatOrNull(), pair(t[3]), pair(t[4])))
        }
        p.getString("fixCh", null)?.split(';')?.forEach { e -> e.split('=').takeIf { it.size == 2 }?.let { (k, v) -> v.toIntOrNull()?.let { fixtureChannel[k] = it } } }
        p.getString("faderGroups", null)?.lines()?.forEach { l -> val t = l.split('\t'); if (t.size == 2) t[1].toLongOrNull()?.let { faderGroups[t[0]] = it } }
        p.getString("mNames", null)?.lines()?.forEach { l -> val t = l.split('\t'); if (t.size == 2 && t[1].isNotBlank()) masterNames[t[0]] = t[1] }
    }

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ')

    fun save() {
        p.edit()
            .putString("recent", (listOf(host) + recentHosts).filter { it.isNotBlank() }.distinct().take(4).joinToString(","))
            .putString("host", host).putInt("sendPort", sendPort).putInt("listenPort", listenPort)
            .putString("theme", theme).putInt("masters", masters).putBoolean("masters40", true).putInt("mBank", masterBank)
            .putString("usedM", usedMasters.joinToString(";"))
            .putInt("mRec", macroRecord).putInt("mUpd", macroUpdate).putInt("mGrp", macroGroup).putInt("mClr", macroClear).putInt("mPre", macroPreset)
            .putString("looks", looks.joinToString("\n") { k -> "${clean(k.name)}\t${k.channels.joinToString(",")}\t${k.level ?: ""}\t${k.colour?.let { "${it.first},${it.second}" } ?: ""}\t${k.position?.let { "${it.first},${it.second}" } ?: ""}" })
            .putInt("beamPage2", beamPage).putInt("focusPage", focusPage).putBoolean("flipTilt", flipTilt).putBoolean("flipPan", flipPan).putBoolean("swapAxes", swapAxes)
            .putFloat("lastPan", lastPan).putFloat("lastTilt", lastTilt).putString("moveSection", moveSection).putInt("chPages", channelPages)
            .putString("banks", bankStart.joinToString(",")).putBoolean("cobalt73", cobalt73).putBoolean("deskKeys", deskKeys)
            .putString("fixCh", fixtureChannel.entries.joinToString(";") { "${it.key}=${it.value}" })
            .putString("chNames", channelNames.entries.sortedBy { it.key }.joinToString("\n") { "${it.key}\t${clean(it.value)}" })
            .putString("groups", groups.joinToString("\n") { "${clean(it.name)}\t${it.channels.joinToString(",")}\t${it.id}\t${it.level}" })
            .putString("faderGroups", faderGroups.entries.joinToString("\n") { "${it.key}\t${it.value}" })
            .putString("mNames", masterNames.entries.joinToString("\n") { "${it.key}\t${clean(it.value)}" }).putInt("mPage", masterPage).putInt("sPage", selectPage).putString("tab", tab)
            .putFloat("fade", fadeTime ?: -1f)
            .putString("cues", cues.joinToString("\n") { "${it.step}\t${it.name.replace('\t', ' ').replace('\n', ' ')}" })
            .putString("spots", spots.joinToString(";") { it?.let { (a, b) -> "$a,$b" } ?: "" })
            .apply()
    }
}
