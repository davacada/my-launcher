package com.davacada.foco

import android.content.SharedPreferences

/** A cue the user keeps on the phone: its step number in the main playback and a name. */
class Cue(var step: Int, var name: String)

/** What Foco remembers between uses: the console, the theme, the macro numbers, cue names and saved positions. */
class Show(private val p: SharedPreferences) {
    var host = p.getString("host", "") ?: ""
    var sendPort = p.getInt("sendPort", 7000)
    var listenPort = p.getInt("listenPort", 8000)
    var theme = p.getString("theme", "clay") ?: "clay"
    var masters = p.getInt("masters", 10)
    var macroRecord = p.getInt("mRec", 901)
    var macroUpdate = p.getInt("mUpd", 902)
    var macroGroup = p.getInt("mGrp", 903)
    var macroClear = p.getInt("mClr", 904)
    var beamPage = p.getInt("beamPage", 3)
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
    }

    fun save() {
        p.edit()
            .putString("host", host).putInt("sendPort", sendPort).putInt("listenPort", listenPort)
            .putString("theme", theme).putInt("masters", masters)
            .putInt("mRec", macroRecord).putInt("mUpd", macroUpdate).putInt("mGrp", macroGroup).putInt("mClr", macroClear)
            .putInt("beamPage", beamPage).putInt("mPage", masterPage).putInt("sPage", selectPage).putString("tab", tab)
            .putFloat("fade", fadeTime ?: -1f)
            .putString("cues", cues.joinToString("\n") { "${it.step}\t${it.name.replace('\t', ' ').replace('\n', ' ')}" })
            .putString("spots", spots.joinToString(";") { it?.let { (a, b) -> "$a,$b" } ?: "" })
            .apply()
    }
}
