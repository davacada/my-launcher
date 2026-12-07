package com.davacada.foco

/**
 * Everything Foco asks of the console, in Congo's own OSC words (Congo 6.3 and newer):
 * masters, the main playback, direct selects, and the parameters of whatever is selected.
 * Recording and updating go through Congo macros the user records once on the desk.
 */
class Congo(private val link: OscLink) {
    // masters (playback faders)
    fun masterLevel(x: Int, v: Float) = link.sendLatest("/masters/fader/$x", v)
    /** One message per press — Congo acts on every message it gets, so a "release" would count as a second press. */
    private fun trigger(addr: String, down: Boolean) { if (down) link.send(addr) }

    fun masterKey(x: Int, down: Boolean) = trigger("/masters/key/$x", down)
    fun masterFlash(x: Int, down: Boolean) = link.send("/masters/flash/$x", if (down) 1f else 0f)
    fun masterPage(p: Int) = link.send("/masters/page/$p")
    fun masterGoto(x: Int, step: Int) = macroLine("Go M$x,$step")

    // the main playback
    fun go(down: Boolean) = trigger("/mainplayback/go", down)
    fun back(down: Boolean) = trigger("/mainplayback/goback", down)
    fun pause(down: Boolean) = trigger("/mainplayback/pause", down)
    fun seqPlus(down: Boolean) = trigger("/mainplayback/seq+", down)
    fun seqMinus(down: Boolean) = trigger("/mainplayback/seq-", down)
    /** Jump the main playback to a step; [time] in seconds replaces the step's own timing. */
    fun gotoStep(step: Int, time: Float? = null) =
        macroLine("Go PB,$step" + (time?.let { "," + (if (it % 1f == 0f) it.toInt().toString() else it.toString()) } ?: ""))

    // direct selects: the console's 40 keys per page (channels, groups, palettes, presets …)
    fun selectPage(p: Int) = link.send("/directselects/page/$p")
    fun selectKey(k: Int, down: Boolean) = trigger("/directselects/key/$k", down)

    // channels by number (Cobalt 7.3 and newer)
    fun chanSelect(n: Int) = link.send("/cobalt/chan/select", n)
    fun chanAdd(n: Int) = link.send("/cobalt/chan/add", n)
    fun chanSubtract(n: Int) = link.send("/cobalt/chan/subtract", n)

    // what's selected on the console
    // drags are coalesced; [now] sends at once, in order with keys and macros (for looks and presets)
    fun intensity(v: Float, now: Boolean = false) = if (now) link.send("/parameter/intensity", v) else link.sendLatest("/parameter/intensity", v)
    fun hueSat(h: Float, s: Float, now: Boolean = false) = if (now) link.send("/parameter/huesaturation", h, s) else link.sendLatest("/parameter/huesaturation", h, s)
    fun panTilt(p: Float, t: Float, now: Boolean = false) = if (now) link.send("/parameter/pantilt", p, t) else link.sendLatest("/parameter/pantilt", p, t)

    // effects
    fun tap(x: Int = 1) = link.send("/effects/tap/$x")

    // desk keys (Cobalt 7.3 and newer): 1 = pressed, 0 = released, like a finger on the key
    fun key(name: String, down: Boolean) = link.send("/cobalt/key/$name", if (down) 1f else 0f)
    fun press(name: String) { key(name, true); key(name, false) }
    /** Hold [hold] and tap [tap] — the desk's "A & B". */
    fun combo(hold: String, tap: String) { key(hold, true); press(tap); key(hold, false) }

    // macros (record, update, record group, clear) and other Congo action macros
    fun macro(n: Int) = macroLine("Macro $n")
    private fun macroLine(s: String) = link.send("/actionmacro", s)

    /** Ask the console to send all its labels and fader levels. */
    fun refresh() = link.send("/refreshstatus")
}
