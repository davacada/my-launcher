package com.davacada.foco

/**
 * Everything Foco asks of the console, in Congo's own OSC words (Congo 6.3 and newer):
 * masters, the main playback, direct selects, and the parameters of whatever is selected.
 * Recording and updating go through Congo macros the user records once on the desk.
 */
class Congo(private val link: OscLink) {
    // masters (playback faders)
    fun masterLevel(x: Int, v: Float) = link.sendLatest("/masters/fader/$x", v)
    fun masterKey(x: Int, down: Boolean) = link.send("/masters/key/$x", if (down) 1f else 0f)
    fun masterFlash(x: Int, down: Boolean) = link.send("/masters/flash/$x", if (down) 1f else 0f)
    fun masterPage(p: Int) = link.send("/masters/page/$p", 1f)
    fun masterGoto(x: Int, step: Int) = macroLine("Go M$x,$step")

    // the main playback
    fun go(down: Boolean) = link.send("/mainplayback/go", if (down) 1f else 0f)
    fun back(down: Boolean) = link.send("/mainplayback/goback", if (down) 1f else 0f)
    fun pause(down: Boolean) = link.send("/mainplayback/pause", if (down) 1f else 0f)
    fun seqPlus(down: Boolean) = link.send("/mainplayback/seq+", if (down) 1f else 0f)
    fun seqMinus(down: Boolean) = link.send("/mainplayback/seq-", if (down) 1f else 0f)
    /** Jump the main playback to a step; [time] in seconds replaces the step's own timing. */
    fun gotoStep(step: Int, time: Float? = null) =
        macroLine("Go PB,$step" + (time?.let { "," + (if (it % 1f == 0f) it.toInt().toString() else it.toString()) } ?: ""))

    // direct selects: the console's 40 keys per page (channels, groups, palettes, presets …)
    fun selectPage(p: Int) = link.send("/directselects/page/$p", 1f)
    fun selectKey(k: Int, down: Boolean) = link.send("/directselects/key/$k", if (down) 1f else 0f)

    // what's selected on the console
    // drags are coalesced; [now] sends at once, in order with keys and macros (for looks and presets)
    fun intensity(v: Float, now: Boolean = false) = if (now) link.send("/parameter/intensity", v) else link.sendLatest("/parameter/intensity", v)
    fun hueSat(h: Float, s: Float, now: Boolean = false) = if (now) link.send("/parameter/huesaturation", h, s) else link.sendLatest("/parameter/huesaturation", h, s)
    fun panTilt(p: Float, t: Float, now: Boolean = false) = if (now) link.send("/parameter/pantilt", p, t) else link.sendLatest("/parameter/pantilt", p, t)

    // effects
    fun tap(x: Int = 1) = link.send("/effects/tap/$x", 1f)

    // macros (record, update, record group, clear) and other Congo action macros
    fun macro(n: Int) = macroLine("Macro $n")
    private fun macroLine(s: String) = link.send("/actionmacro", s)

    /** Ask the console to send all its labels and fader levels. */
    fun refresh() = link.send("/refreshstatus", 1f)
}
