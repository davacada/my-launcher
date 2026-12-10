package com.davacada.foco

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.min

/**
 * Foco: a phone remote for ETC Congo / Congo Kid, over OSC.
 * Faders (masters), cues (main playback, record & update), select (direct selects, groups),
 * colour (hue & saturation of LED fixtures) and move (pan & tilt of moving heads).
 */
class FocoActivity : Activity() {

    private lateinit var show: Show
    private lateinit var link: OscLink
    private lateinit var congo: Congo
    private lateinit var updater: Updater
    private var updateKey: Key? = null
    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var status: TextView
    private val fonts = HashMap<String, Pair<Typeface, Typeface>>()

    // what the console has told us
    private val masterLevel = HashMap<Int, Float>()
    private val masterLabel = HashMap<Int, String>()
    private val masterPageLabel = HashMap<Int, String>()
    private val selectPageLabel = HashMap<Int, String>()
    private val faderViews = HashMap<Int, Fader>()
    private val faderText = HashMap<Int, TextView>()
    private var relabel = false

    // what the phone keeps track of
    private var intensity = 0f
    private var hue = 0f; private var sat = 0f
    private var pan = 0.5f; private var tilt = 0.5f
    private var fine = false
    private var lastCue: Int? = null
    private val taps = ArrayList<Long>()
    private var bpm = 0

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float) = v * resources.displayMetrics.density

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        Look.d = resources.displayMetrics.density
        show = Show(getSharedPreferences("foco", Context.MODE_PRIVATE))
        intent?.getStringExtra("theme")?.let { show.theme = it }
        intent?.getStringExtra("tab")?.let { show.tab = it }
        intent?.getStringExtra("section")?.let { show.moveSection = it }
        intent?.getIntExtra("bank", -1)?.takeIf { it >= 0 }?.let { show.masterBank = it }
        intent?.getStringExtra("host")?.let { show.host = it }
        intent?.getIntExtra("sendPort", 0)?.takeIf { it > 0 }?.let { show.sendPort = it }
        if (intent?.getBooleanExtra("demo", false) == true) demo()
        if (intent?.getBooleanExtra("demo", false) != true) { pan = show.lastPan; tilt = show.lastTilt }
        link = OscLink({ a, v -> onConsole(a, v) }, { updateStatus() })
        link.configure(show.host, show.sendPort, show.listenPort)
        congo = Congo(link)
        updater = Updater(this) { showUpdate() }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this)
        setContentView(root)
        root.setOnApplyWindowInsetsListener { v, ins ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            } else @Suppress("DEPRECATION") v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
            ins
        }
        build()
        if (show.host.isNotEmpty()) congo.refresh()
        intent?.getStringExtra("press")?.let { root.postDelayed({ testPress(it) }, 1500) }
        if (intent?.getBooleanExtra("settings", false) == true) root.post { openSettings() }
        when (intent?.getStringExtra("open")) {
            "group" -> root.postDelayed({ newGroup() }, 800)
            "cue" -> root.postDelayed({ editCue(null) }, 800)
            "name" -> root.postDelayed({ renameMaster(1, 2) }, 800)
            "tofader" -> root.postDelayed({ show.groups.firstOrNull()?.let { groupToFader(it) } }, 800)
            "groupmenu" -> root.postDelayed({ show.groups.firstOrNull()?.let { editGroup(it) } }, 800)
            "lookmenu" -> root.postDelayed({ show.looks.firstOrNull()?.let { lookMenu(it) } }, 800)
            "look" -> root.postDelayed({ hue = 0.62f; sat = 1f; colourTouched = true; saveLook(null) }, 800)
        }
        if (intent?.getBooleanExtra("update", false) == true) root.post { openSettings(); root.postDelayed({ if (updater.step == Updater.Step.AVAILABLE) updater.install() }, 6000) }
    }

    override fun onNewIntent(i: android.content.Intent) {
        super.onNewIntent(i)
        if (i.action == Updater.ACTION_INSTALLED) updater.onResult(i)
    }

    private fun showUpdate() {
        val k = updateKey ?: return
        val st = updater.step
        k.label = when (st) {
            Updater.Step.AVAILABLE -> "Update to build ${updater.newBuild}"
            Updater.Step.DOWNLOADING, Updater.Step.INSTALLING, Updater.Step.CHECKING -> "Updating Foco"
            else -> "Check for updates"
        }
        if (st == Updater.Step.CHECKING) k.label = "Checking…"
        k.role = if (st == Updater.Step.AVAILABLE) Key.Role.ACCENT else Key.Role.NORMAL
        k.sub = updater.message.ifEmpty { "You have build ${updater.installed}" }
        k.invalidate()
    }

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); build() }
    override fun onPause() { super.onPause(); show.save() }
    override fun onDestroy() { link.close(); super.onDestroy() }

    // ---------------------------------------------------------------- look

    private fun font(file: String, w: Int): Typeface = try {
        Typeface.Builder(assets, "fonts/$file").setFontVariationSettings("'wght' $w").build()
    } catch (e: Exception) { if (w > 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }

    private fun fontsFor(t: Theme) = fonts.getOrPut(t.id) { font(t.font, t.weight) to font(t.font, if (t.font == "nunito.ttf") 800 else 700) }

    private fun applyTheme() {
        val t = Themes.byId(show.theme)
        Look.t = t
        val (f, b) = fontsFor(t); Look.face = f; Look.bold = b
        root.setBackgroundColor(t.bg)
        window.statusBarColor = t.bg; window.navigationBarColor = t.bg
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (t.dark) 0 else (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
    }

    private fun text(s: String, sp: Float, color: Int = Look.t.ink, bold: Boolean = false) = TextView(this).apply {
        text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color); typeface = if (bold) Look.bold else Look.face
        includeFontPadding = false
    }

    private fun key(label: String, sub: String? = null, role: Key.Role = Key.Role.NORMAL, size: Float = 16f) = Key(this, label, sub, role, size)

    private fun row(vararg v: Pair<View, Float>, h: Int = 64): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        for ((view, w) in v) addView(view, LinearLayout.LayoutParams(0, dp(h), w))
    }

    private fun lp(w: Int = -1, h: Int = -2, top: Int = 0) = LinearLayout.LayoutParams(w, h).apply { topMargin = dp(top) }

    private fun col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private val sideways get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    // ---------------------------------------------------------------- layout

    private val tabs = listOf("faders" to "Faders", "cues" to "Cues", "stage" to "Stage", "select" to "Select", "colour" to "Colour", "move" to "Move")

    private fun build() {
        applyTheme()
        root.removeAllViews()
        val t = Look.t
        val main = col()
        root.addView(main, FrameLayout.LayoutParams(-1, -1))

        // top: name, connection, settings
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), dp(6), dp(10), dp(2)) }
        top.addView(text("Foco", 26f, t.ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        status = text("", 13f, t.sub, true).apply {
            gravity = Gravity.CENTER; setPadding(dp(12), dp(7), dp(12), dp(7))
            setOnClickListener { openSettings() }
        }
        top.addView(status, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(4) })
        top.addView(key("⚙", role = Key.Role.QUIET, size = 20f).apply { onTap = { openSettings() }; contentDescription = "Settings" }, LinearLayout.LayoutParams(dp(56), dp(56)))
        main.addView(top, lp(h = dp(62)))

        content = FrameLayout(this)
        main.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))

        // tab bar
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), dp(4), dp(6), dp(6)) }
        for ((id, name) in tabs) {
            val cell = col().apply { gravity = Gravity.CENTER; isClickable = true; contentDescription = name }
            val icon = TabIcon(this, id).apply { on = show.tab == id }
            cell.addView(icon, LinearLayout.LayoutParams(dp(26), dp(26)))
            cell.addView(text(name, 11.5f, if (show.tab == id) t.accent else t.sub, show.tab == id).apply { gravity = Gravity.CENTER }, lp(top = 3))
            if (show.tab == id) cell.background = GradientDrawable().apply { cornerRadius = dpf(16f); setColor(Look.alpha(t.accent, if (t.dark) 0.14f else 0.12f)) }
            cell.setOnClickListener { if (show.tab != id) { show.tab = id; build() } }
            bar.addView(cell, LinearLayout.LayoutParams(0, dp(58), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        main.addView(bar, lp())
        showTab()
        updateStatus()
    }

    private fun showTab() {
        content.removeAllViews(); faderViews.clear(); faderText.clear()
        val v = when (show.tab) { "faders" -> fadersTab(); "select" -> selectTab(); "colour" -> colourTab(); "move" -> moveTab(); "stage" -> stageTab(); else -> cuesTab() }
        content.addView(v, FrameLayout.LayoutParams(-1, -1))
    }

    private fun updateStatus() {
        if (!::status.isInitialized) return
        val t = Look.t
        val (label, c) = when {
            show.host.isEmpty() -> "Set up console" to t.sub
            link.lastError != null -> "Can't reach" to 0xFFE0564B.toInt()
            link.replying -> "● Connected" to 0xFF3FAE6A.toInt()
            else -> "● Sending" to 0xFFE0A03B.toInt()
        }
        status.text = label; status.setTextColor(if (t.id == "stage") t.ink else c)
        status.background = GradientDrawable().apply { cornerRadius = dpf(18f); setColor(Look.alpha(if (t.id == "stage") t.ink else c, 0.14f)) }
        if (relabel) { relabel = false; root.removeCallbacks(rebuildTab); root.postDelayed(rebuildTab, 120) }
    }

    private val rebuildTab = Runnable { if (show.tab == "select" || show.tab == "faders" || show.tab == "move") showTab() }

    // ---------------------------------------------------------------- the console talking back

    private fun onConsole(addr: String, args: List<Any>) {
        val parts = addr.trim('/').split('/')
        val n = parts.lastOrNull()?.toIntOrNull()
        val f = (args.firstOrNull() as? Float) ?: (args.firstOrNull() as? Int)?.toFloat()
        val s = args.firstOrNull() as? String
        when {
            addr.startsWith("/masters/fader/") && n != null && f != null -> {
                masterLevel[n] = f; faderViews[n]?.value = f; faderText[n]?.text = "${(f * 100).toInt()}%"
            }
            addr.startsWith("/masters/page/label/") && n != null && s != null -> { masterPageLabel[n] = s; relabel = true }
            addr.startsWith("/masters/label/") && n != null && s != null -> { masterLabel[n] = s; relabel = true }
            addr.startsWith("/directselects/page/label/") && n != null && s != null -> { selectPageLabel[n] = s; relabel = true }
            // other ways a desk may report its masters (e.g. Cobalt's own /cobalt/... paths): a number and a label or level
            addr.lowercase().contains("master") && !addr.lowercase().contains("page") -> {
                val idx = n ?: parts.firstNotNullOfOrNull { it.toIntOrNull() } ?: (args.firstOrNull() as? Int)
                val label = args.firstOrNull { it is String } as? String
                val level = args.lastOrNull { it is Float } as? Float
                if (idx != null && idx in 1..80) {
                    if (label != null) { masterLabel[idx] = label; relabel = true }
                    else if (level != null && (addr.contains("fader") || addr.contains("level"))) { masterLevel[idx] = level; faderViews[idx]?.value = level; faderText[idx]?.text = "${(level * 100).toInt()}%" }
                }
            }
            addr.startsWith("/directselects/label/") && n != null && s != null -> {
                consoleLabels.getOrPut(if (consolePage > 0) consolePage else show.selectPage) { HashMap() }[n] = s; relabel = true
            }
        }
    }

    // ---------------------------------------------------------------- faders

    private fun fadersTab(): View {
        val t = Look.t
        val v = col().apply { setPadding(dp(12), dp(4), dp(12), dp(8)) }
        val page = show.masterPage
        val pageName = masterPageLabel[page]?.takeIf { it.isNotBlank() }
        val pageRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        pageRow.addView(key("‹", size = 24f).apply { contentDescription = "Previous page"; onTap = { setMasterPage(page - 1) } }, LinearLayout.LayoutParams(dp(64), dp(60)))
        pageRow.addView(col().apply {
            gravity = Gravity.CENTER
            addView(text("PAGE $page", 12f, t.sub, true).apply { gravity = Gravity.CENTER; letterSpacing = 0.12f }, lp())
            addView(text(pageName ?: "Masters", 19f, t.ink, true).apply { gravity = Gravity.CENTER }, lp(top = 3))
            setOnClickListener { askNumber("Go to master page", page) { setMasterPage(it) } }
        }, LinearLayout.LayoutParams(0, dp(60), 1f))
        pageRow.addView(key("›", size = 24f).apply { contentDescription = "Next page"; onTap = { setMasterPage(page + 1) } }, LinearLayout.LayoutParams(dp(64), dp(60)))
        v.addView(pageRow, lp())

        // the four banks, placed like the desk: 21–30 and 31–40 on top, 1–10 and 11–20 below
        val banks = (show.masters + 9) / 10
        if (show.masterBank >= banks) show.masterBank = 0
        if (banks > 1) {
            val map = col()
            val order = if (banks >= 4) listOf(listOf(2, 3), listOf(0, 1)) else listOf((0 until banks).toList())
            for (line in order) {
                val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                for (b in line) {
                    val from = b * 10 + 1; val to = minOf(show.masters, b * 10 + 10)
                    val used = (from..to).count { inUse(page, it) }
                    r.addView(key("$from–$to", if (used == 0) "all free" else "$used in use", size = 14f).apply {
                        on = show.masterBank == b; onTap = { show.masterBank = b; show.save(); showTab() }
                    }, LinearLayout.LayoutParams(0, dp(54), 1f))
                }
                map.addView(r)
            }
            v.addView(map, lp(top = 2))
        }
        val strips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val first = show.masterBank * 10 + 1
        val last = minOf(show.masters, first + 9)
        val n = last - first + 1
        val sw = resources.displayMetrics.widthPixels / resources.displayMetrics.density - 24
        val stripW = if (n * 66 <= sw) (sw / n).toInt() else 66
        for (x in first..last) {
            val g = show.groupOn(page, x)
            if (g != null) { strips.addView(groupStrip(page, x, g), LinearLayout.LayoutParams(dp(stripW), -1)); continue }
            val s = col().apply { gravity = Gravity.CENTER_HORIZONTAL }
            // the name: tap to rename it or give the fader a group. In use = tinted; free = "empty", faded.
            val used = inUse(page, x)
            if (!used) s.alpha = 0.6f
            val name = text(if (used) masterName(page, x).let { if (it == "Master $x") "In use" else it } else "empty", 12.5f, if (used) t.ink else t.sub, true).apply {
                gravity = Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.05f)
                setPadding(dp(2), dp(4), dp(2), dp(4)); contentDescription = "Master $x options" + if (used) ", in use" else ", empty"
                background = GradientDrawable().apply {
                    cornerRadius = dpf(10f)
                    if (used) { setColor(Look.alpha(t.accent, if (t.dark) 0.28f else 0.22f)); setStroke(dp(1), Look.alpha(t.accent, 0.7f)) }
                    else { setColor(Look.alpha(t.track, if (t.dark) 0.5f else 0.45f)); setStroke(dp(1), Look.alpha(t.sub, 0.3f)) }
                }
                setOnClickListener { faderMenu(page, x) }
            }
            s.addView(name, LinearLayout.LayoutParams(-1, dp(40)).apply { setMargins(dp(3), dp(6), dp(3), 0) })
            val pct = text("${((masterLevel[x] ?: 0f) * 100).toInt()}%", 12f, t.sub).apply { gravity = Gravity.CENTER }
            s.addView(pct, lp(top = 4)); faderText[x] = pct
            val fd = Fader(this, slim = true).apply {
                value = masterLevel[x] ?: 0f
                contentDescription = "Master $x"
                onChange = { lv -> masterLevel[x] = lv; pct.text = "${(lv * 100).toInt()}%"; congo.masterLevel(x, lv) }
            }
            faderViews[x] = fd
            s.addView(fd, LinearLayout.LayoutParams(-1, 0, 1f))
            s.addView(key("Flash", size = 12f).apply { pressDelay = 90; onDown = { congo.masterFlash(x, true) }; onUp = { congo.masterFlash(x, false) } }, lp(h = dp(50)))
            // Clear: the master back to 0, on the phone and on the desk
            s.addView(key("Clear", size = 12f, role = Key.Role.QUIET).apply { pressDelay = 90
                onTap = { masterLevel[x] = 0f; fd.value = 0f; pct.text = "0%"; congo.masterLevel(x, 0f) } }, lp(h = dp(46)))
            s.addView(key("Go", size = 12f, role = Key.Role.QUIET).apply { pressDelay = 90; onDown = { congo.masterKey(x, true) }; onUp = { congo.masterKey(x, false) }
                onLong = { askNumber("Master $x: go to step", 1) { st -> congo.masterGoto(x, st) } } }, lp(h = dp(46)))
            s.addView(text("$x", 11f, t.sub).apply { gravity = Gravity.CENTER }, lp(top = 2))
            strips.addView(s, LinearLayout.LayoutParams(dp(stripW), -1))
        }
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; isFillViewport = true; addView(strips, FrameLayout.LayoutParams(-2, -1)) }
        v.addView(hs, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        return v
    }

    /** Is master [x] holding something? The desk's label for it, a group Foco put there, or marked by hand. */
    private fun inUse(page: Int, x: Int) =
        show.groupOn(page, x) != null || "$page:$x" in show.usedMasters || masterLabel[x]?.isNotBlank() == true || show.masterNames.containsKey("$page:$x")

    private fun masterName(page: Int, x: Int) =
        show.masterNames["$page:$x"] ?: masterLabel[x]?.takeIf { it.isNotBlank() } ?: "Master $x"

    /** A fader that holds a group: moving it selects the group's channels and sets their level. */
    private fun groupStrip(page: Int, x: Int, g: Group): View {
        val t = Look.t
        val s = col().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val name = text(g.name, 12.5f, t.onAccent, true).apply {
            gravity = Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.05f)
            setPadding(dp(2), dp(4), dp(2), dp(4)); contentDescription = "Group fader ${g.name}, options"
            background = GradientDrawable().apply { cornerRadius = dpf(10f); setColor(t.accent) }
            setOnClickListener { faderMenu(page, x) }
        }
        s.addView(name, LinearLayout.LayoutParams(-1, dp(40)).apply { setMargins(dp(3), dp(6), dp(3), 0) })
        val pct = text("${(g.level * 100).toInt()}%", 12f, t.accent, true).apply { gravity = Gravity.CENTER }
        s.addView(pct, lp(top = 4))
        var before = g.level
        val fd = Fader(this, slim = true).apply {
            value = g.level; contentDescription = "Group ${g.name} level"
            onChange = { lv -> groupLevel(g, lv); pct.text = "${(lv * 100).toInt()}%" }
        }
        s.addView(fd, LinearLayout.LayoutParams(-1, 0, 1f))
        s.addView(key("Flash", size = 12f).apply {
            pressDelay = 90
            onDown = { before = g.level; groupLevel(g, 1f); fd.value = 1f; pct.text = "100%" }
            onUp = { groupLevel(g, before); fd.value = before; pct.text = "${(before * 100).toInt()}%" }
        }, lp(h = dp(50)))
        s.addView(key("Clear", size = 12f, role = Key.Role.QUIET).apply { pressDelay = 90
            onTap = { groupLevel(g, 0f); fd.value = 0f; pct.text = "0%"; show.save() } }, lp(h = dp(46)))
        s.addView(key("Select", size = 12f, role = Key.Role.QUIET).apply { pressDelay = 90; onTap = { selectQuiet(g.channels) } }, lp(h = dp(46)))
        s.addView(text("G · $x", 11f, t.accent, true).apply { gravity = Gravity.CENTER }, lp(top = 2))
        return s
    }

    /** Select the group on the console (if it isn't already) and set its level. */
    private fun groupLevel(g: Group, v: Float) {
        if (selected != g.channels.toSet()) selectQuiet(g.channels)
        g.level = v; intensity = v
        congo.intensity(v)
    }

    /** Select channels on the console without rebuilding the screen (so a drag isn't interrupted). */
    private fun selectQuiet(list: List<Int>) {
        selected.clear(); selected.addAll(list.filter { show.canSelect(it) }); resync()
    }

    private fun faderMenu(page: Int, x: Int) {
        val g = show.groupOn(page, x)
        val opts = ArrayList<Pair<String, () -> Unit>>()
        opts.add("Rename" to { if (g != null) askName("Rename group", g.name, null) { n -> if (!n.isNullOrBlank()) { g.name = n.trim(); show.save(); showTab() } } else renameMaster(page, x) })
        if (show.groups.isEmpty()) opts.add("Give it a group… (make groups on the Select tab first)" to { show.tab = "select"; build() })
        else opts.add((if (g == null) "Give it a group…" else "Change the group…") to { pickGroup(page, x) })
        if (g != null) opts.add("Back to console master $x" to { show.faderGroups.remove("$page:$x"); show.save(); showTab() })
        else if ("$page:$x" in show.usedMasters) opts.add("Mark as free" to { show.usedMasters.remove("$page:$x"); show.save(); showTab() })
        else if (!inUse(page, x)) opts.add("Mark as in use (it has something on the desk)" to { show.usedMasters.add("$page:$x"); show.save(); showTab() })
        dialog().setTitle(if (g != null) "Fader $x · ${g.name}" else "Fader $x · ${masterName(page, x)}")
            .setItems(opts.map { it.first }.toTypedArray()) { _, i -> opts[i].second() }.show()
    }

    private fun pickGroup(page: Int, x: Int) {
        val gs = show.groups.toList()
        dialog().setTitle("Fader $x controls…")
            .setItems(gs.map { "${it.name}   ·   ${ranges(it.channels.sorted())}" }.toTypedArray()) { _, i ->
                show.faderGroups["$page:$x"] = gs[i].id; show.save(); showTab()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun renameMaster(page: Int, x: Int) {
        askName("Name master $x", show.masterNames["$page:$x"] ?: masterLabel[x] ?: "", masterLabel[x]?.takeIf { it.isNotBlank() }?.let { "Use the console's name" }) { nm ->
            if (nm == null || nm.isBlank()) show.masterNames.remove("$page:$x") else show.masterNames["$page:$x"] = nm.trim()
            show.save(); showTab()
        }
    }

    private fun setMasterPage(p: Int) {
        show.masterPage = p.coerceIn(1, 999); congo.masterPage(show.masterPage); congo.refresh(); showTab()
    }

    // ---------------------------------------------------------------- cues

    private fun cuesTab(): View {
        val t = Look.t
        val v = col().apply { setPadding(dp(12), dp(4), dp(12), dp(6)) }
        // what's live
        val live = show.cues.firstOrNull { it.step == lastCue }
        val next = show.cues.firstOrNull { it.step > (lastCue ?: 0) }
        val card = Panel(this).apply {
            setPadding(dp(22), dp(16), dp(22), dp(16))
            addView(text("MAIN PLAYBACK", 11.5f, t.sub, true).apply { letterSpacing = 0.14f }, lp())
            addView(text(when { live != null -> "${live.step}  ·  ${live.name.ifBlank { "Step ${live.step}" }}"; lastCue != null -> "Step $lastCue"; else -> "Ready" }, 24f, t.ink, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, lp(top = 6))
            addView(text(next?.let { "Next  ${it.step}  ·  ${it.name.ifBlank { "Step ${it.step}" }}" } ?: "Press GO to run the next step", 14f, t.sub), lp(top = 6))
        }
        v.addView(card, lp())

        val big = if (sideways) 76 else 96
        v.addView(row(
            key("◀◀", "Back", size = 20f).apply { onDown = { congo.back(true) }; onUp = { congo.back(false); stepBy(-1) } } to 1f,
            key("❚❚", "Pause", size = 20f).apply { onDown = { congo.pause(true) }; onUp = { congo.pause(false) } } to 1f,
            key("GO", role = Key.Role.GO, size = 30f).apply { contentDescription = "Go"; onDown = { congo.go(true) }; onUp = { congo.go(false); stepBy(1) } } to 2f,
            h = big), lp(top = 8))
        val fade = show.fadeTime
        v.addView(row(
            key("Step −", size = 14f).apply { onDown = { congo.seqMinus(true) }; onUp = { congo.seqMinus(false) } } to 1f,
            key("Step +", size = 14f).apply { onDown = { congo.seqPlus(true) }; onUp = { congo.seqPlus(false) } } to 1f,
            key("Go to…", size = 14f).apply { onTap = { askNumber("Go to step", (lastCue ?: 0) + 1) { goTo(it) } } } to 1f,
            key(if (fade == null) "Cue time" else "${fmt(fade)} s", "fade", size = 14f).apply { on = fade != null; onTap = { pickFade() } } to 1f,
            h = 58), lp(top = 2))
        v.addView(row(
            key("● Record", size = 15f, role = Key.Role.ACCENT).apply { onTap = { recordCue() } } to 1f,
            key("↻ Update", size = 15f).apply { onTap = { updateCue() } } to 1f,
            key("＋ Name a cue", size = 14f, role = Key.Role.QUIET).apply { onTap = { editCue(null) } } to 1f,
            h = 58), lp(top = 2))
        v.addView(looksRow(), lp(top = 4))

        // the cue list
        val list = col()
        if (show.cues.isEmpty()) list.addView(text("Your cues appear here. Record one, or add the cues already on the console with ＋ — tap a cue to go to it, hold to rename or remove it.", 14f, t.sub).apply { setPadding(dp(8), dp(14), dp(8), dp(8)); setLineSpacing(0f, 1.2f) }, lp())
        for (c in show.cues) {
            val k = CueRow(this, c.step, c.name.ifBlank { "Step ${c.step}" }, c.step == lastCue).apply {
                setOnClickListener { goTo(c.step) }
                setOnLongClickListener { editCue(c); true }
            }
            list.addView(k, lp(h = dp(58), top = 2))
        }
        v.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        return v
    }

    // ---------------------------------------------------------------- looks (presets): saved on the phone, put on stage, then recorded into a cue

    private var colourTouched = false
    private var positionTouched = false
    private fun sendColour(h: Float, s: Float) { colourTouched = true; congo.hueSat(h, s) }
    private fun sendPosition(p: Float, t: Float) { positionTouched = true; show.lastPan = p; show.lastTilt = t; deskPanTilt(p, t) }

    /** Pad position → what the heads get: up on the pad is the back of the stage (turned round if the rig needs it). */
    private fun deskPanTilt(p: Float, t: Float, now: Boolean = false) {
        val h = if (show.flipPan) 1 - p else p          // left–right on the pad
        val v = if (show.flipTilt) 1 - t else t         // back–front on the pad
        if (show.swapAxes) congo.panTilt(v, h, now) else congo.panTilt(h, v, now)
    }

    /** Set which way the heads move, watching the stage: each choice applies straight away. */
    private fun orientationMenu() {
        fun again() { sendPosition(pan, tilt); orientationMenu() }
        menu("Which way do the lights move?", "Move the pad and watch the stage. Change one thing at a time until up = back, down = front.", listOf(
            Choice((if (show.swapAxes) "✓ " else "") + "Swap: up/down ↔ left/right") { show.swapAxes = !show.swapAxes; show.save(); again() },
            Choice((if (show.flipTilt) "✓ " else "") + "Turn round up/down") { show.flipTilt = !show.flipTilt; show.save(); again() },
            Choice((if (show.flipPan) "✓ " else "") + "Turn round left/right") { show.flipPan = !show.flipPan; show.save(); again() },
            Choice("Done") { showTab() }))
    }

    private fun looksRow(): View {
        val t = Look.t
        val wrap = col()
        wrap.addView(text("LOOKS — tap to put on stage, then ● Record", 11f, t.sub, true).apply { letterSpacing = 0.1f; setPadding(dp(8), 0, 0, 0) }, lp())
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        r.addView(key("＋ Look", if (selected.isEmpty()) "select first" else "${selected.size} ch", role = if (selected.isEmpty()) Key.Role.QUIET else Key.Role.NORMAL, size = 13f).apply {
            onTap = { saveLook(null) }
        }, LinearLayout.LayoutParams(dp(96), dp(58)))
        for (k in show.looks) {
            val sub = listOfNotNull(k.level?.let { "${(it * 100).toInt()}%" }, k.position?.let { "⌖" }, "${k.channels.size} ch").joinToString(" · ")
            r.addView(key(k.name, sub, size = 13f).apply {
                swatch = k.colour?.let { (h, sa) -> Color.HSVToColor(floatArrayOf(h * 360, sa, 1f)) }
                pressDelay = 60
                onTap = { applyLook(k) }
                onLong = { lookMenu(k) }
            }, LinearLayout.LayoutParams(dp((40 + k.name.length * 8).coerceIn(104, 190)), dp(58)))
        }
        if (show.looks.isEmpty()) r.addView(text("Select channels or a group, set level, colour and position, then ＋ Look.", 12.5f, t.sub).apply { setPadding(dp(8), 0, dp(8), 0); maxLines = 2 }, LinearLayout.LayoutParams(dp(250), -2))
        wrap.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) }, lp(top = 2))
        return wrap
    }

    /** Put a look on stage: select its channels, then send what it holds. */
    private fun applyLook(k: Preset) {
        selectQuiet(k.channels)
        k.level?.let { intensity = it; congo.intensity(it, now = true) }
        k.colour?.let { (h, sa) -> hue = h; sat = sa; congo.hueSat(h, sa, now = true) }
        k.position?.let { (p, tl) -> pan = p; tilt = tl; deskPanTilt(p, tl, now = true) }
        toast("${k.name} is on stage — ● Record to put it in a cue")
    }

    /** Save (or, with [old], update) a look from the selected channels and what was last sent to them. */
    private fun saveLook(old: Preset?) {
        if (selected.isEmpty() && old == null) { toast("Select channels or a group first (Select tab)."); return }
        val chans = if (selected.isNotEmpty()) selected.sorted() else old!!.channels.sorted()
        val dark = Look.t.dark
        val ink = if (dark) 0xFFF4F4F4.toInt() else 0xFF1C1C1E.toInt()
        val box = col().apply { setPadding(dp(22), dp(6), dp(22), 0) }
        val matching = show.groups.firstOrNull { it.channels.sorted() == chans }
        val name = input().apply {
            hint = "Name (e.g. Front wash – warm)"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(old?.name ?: matching?.name?.let { "$it – " } ?: ""); setSelection(text.length)
        }
        box.addView(name)
        fun check(label: String, on: Boolean) = android.widget.CheckBox(this).apply {
            text = label; isChecked = on; setTextColor(ink); textSize = 15f
            buttonTintList = android.content.res.ColorStateList.valueOf(if (Look.t.id == "paper") 0xFF16161A.toInt() else Look.t.accent)
        }
        val cLevel = check("Level  ${(intensity * 100).toInt()}%", old?.level != null || old == null)
        val cColour = check("Colour  hue ${(hue * 360).toInt()}°, saturation ${(sat * 100).toInt()}%", old?.colour != null || (old == null && colourTouched))
        val cPos = check("Position  pan ${(pan * 100).toInt()}%, tilt ${(tilt * 100).toInt()}%", old?.position != null || (old == null && positionTouched))
        box.addView(cLevel, lp(top = 8)); box.addView(cColour); box.addView(cPos)
        box.addView(text("Uses what's on stage now: what you last set on the Colour and Move tabs.", 12.5f, Look.alpha(ink, 0.6f)).apply { setLineSpacing(0f, 1.15f) }, lp(top = 6))
        fun build() = Preset(name.text.toString().trim().ifBlank { matching?.name ?: "Look ${show.looks.size + 1}" }, chans.toMutableList(),
            intensity.takeIf { cLevel.isChecked }, (hue to sat).takeIf { cColour.isChecked }, (pan to tilt).takeIf { cPos.isChecked })
        fun store(p: Preset) {
            if (old != null) { old.name = p.name; old.channels.clear(); old.channels.addAll(p.channels); old.level = p.level; old.colour = p.colour; old.position = p.position }
            else show.looks.add(p)
            show.save()
        }
        dialog().setTitle(if (old == null) "Save look" else "Update ${old.name}").setMessage("Channels " + ranges(chans)).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Save") { _, _ -> store(build()); showTab() }
            .setNeutralButton("Save + on desk") { _, _ -> val p = build(); store(p); recordPreset(p) }
            .setNegativeButton("Cancel", null).show()
        name.requestFocus()
    }

    /** Make it a real preset on the console too: put it on stage, then run the record-preset macro. */
    private fun recordPreset(k: Preset) {
        applyLook(k)
        deskRecordPreset()
        toast("${k.name} recorded on the desk as a preset")
        showTab()
    }

    private fun lookMenu(k: Preset) {
        menu(k.name, "Channels " + ranges(k.channels.sorted()), listOf(
            Choice("Put on stage") { applyLook(k) },
            Choice("Update from the stage now") { if (selected.isEmpty()) selectQuiet(k.channels); saveLook(k) },
            Choice(if (show.direct) "Record on the desk as a preset" else "Record on the desk as a preset (macro ${show.macroPreset})") { recordPreset(k) },
            Choice("Rename") { askName("Rename look", k.name, null) { n -> if (!n.isNullOrBlank()) { k.name = n.trim(); show.save(); showTab() } } },
            Choice("Delete", danger = true) { show.looks.remove(k); show.save(); showTab() }))
    }

    private fun fmt(f: Float) = if (f % 1f == 0f) f.toInt().toString() else f.toString()

    private fun stepBy(d: Int) {
        val steps = show.cues.map { it.step }
        val cur = lastCue
        lastCue = when {
            steps.isEmpty() -> ((cur ?: 0) + d).coerceAtLeast(1)
            d > 0 -> steps.firstOrNull { it > (cur ?: 0) } ?: ((cur ?: 0) + 1)
            else -> steps.lastOrNull { it < (cur ?: Int.MAX_VALUE) } ?: cur
        }
        if (show.tab == "cues") showTab()
    }

    private fun goTo(step: Int) { congo.gotoStep(step, show.fadeTime); lastCue = step; showTab() }

    private fun pickFade() {
        val opts = listOf<Float?>(null, 0f, 1f, 2f, 3f, 5f, 8f, 10f)
        dialog().setTitle("Time for Go to").setItems(opts.map { if (it == null) "The cue's own time" else "${fmt(it)} seconds" }.toTypedArray()) { _, i ->
            show.fadeTime = opts[i]; showTab()
        }.show()
    }

    private fun recordCue() {
        val nextStep = (show.cues.maxOfOrNull { it.step } ?: (lastCue ?: 0)) + 1
        askText("Record cue", "Records the console's live look as a new step (${how(show.macroRecord)}). Name it:", "") { name ->
            deskRecordCue()
            show.cues.add(Cue(nextStep, name)); show.cues.sortBy { it.step }; show.save()
            lastCue = nextStep; showTab()
        }
    }

    private fun updateCue() {
        val c = lastCue
        dialog().setTitle("Update cue").setMessage("Save the changes on stage into ${if (c != null) "step $c" else "the live step"}? (${how(show.macroUpdate)})")
            .setPositiveButton("Update") { _, _ -> deskUpdate() }.setNegativeButton("Cancel", null).show()
    }

    private fun editCue(c: Cue?) {
        val box = col().apply { setPadding(dp(22), dp(8), dp(22), 0) }
        val num = input().apply { hint = "Step number"; inputType = InputType.TYPE_CLASS_NUMBER; setText(c?.step?.toString() ?: ((show.cues.maxOfOrNull { it.step } ?: 0) + 1).toString()) }
        val name = input().apply { hint = "Name (e.g. Opening wash)"; setText(c?.name ?: ""); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        box.addView(num); box.addView(name, lp(top = 10))
        val d = dialog().setTitle(if (c == null) "Name a cue" else "Cue ${c.step}").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val st = num.text.toString().toIntOrNull() ?: return@setPositiveButton
                if (c == null) show.cues.add(Cue(st, name.text.toString())) else { c.step = st; c.name = name.text.toString() }
                show.cues.sortBy { it.step }; show.save(); showTab()
            }.setNegativeButton("Cancel", null)
        if (c != null) d.setNeutralButton("Remove") { _, _ -> show.cues.remove(c); show.save(); showTab() }
        d.show()
    }

    // ---------------------------------------------------------------- select (direct selects, groups)

    private fun selectTab(): View {
        val t = Look.t
        val v = col().apply { setPadding(dp(12), dp(2), dp(12), dp(6)) }
        chKeys.clear()
        val page = show.selectPage.coerceIn(1, 5)
        // banks of 40 channels (direct-select pages set to channels), then any other direct-select pages
        val pages = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (p in 1..5) {
            val isCh = p <= show.channelPages
            val lab = if (isCh) "${show.bankStart[p - 1]}–${show.bankStart[p - 1] + 39}" else "Keys"
            val sub = if (isCh) selected.count { show.bankOf(it) == p }.takeIf { it > 0 }?.let { "$it selected" } ?: "channels"
                else selectPageLabel[p]?.takeIf { it.isNotBlank() } ?: "page $p"
            pages.addView(key(lab, sub, size = if (isCh) 14f else 15f).apply {
                on = page == p
                onTap = { show.selectPage = p; if (!isCh) { congo.selectPage(p); consolePage = p; congo.refresh() }; showTab() }
            }, LinearLayout.LayoutParams(0, dp(60), 1f))
        }
        v.addView(pages, lp())

        // groups made on the phone: tap to select, hold to edit
        val gRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        gRow.addView(key("＋ Group", if (selected.isEmpty()) "pick channels" else "${selected.size} channels", role = if (selected.isEmpty()) Key.Role.QUIET else Key.Role.ACCENT, size = 13f).apply {
            onTap = { newGroup() }
        }, LinearLayout.LayoutParams(dp(110), dp(54)))
        for (g in show.groups) {
            val same = selected.isNotEmpty() && selected == g.channels.toSet()
            gRow.addView(key(g.name.ifBlank { "Group" }, "${g.channels.size} ch", size = 13f).apply {
                on = same; pressDelay = 60
                onTap = { selectChannels(g.channels) }
                onLong = { editGroup(g) }
            }, LinearLayout.LayoutParams(dp(maxOf(96, 30 + g.name.length * 8).coerceAtMost(180)), dp(54)))
        }
        v.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(gRow) }, lp(top = 2))

        // the 40 keys of this page
        val grid = col()
        val cols = if (sideways) 8 else 4
        val isCh = page <= show.channelPages
        for (r in 0 until 40 / cols) {
            val rw = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 1..cols) {
                val k = r * cols + c
                val kv = if (isCh) {
                    val n = show.bankStart[page - 1] + k - 1
                    val nm = channelName(n)
                    key(nm ?: "$n", if (nm != null) "$n" else null, size = if (nm != null) 13.5f else 17f).apply {
                        contentDescription = "Channel $n"; on = n in selected; pressDelay = 60
                        onTap = { toggleChannel(n) }
                        onLong = { renameChannel(n) }
                    }.also { chKeys[n] = it }
                } else {
                    val label = consoleLabels[page]?.get(k)?.takeIf { it.isNotBlank() }
                    key(label ?: "$k", if (label != null) "$k" else null, size = if (label != null) 14f else 17f).apply {
                        contentDescription = "Direct select $k"; pressDelay = 60
                        onDown = { if (consolePage != page) { congo.selectPage(page); consolePage = page }; congo.selectKey(k, true) }
                        onUp = { congo.selectKey(k, false) }
                    }
                }
                rw.addView(kv, LinearLayout.LayoutParams(0, dp(62), 1f))
            }
            grid.addView(rw, lp())
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        body.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(grid) }, LinearLayout.LayoutParams(0, -1, 1f))
        body.addView(levelColumn(), LinearLayout.LayoutParams(dp(74), -1).apply { marginStart = dp(4) })
        v.addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(2) })

        // what's selected, and clearing it
        val foot = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        selText = text("", 13.5f, t.ink, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(8), 0, dp(6), 0) }
        foot.addView(selText, LinearLayout.LayoutParams(0, -2, 1f))
        foot.addView(key("Clear", size = 14f).apply { onTap = { clearSelection() } }, LinearLayout.LayoutParams(dp(104), dp(56)))
        v.addView(foot, lp(top = 4))
        saySelection()
        return v
    }

    // ---- channel selection, kept on the phone and mirrored on the console

    private val selected = LinkedHashSet<Int>()
    private val chKeys = HashMap<Int, Key>()
    private var selText: TextView? = null
    /** The direct-select page the console is showing (0 = don't know). */
    private var consolePage = 0
    private val consoleLabels = HashMap<Int, HashMap<Int, String>>()

    private fun channelName(n: Int): String? = show.channelNames[n]
        ?: show.bankOf(n)?.let { pg -> consoleLabels[pg]?.get(n - show.bankStart[pg - 1] + 1) }?.takeIf { it.isNotBlank() && it != "$n" }

    /** Add channel n to the console's selection: by number on Cobalt 7.3+, else its direct-select key. */
    private fun pressChannel(n: Int) {
        if (show.cobalt73) { congo.chanAdd(n); return }
        val pg = show.bankOf(n) ?: return; val k = n - show.bankStart[pg - 1] + 1
        if (consolePage != pg) { congo.selectPage(pg); consolePage = pg }
        congo.selectKey(k, true); congo.selectKey(k, false)
    }

    private fun toggleChannel(n: Int) {
        if (show.cobalt73) {
            if (n in selected) { selected.remove(n); congo.chanSubtract(n) }
            else { if (selected.isEmpty()) congo.chanSelect(n) else congo.chanAdd(n); selected.add(n); levelFrom(listOf(n)) }
        }
        else if (n in selected) { selected.remove(n); resync() }   // without 7.3 the console can only clear, so clear and pick the rest again
        else { selected.add(n); pressChannel(n); levelFrom(listOf(n)) }
        chKeys[n]?.on = n in selected
        sayGroupsAndBanks()
    }

    private fun resync() {
        if (show.cobalt73) {
            // select the first (replacing whatever the desk had), add the rest
            val l = selected.toList()
            if (l.isEmpty()) consoleClear() else { congo.chanSelect(l[0]); for (c in l.drop(1)) congo.chanAdd(c) }
            return
        }
        congo.macro(show.macroClear)
        for (c in selected) pressChannel(c)
    }

    /** Empty the console's channel selection. */
    private fun consoleClear() {
        if (show.cobalt73) { congo.chanSelect(1); congo.chanSubtract(1) } else congo.macro(show.macroClear)
    }

    private fun selectChannels(list: List<Int>) {
        selected.clear(); selected.addAll(list.filter { show.canSelect(it) }); resync(); levelFrom(selected); showTab()
    }

    private fun clearSelection() { selected.clear(); consoleClear(); showTab() }

    private fun sayGroupsAndBanks() { root.removeCallbacks(rebuildSelect); root.postDelayed(rebuildSelect, 500); saySelection() }
    private val rebuildSelect = Runnable { if (show.tab == "select") { val sv = findScroll(); val y = sv?.scrollY ?: 0; showTab(); findScroll()?.post { findScroll()?.scrollTo(0, y) } } }
    private fun findScroll(): ScrollView? {
        fun walk(v: View): ScrollView? { if (v is ScrollView) return v; if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))?.let { return it }; return null }
        return walk(content)
    }

    private fun saySelection() {
        selText?.text = if (selected.isEmpty()) "Tap channels to select them — they stay selected until you clear them."
            else "${selected.size} selected:  " + ranges(selected.sorted())
        selText?.setTextColor(if (selected.isEmpty()) Look.t.sub else Look.t.ink)
    }

    /** 1,2,3,4,7 → "1–4, 7" */
    private fun ranges(l: List<Int>): String {
        val out = ArrayList<String>(); var i = 0
        while (i < l.size) { var j = i; while (j + 1 < l.size && l[j + 1] == l[j] + 1) j++; out.add(if (j > i) "${l[i]}–${l[j]}" else "${l[i]}"); i = j + 1 }
        return out.joinToString(", ")
    }

    private fun renameChannel(n: Int) {
        askName("Name channel $n", show.channelNames[n] ?: "", if (show.channelNames.containsKey(n)) "Remove name" else null) { nm ->
            if (nm == null || nm.isBlank()) show.channelNames.remove(n) else show.channelNames[n] = nm.trim()
            show.save(); rebuildSelect.run()
        }
    }

    private fun newGroup() {
        if (selected.isEmpty()) { toast("Select the channels first, then make the group."); return }
        val box = col().apply { setPadding(dp(22), dp(8), dp(22), 0) }
        val name = input().apply { hint = "Name (e.g. Front wash)"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        box.addView(name)
        dialog().setTitle("New group").setMessage("Channels " + ranges(selected.sorted())).setView(box)
            .setPositiveButton("Save") { _, _ -> addGroup(name.text.toString(), false) }
            .setNeutralButton("Save + on desk") { _, _ -> addGroup(name.text.toString(), true) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun addGroup(name: String, record: Boolean) {
        show.groups.add(Group(name.trim().ifBlank { "Group ${show.groups.size + 1}" }, selected.sorted().toMutableList()))
        show.save()
        if (record) deskRecordGroup()
        showTab()
    }

    /** Hold a group: everything you can do with it, Delete last. */
    private fun editGroup(g: Group) {
        val list = ArrayList<Choice>()
        list.add(Choice("Select it") { selectChannels(g.channels) })
        list.add(Choice("Put on a fader…") { groupToFader(g) })
        list.add(Choice("Add to a cue…") { groupToCue(g) })
        list.add(Choice("Rename") { askName("Rename group", g.name, null) { n -> if (!n.isNullOrBlank()) { g.name = n.trim(); show.save(); showTab() } } })
        if (selected.isNotEmpty() && selected != g.channels.toSet())
            list.add(Choice("Use the current selection (${selected.size} ch)") { g.channels.clear(); g.channels.addAll(selected.sorted()); show.save(); showTab() })
        list.add(Choice(if (show.direct) "Record on the desk" else "Record on the desk (macro ${show.macroGroup})") { selectChannels(g.channels); deskRecordGroup(); toast("${g.name} recorded on the desk as a group") })
        list.add(Choice("Delete", danger = true) { show.groups.remove(g); show.faderGroups.values.removeAll { it == g.id }; show.save(); showTab() })
        menu(g.name, "Channels " + ranges(g.channels.sorted()), list)
    }

    /** Put the group on one of the master faders (on the Faders tab's current page). */
    private fun groupToFader(g: Group) {
        val page = show.masterPage
        fun put(n: Int) {
            show.faderGroups["$page:$n"] = g.id; show.masterBank = (n - 1) / 10; show.save()
            if (show.direct) deskRecordMaster(g, page, n)
            else toast("${g.name} is on master $n (phone only: turn on desk keys in Settings to record it on the console)")
            show.tab = "faders"; build()
        }
        val choices = (1..show.masters).map { n ->
            val used = inUse(page, n)
            val what = show.groupOn(page, n)?.name ?: masterName(page, n).takeIf { it != "Master $n" } ?: "in use"
            Choice(if (used) "Master $n  ·  $what — in use" else "Master $n  ·  free") {
                if (!used) put(n)
                else dialog().setTitle("Master $n is in use").setMessage("It holds \"$what\". Put ${g.name} there instead?" + if (show.direct) " The console's master $n gets recorded over too." else "")
                    .setPositiveButton("Put it there") { _, _ -> put(n) }.setNegativeButton("Cancel", null).show()
            }
        }.sortedBy { if (it.label.endsWith("free")) 0 else 1 }
        menu("Put ${g.name} on a fader", "Page $page · free masters first", choices)
    }

    /**
     * Record [g] onto the console's own master [n], the way you'd do it at the desk:
     * the group's lights at full → [RECORD] → master key n (the "Record to master" window opens) → [RECORD] again to confirm.
     * Then the lights are taken back down so only the fader brings them up.
     */
    private fun deskRecordMaster(g: Group, page: Int, n: Int) {
        toast("Recording ${g.name} on master $n…")
        congo.masterPage(page)
        selectQuiet(g.channels)
        intensity = 1f; congo.intensity(1f, now = true); noteLevel(1f)
        val steps = listOf<Pair<Long, () -> Unit>>(
            400L to { congo.press("Record") },
            400L to { congo.masterKey(n, true); congo.masterKey(n, false) },
            900L to { congo.press("Record") },                       // the window's yellow [Record] button
            700L to { intensity = 0f; congo.intensity(0f, now = true); noteLevel(0f); congo.masterLevel(n, 0f) },
            300L to { toast("${g.name} recorded on master $n. If the desk still shows the window, press Record there.") }
        )
        var at = 0L
        for ((wait, run) in steps) { at += wait; root.postDelayed({ run() }, at) }
    }

    /** Put the group on stage at a level and record it as the next cue. */
    private fun groupToCue(g: Group) {
        val dark = Look.t.dark
        val ink = if (dark) 0xFFF4F4F4.toInt() else 0xFF1C1C1E.toInt()
        var level = if (g.level > 0f) g.level else 0.5f
        val box = col().apply { setPadding(dp(22), dp(6), dp(22), 0) }
        val name = input().apply { hint = "Cue name"; setText(g.name); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; setSelection(text.length) }
        box.addView(name)
        val pct = TextView(this).apply { text = "Level ${(level * 100).toInt()}%"; setTextColor(ink); textSize = 15f; typeface = Look.bold }
        box.addView(pct, lp(top = 12))
        box.addView(android.widget.SeekBar(this).apply {
            max = 100; progress = (level * 100).toInt()
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: android.widget.SeekBar?, p: Int, u: Boolean) { level = p / 100f; pct.text = "Level $p%" }
                override fun onStartTrackingTouch(b: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(b: android.widget.SeekBar?) {}
            })
        }, lp(top = 4))
        val nextStep = (show.cues.maxOfOrNull { it.step } ?: (lastCue ?: 0)) + 1
        dialog().setTitle("Add ${g.name} to a cue").setMessage("Puts the group on stage at this level, then records step $nextStep (${how(show.macroRecord)}).")
            .setView(box)
            .setPositiveButton("Record") { _, _ ->
                selectQuiet(g.channels)
                g.level = level; intensity = level; congo.intensity(level, now = true); noteLevel(level)
                deskRecordCue()
                show.cues.add(Cue(nextStep, name.text.toString().trim().ifBlank { g.name })); show.cues.sortBy { it.step }; show.save()
                lastCue = nextStep; showTab()
            }.setNegativeButton("Cancel", null).show()
    }

    /** One choice in a [menu]; [danger] ones (Delete) come last, in red. */
    private class Choice(val label: String, val danger: Boolean = false, val run: () -> Unit)

    /** A list of choices with a title and an optional line under it (Android's own lists hide that line). */
    private fun menu(title: String, sub: String?, choices: List<Choice>) {
        val t = Look.t
        val dark = t.dark
        val ink = if (dark) 0xFFF4F4F4.toInt() else 0xFF1C1C1E.toInt()
        val red = if (dark) 0xFFFF6B5E.toInt() else 0xFFC5221F.toInt()
        val box = col().apply { setPadding(0, dp(18), 0, dp(4)) }
        box.addView(TextView(this).apply { text = title; setTextColor(ink); textSize = 19f; typeface = Look.bold; setPadding(dp(24), 0, dp(24), 0) }, lp())
        if (sub != null) box.addView(TextView(this).apply { text = sub; setTextColor(Look.alpha(ink, 0.6f)); textSize = 14f; setPadding(dp(24), dp(4), dp(24), 0) }, lp())
        lateinit var dlg: AlertDialog
        val ordered = choices.filter { !it.danger } + choices.filter { it.danger }
        for ((i, c) in ordered.withIndex()) {
            if (c.danger && i > 0) box.addView(View(this).apply { setBackgroundColor(Look.alpha(ink, 0.12f)) }, LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(6) })
            box.addView(TextView(this).apply {
                text = c.label; textSize = 16.5f; setTextColor(if (c.danger) red else ink)
                if (c.danger) { typeface = Look.bold; background = GradientDrawable().apply { setColor(Look.alpha(red, 0.10f)); cornerRadius = dpf(12f) } }
                setPadding(dp(24), dp(14), dp(24), dp(14))
                val ripple = android.util.TypedValue(); context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
                if (!c.danger) setBackgroundResource(ripple.resourceId)
                setOnClickListener { dlg.dismiss(); c.run() }
            }, LinearLayout.LayoutParams(-1, -2).apply { if (c.danger) setMargins(dp(12), dp(6), dp(12), 0) else topMargin = dp(if (i == 0) 10 else 0) })
        }
        dlg = dialog().setView(ScrollView(this).apply { addView(box) }).setNegativeButton("Cancel", null).create()
        dlg.show()
    }

    // ---- recording on the desk: its own keys on Cobalt 7.3+, else the macros from Settings
    /** Record the live look as the next cue: the desk's [RECORD]. */
    private fun deskRecordCue() = if (show.direct) congo.press("Record") else congo.macro(show.macroRecord)
    /** Update the live cue: [UPDATE]. */
    private fun deskUpdate() = if (show.direct) congo.press("Update") else congo.macro(show.macroUpdate)
    /** Record the selected channels as a group: [RECORD] & [GROUP]. */
    private fun deskRecordGroup() = if (show.direct) congo.combo("Record", "Group") else congo.macro(show.macroGroup)
    /** Record the selection as a preset: [RECORD] & [PRESET]. */
    private fun deskRecordPreset() = if (show.direct) congo.combo("Record", "Preset") else congo.macro(show.macroPreset)
    /** How it's done, for the pop-ups. */
    private fun how(macro: Int) = if (show.direct) "on the desk" else "desk macro $macro"

    private fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show()

    /** A name to type; [clearLabel] adds a button that clears it (calls back with null). */
    private fun askName(title: String, start: String, clearLabel: String?, done: (String?) -> Unit) {
        val e = input().apply { setText(start); hint = "Name"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; setSelection(start.length) }
        val box = FrameLayout(this).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(e) }
        val d = dialog().setTitle(title).setView(box).setPositiveButton("Save") { _, _ -> done(e.text.toString()) }.setNegativeButton("Cancel", null)
        if (clearLabel != null) d.setNeutralButton(clearLabel) { _, _ -> done(null) }
        d.show(); e.requestFocus()
    }

    /** Full on top, the level fader standing up, Out at the bottom, and the level as a number. */
    private var levelFader: Fader? = null
    private var levelPct: TextView? = null

    /**
     * After picking a new light, the level fader shows that light's own level — 0 if Foco never set it —
     * so the next drag starts from there instead of jumping it to the last light's level (kind to the bulbs).
     */
    private fun levelFrom(channels: Collection<Int>) {
        intensity = channels.mapNotNull { chanLevel[it] }.maxOrNull() ?: 0f
        levelFader?.value = intensity; levelPct?.text = "${(intensity * 100).toInt()}%"
    }

    private fun levelColumn(): View {
        val t = Look.t
        val c = col().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val lt = text("${(intensity * 100).toInt()}%", 15f, t.ink, true).apply { gravity = Gravity.CENTER }
        val fd = Fader(this).apply {
            value = intensity; contentDescription = "Intensity"
            onChange = { lv -> intensity = lv; lt.text = "${(lv * 100).toInt()}%"; congo.intensity(lv); noteLevel(lv) }
        }
        levelFader = fd; levelPct = lt
        c.addView(text("LEVEL", 11f, t.sub, true).apply { gravity = Gravity.CENTER; letterSpacing = 0.12f }, lp(top = 4))
        c.addView(lt, lp(top = 3))
        c.addView(key("Full", size = 13f).apply { onTap = { intensity = 1f; fd.value = 1f; lt.text = "100%"; congo.intensity(1f); noteLevel(1f) } }, lp(h = dp(52), top = 4))
        c.addView(fd, LinearLayout.LayoutParams(-1, 0, 1f))
        c.addView(key("Out", size = 13f).apply { onTap = { intensity = 0f; fd.value = 0f; lt.text = "0%"; congo.intensity(0f); noteLevel(0f) } }, lp(h = dp(52)))
        return c
    }

    // ---------------------------------------------------------------- stage: the theatre's lighting plan

    /** Levels the phone has set, by console channel (what the plan shows as a glow). */
    private val chanLevel = HashMap<Int, Float>()
    private var stageView: StageView? = null

    private fun noteLevel(v: Float) { for (c in selected) chanLevel[c] = v; stageView?.invalidate() }

    private fun fixChannel(f: IkcPlan.Fix) = show.fixtureChannel[f.id] ?: f.defaultChannel

    private fun stageTab(): View {
        val t = Look.t
        val v = col().apply { setPadding(dp(10), 0, dp(10), dp(6)) }
        v.addView(text("IKC Šentjur · tap lights to select · hold one to set its channel · pinch or double-tap to zoom", 11.5f, t.sub).apply { setPadding(dp(6), 0, dp(6), dp(4)); maxLines = 2 }, lp())
        val sv = StageView(this).apply {
            contentDescription = "Lighting plan of IKC Šentjur"
            isSelected = { f -> fixChannel(f) in selected }
            levelOf = { f -> chanLevel[fixChannel(f)] ?: 0f }
            reachable = { f -> show.canSelect(fixChannel(f)) }
            onTap = { f ->
                val n = fixChannel(f)
                if (!show.canSelect(n)) toast(if (show.cobalt73) "Channel $n is outside 1–512" else "Channel $n isn't on a direct-select page — set the pages in Settings › Channels")
                else { toggleChannel(n); stageFoot() }
            }
            onLong = { f -> setFixtureChannel(f) }
        }
        stageView = sv
        // the plan in a raised panel, the level fader beside it
        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val frame = FrameLayout(this).apply {
            background = GradientDrawable().apply { cornerRadius = dpf(Look.t.radius.coerceAtMost(18f)); setColor(Look.mix(t.bg, if (t.dark) Color.WHITE else Color.BLACK, if (t.dark) 0.04f else 0.025f)) }
            clipToOutline = true
            addView(sv, FrameLayout.LayoutParams(-1, -1))
            addView(key("⤢", size = 16f, role = Key.Role.QUIET).apply { contentDescription = "Whole plan"; onTap = { sv.zoomOverview() } },
                FrameLayout.LayoutParams(dp(50), dp(50), Gravity.TOP or Gravity.END))
        }
        body.addView(frame, LinearLayout.LayoutParams(0, -1, 1f))
        body.addView(levelColumn(), LinearLayout.LayoutParams(dp(70), -1).apply { marginStart = dp(4) })
        v.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        val foot = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        selText = text("", 13f, t.ink, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(6), 0, dp(4), 0) }
        foot.addView(selText, LinearLayout.LayoutParams(0, -2, 1f))
        stageColour = key("Colour", size = 13f).apply { onTap = { show.tab = "colour"; build() } }
        foot.addView(stageColour, LinearLayout.LayoutParams(dp(92), dp(54)))
        foot.addView(key("Clear", size = 13f).apply { onTap = { selected.clear(); consoleClear(); stageFoot() } }, LinearLayout.LayoutParams(dp(84), dp(54)))
        v.addView(foot, lp(top = 4))
        stageFoot()
        return v
    }

    private var stageColour: Key? = null

    /** Update the line under the plan (and the plan) after the selection changes. */
    private fun stageFoot() {
        saySelection()
        val leds = IkcPlan.fixtures.any { it.kind == IkcPlan.Kind.LED && fixChannel(it) in selected }
        stageColour?.let { it.visibility = if (leds) View.VISIBLE else View.GONE }
        stageView?.invalidate()
    }

    private fun setFixtureChannel(f: IkcPlan.Fix) {
        val name = IkcPlan.battenName[f.id]?.let { "${f.id} / $it" } ?: f.id
        askNumber("$name — console channel", fixChannel(f)) { n ->
            if (n == f.defaultChannel) show.fixtureChannel.remove(f.id) else show.fixtureChannel[f.id] = n
            show.save(); stageView?.invalidate()
        }
    }

    private fun confirmMacro(title: String, msg: String, n: Int) {
        dialog().setTitle(title).setMessage(msg).setPositiveButton(title) { _, _ -> congo.macro(n) }.setNegativeButton("Cancel", null).show()
    }

    /** "Level" and a sideways fader for the intensity of what's selected. */
    private var levelText: TextView? = null
    private fun levelRow(): View {
        val t = Look.t
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val lt = text("${(intensity * 100).toInt()}%", 15f, t.ink, true).apply { gravity = Gravity.CENTER }
        levelText = lt
        r.addView(text("Level", 13f, t.sub, true), LinearLayout.LayoutParams(dp(52), -2).apply { marginStart = dp(6) })
        r.addView(Fader(this, vertical = false).apply {
            value = intensity; contentDescription = "Intensity"
            onChange = { lv -> intensity = lv; lt.text = "${(lv * 100).toInt()}%"; congo.intensity(lv) }
        }, LinearLayout.LayoutParams(0, -1, 1f))
        r.addView(lt, LinearLayout.LayoutParams(dp(56), -2))
        return r
    }

    private fun setIntensity(v: Float) { intensity = v; congo.intensity(v); showTab() }

    // ---------------------------------------------------------------- colour

    private val swatches = listOf(
        Triple("Red", 0f, 1f), Triple("Amber", 0.085f, 1f), Triple("Yellow", 0.15f, 1f), Triple("Green", 0.33f, 1f),
        Triple("Cyan", 0.5f, 1f), Triple("Blue", 0.62f, 1f), Triple("Congo", 0.68f, 1f), Triple("UV", 0.75f, 1f),
        Triple("Magenta", 0.83f, 1f), Triple("Pink", 0.93f, 0.55f), Triple("Warm", 0.08f, 0.32f), Triple("White", 0f, 0f))

    private fun colourTab(): View {
        val t = Look.t
        val v = col().apply { setPadding(dp(12), dp(2), dp(12), dp(6)) }
        val readout = text("", 13f, t.sub, true).apply { gravity = Gravity.CENTER }
        fun say() { readout.text = "Hue ${(hue * 360).toInt()}°   ·   Saturation ${(sat * 100).toInt()}%" }
        val wheel = ColorWheel(this).apply {
            set(this@FocoActivity.hue, this@FocoActivity.sat); contentDescription = "Colour wheel"
            onChange = { h, s -> hue = h; sat = s; say(); sendColour(h, s) }
        }
        say()
        if (sideways) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(wheel, LinearLayout.LayoutParams(0, -1, 1f))
            val side = col()
            side.addView(readout, lp())
            side.addView(swatchGrid(wheel, 4, ::say), lp(top = 6))
            side.addView(levelRow(), lp(h = dp(56), top = 6))
            r.addView(side, LinearLayout.LayoutParams(0, -1, 1.3f))
            v.addView(r, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            v.addView(wheel, LinearLayout.LayoutParams(-1, 0, 1f))
            v.addView(readout, lp(top = 2))
            v.addView(swatchGrid(wheel, 6, ::say), lp(top = 6))
            v.addView(levelRow(), lp(h = dp(56), top = 4))
        }
        return v
    }

    private fun swatchGrid(wheel: ColorWheel, cols: Int, say: () -> Unit): View {
        val g = col()
        swatches.chunked(cols).forEach { chunk ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((name, h, s) in chunk) r.addView(key(name, size = 11.5f).apply {
                swatch = if (name == "Congo") 0xFF1F1A9E.toInt() else Color.HSVToColor(floatArrayOf(h * 360, if (name == "White") 0f else s, if (name == "UV") 0.85f else 1f))
                onTap = { hue = h; sat = s; wheel.set(h, s); say(); sendColour(h, s) }
            }, LinearLayout.LayoutParams(0, dp(54), 1f))
            g.addView(r)
        }
        return g
    }

    // ---------------------------------------------------------------- move (moving heads)

    private var padLock = 0

    private fun moveTab(): View {
        val t = Look.t
        val v = col().apply { setPadding(dp(12), dp(2), dp(12), dp(6)) }
        val pad = XYPad(this).apply {
            set(this@FocoActivity.pan, this@FocoActivity.tilt); fine = this@FocoActivity.fine; lock = padLock; contentDescription = "Position: up is the back of the stage"
            onChange = { p, tl -> pan = p; tilt = tl; sendPosition(p, tl) }
        }
        val padFrame = FrameLayout(this).apply {
            addView(pad, FrameLayout.LayoutParams(-1, -1))
            addView(key("⟲", size = 18f, role = Key.Role.QUIET).apply { contentDescription = "Which way the lights move"; onTap = { orientationMenu() } },
                FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
        }
        val controls = col()
        // what the lower half shows
        val sec = show.moveSection
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((id, name) in listOf("position" to "Position", "colour" to "Colour", "focus" to "Focus", "beam" to "Beam"))
            tabs.addView(key(name, size = 13.5f).apply { on = sec == id; onTap = { show.moveSection = id; if (id == "focus" || id == "beam") openPalettePage(if (id == "focus") show.focusPage else show.beamPage); showTab() } }, LinearLayout.LayoutParams(0, dp(50), 1f))
        controls.addView(tabs, lp())
        when (sec) {
            "colour" -> controls.addView(moveColours(), lp(top = 2))
            "focus" -> controls.addView(palettes(show.focusPage, "Focus"), lp(top = 2))
            "beam" -> controls.addView(palettes(show.beamPage, "Beam"), lp(top = 2))
            else -> {
                controls.addView(row(
                    key("Fine", size = 14f).apply { on = fine; onTap = { fine = !fine; on = fine; pad.fine = fine } } to 1f,
                    key("Centre", size = 14f).apply { onTap = { pan = 0.5f; tilt = 0.5f; pad.set(0.5f, 0.5f); sendPosition(0.5f, 0.5f) } } to 1f,
                    key(when (padLock) { 1 -> "↕ only"; 2 -> "↔ only"; else -> "Lock" }, when (padLock) { 1 -> "back–front"; 2 -> "side–side"; else -> "straight line" }, size = 14f).apply {
                        on = padLock != 0; onTap = { padLock = (padLock + 1) % 3; pad.lock = padLock; label = when (padLock) { 1 -> "↕ only"; 2 -> "↔ only"; else -> "Lock" }
                            sub = when (padLock) { 1 -> "back–front"; 2 -> "side–side"; else -> "straight line" }; on = padLock != 0 } } to 1f,
                    key("Tap", if (bpm > 0) "$bpm BPM" else "tempo", size = 14f).apply { onTap = { tapTempo(this) } } to 1f,
                    h = 56), lp(top = 2))
                // eight spots: tap to go there, hold to keep where the heads point now
                for (half in 0..1) {
                    val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    for (i in half * 4 until half * 4 + 4) {
                        val sp = show.spots[i]
                        r.addView(key("P${i + 1}", if (sp == null) "hold to save" else "%d · %d".format((sp.first * 100).toInt(), (sp.second * 100).toInt()), size = 15f).apply {
                            on = sp != null && kotlin.math.abs(sp.first - pan) < 0.002f && kotlin.math.abs(sp.second - tilt) < 0.002f
                            onTap = {
                                val s2 = show.spots[i]
                                if (s2 == null) toast("Point the lights with the pad, then hold P${i + 1} to keep that spot")
                                else { pan = s2.first; tilt = s2.second; pad.set(pan, tilt); sendPosition(pan, tilt); showTab() }
                            }
                            onLong = {
                                show.spots[i] = pan to tilt; show.save()
                                toast("P${i + 1} saved · %d · %d".format((pan * 100).toInt(), (tilt * 100).toInt())); showTab()
                            }
                        }, LinearLayout.LayoutParams(0, dp(54), 1f))
                    }
                    controls.addView(r, lp())
                }
            }
        }
        controls.addView(levelRow(), lp(h = dp(54), top = 2))
        if (sideways) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(padFrame, LinearLayout.LayoutParams(0, -1, 1f))
            r.addView(ScrollView(this).apply { addView(controls) }, LinearLayout.LayoutParams(0, -1, 1.2f))
            v.addView(r, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            v.addView(padFrame, LinearLayout.LayoutParams(-1, 0, 1f))
            v.addView(controls, lp(top = 4))
        }
        return v
    }

    /** Colours for the selected heads, without leaving the Move tab. */
    private fun moveColours(): View {
        val g = col()
        swatches.chunked(6).forEach { chunk ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((name, h, s) in chunk) r.addView(key(name, size = 11.5f).apply {
                swatch = if (name == "Congo") 0xFF1F1A9E.toInt() else Color.HSVToColor(floatArrayOf(h * 360, if (name == "White") 0f else s, if (name == "UV") 0.85f else 1f))
                onTap = { hue = h; sat = s; sendColour(h, s) }
            }, LinearLayout.LayoutParams(0, dp(50), 1f))
            g.addView(r)
        }
        g.addView(key("More colours — colour wheel", size = 13f, role = Key.Role.QUIET).apply { onTap = { show.tab = "colour"; build() } }, lp(h = dp(48)))
        return g
    }

    /** Ask the desk for a direct-select page (and its labels), so its palettes can be shown and pressed. */
    private fun openPalettePage(page: Int) { congo.selectPage(page); consolePage = page; congo.refresh() }

    /** The first 12 keys of a direct-select page — where focus (zoom, iris, focus) or beam (gobo, prism, frost) palettes live. */
    private fun palettes(page: Int, what: String): View {
        val t = Look.t
        val g = col()
        val labels = consoleLabels[page]
        for (row in 0 until 3) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 1..4) {
                val k = row * 4 + c
                val lab = labels?.get(k)?.takeIf { it.isNotBlank() }
                r.addView(key(lab ?: "$what $k", if (lab != null) "$k" else null, size = if (lab != null) 13f else 12.5f).apply {
                    pressDelay = 60; contentDescription = "$what palette $k"
                    onTap = { if (consolePage != page) { congo.selectPage(page); consolePage = page }; congo.selectKey(k, true) }
                }, LinearLayout.LayoutParams(0, dp(50), 1f))
            }
            g.addView(r)
        }
        g.addView(text("Palettes from the desk's direct-select page $page — record your ${what.lowercase()} palettes there (Settings › Move). Select the lights first.", 11.5f, t.sub).apply { setPadding(dp(6), dp(4), dp(6), 0); maxLines = 2 }, lp())
        return g
    }

    private fun tapTempo(k: Key) {
        congo.tap(1)
        val now = System.currentTimeMillis()
        if (taps.isNotEmpty() && now - taps.last() > 2500) taps.clear()
        taps.add(now); while (taps.size > 6) taps.removeAt(0)
        if (taps.size >= 2) bpm = (60000.0 / ((taps.last() - taps.first()).toDouble() / (taps.size - 1))).toInt()
        k.sub = if (bpm > 0) "$bpm BPM" else "tempo"; k.invalidate()
    }

    // ---------------------------------------------------------------- settings

    private fun openSettings() {
        val t = Look.t
        val sheet = FrameLayout(this).apply { setBackgroundColor(t.bg); isClickable = true }
        val v = col().apply { setPadding(dp(18), dp(8), dp(18), dp(28)) }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(text("Settings", 26f, t.ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(key("Done", role = Key.Role.ACCENT, size = 15f).apply { onTap = { saveSettings(); root.removeView(sheet); build() } }, LinearLayout.LayoutParams(dp(96), dp(56)))
        v.addView(head, lp())

        fun section(s: String) = v.addView(text(s.uppercase(), 12f, t.sub, true).apply { letterSpacing = 0.12f }, lp(top = 22))
        fun note(s: String) = v.addView(text(s, 13.5f, t.sub).apply { setLineSpacing(0f, 1.25f) }, lp(top = 6))
        fun field(label: String, value: String, number: Boolean, hint: String = ""): EditText {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            r.addView(text(label, 15f, t.ink, true), LinearLayout.LayoutParams(0, -2, 1f))
            val e = input().apply {
                setText(value); this.hint = hint; typeface = Look.bold; textSize = 16f
                gravity = Gravity.END or Gravity.CENTER_VERTICAL; setSingleLine()
                inputType = if (number) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                styleBox(this, onPage = true)
            }
            r.addView(e, LinearLayout.LayoutParams(dp(if (number) 110 else 190), -2))
            v.addView(r, lp(top = 10)); return e
        }

        section("App")
        v.addView(text("Foco ${updater.versionName}  ·  build ${updater.installed}", 15f, t.ink, true), lp(top = 8))
        val uk = key("Check for updates", size = 15f).apply {
            onTap = { if (updater.step == Updater.Step.AVAILABLE || updater.step == Updater.Step.FAILED && updater.newBuild > updater.installed) updater.install() else updater.check() }
        }
        updateKey = uk
        v.addView(row(uk to 1f, h = 64), lp(top = 6))
        note("Finds the newest Foco on your GitHub releases and installs it over this one — your cues, positions and settings stay.")
        showUpdate()
        if (updater.step == Updater.Step.IDLE) updater.check()

        section("Console")
        val ip = field("Console address", show.host, false, "192.168.188.72")
        // pick a console, like the ETC app's list
        val known = (listOf(show.host) + show.recentHosts + "192.168.188.72").filter { it.isNotBlank() }.distinct().take(4)
        val pick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (h in known) pick.addView(key("congo", h, size = 14f).apply {
            on = h == show.host
            onTap = { ip.setText(h); saveSettings(); congo.refresh(); root.removeView(sheet); openSettings() }
        }, LinearLayout.LayoutParams(0, dp(60), 1f))
        v.addView(pick, lp(top = 8))
        v.addView(row(key("Test connection", if (link.replying) "console replied ✓" else null, size = 14f).apply { onTap = { saveSettings(); congo.refresh(); postDelayed({ updateStatus(); sub = if (link.replying) "console replied ✓" else "no reply yet — see below"; invalidate() }, 1500) } } to 1f, h = 58), lp(top = 4))
        note("One time, on the desk (Cobalt: Browser › General Settings › Play Settings › Show Control › OSC; Congo: the same place):\n" +
            "1 · Activate OSC: On\n" +
            "2 · Input Port: ${show.sendPort}  — if your desk shows another number, put that number in Advanced › Desk OSC port\n" +
            "3 · Output Port: ${show.listenPort}\n" +
            "4 · Output IPs: ${OscLink.phoneIp()}  (this phone — then names and levels show here)\n" +
            "The ETC app doesn't need this because it uses ETC's own connection; Foco uses the desk's OSC remote (Congo 6.3+ or Cobalt).")
        // ports: rarely changed, so tucked away
        val sp = field("Desk OSC port", show.sendPort.toString(), true)
        val lpt = field("Phone listens on", show.listenPort.toString(), true)
        val portRows = listOf(sp.parent as View, lpt.parent as View)
        portRows.forEach { it.visibility = View.GONE }
        val adv = text("Advanced: ports ▸", 14f, t.accent, true).apply { setPadding(dp(4), dp(14), dp(4), dp(6)) }
        adv.setOnClickListener {
            val showing = portRows[0].visibility == View.VISIBLE
            portRows.forEach { it.visibility = if (showing) View.GONE else View.VISIBLE }
            adv.text = if (showing) "Advanced: ports ▸" else "Advanced: ports ▾"
        }
        v.removeView(adv); v.addView(adv, v.indexOfChild(portRows[0]))

        section("Masters on the Faders tab (Congo Kid: 40)")
        val mr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (n in listOf(10, 20, 30, 40)) mr.addView(key("$n", size = 16f).apply { on = show.masters == n; onTap = { show.masters = n; show.save(); root.removeView(sheet); openSettings() } }, LinearLayout.LayoutParams(0, dp(58), 1f))
        v.addView(mr, lp(top = 6))

        section("Console software")
        val sw = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        sw.addView(key("Cobalt 7.3+", "select by number", size = 14f).apply { on = show.cobalt73; onTap = { saveSettings(); show.cobalt73 = true; show.save(); root.removeView(sheet); openSettings() } }, LinearLayout.LayoutParams(0, dp(62), 1f))
        sw.addView(key("Older", "Congo · Cobalt 7.1", size = 14f).apply { on = !show.cobalt73; onTap = { saveSettings(); show.cobalt73 = false; show.save(); root.removeView(sheet); openSettings() } }, LinearLayout.LayoutParams(0, dp(62), 1f))
        v.addView(sw, lp(top = 6))
        note(if (show.cobalt73) "Foco selects channels 1–512 by number — no direct-select setup needed. The pages below only decide which 40 channels each Select-tab page shows."
            else "Older software can't select channels by number, so Foco uses the console's direct selects (set up below).")

        section("Channels on the Select and Stage tabs")
        note("Foco picks channels with the console's direct selects: 40 per page. On the desk, set direct-select pages to the type Channels, each starting at the channel below. The defaults fit IKC Šentjur: page 1 = 1–40 and page 2 = 41–80 (circuits R1–R77), pages 3–5 = 131–250 (the RGBW LEDs). Pages you don't use for channels stay free for palettes and presets.")
        val cr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (n in 1..5) cr.addView(key("$n", if (n == 1) "page" else "pages", size = 15f).apply { on = show.channelPages == n; onTap = { saveSettings(); show.channelPages = n; show.save(); root.removeView(sheet); openSettings() } }, LinearLayout.LayoutParams(0, dp(58), 1f))
        v.addView(cr, lp(top = 6))
        val bankFields = (1..5).map { pg -> field("Page $pg starts at channel", show.bankStart[pg - 1].toString(), true).also { if (pg > show.channelPages) (it.parent as View).alpha = 0.45f } }

        section("Recording on the desk")
        val how = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        how.addView(key("Desk keys", "Cobalt 7.3+", size = 14f).apply { on = show.deskKeys; onTap = { saveSettings(); show.deskKeys = true; show.save(); root.removeView(sheet); openSettings() } }, LinearLayout.LayoutParams(0, dp(62), 1f))
        how.addView(key("Macros", "your own", size = 14f).apply { on = !show.deskKeys; onTap = { saveSettings(); show.deskKeys = false; show.save(); root.removeView(sheet); openSettings() } }, LinearLayout.LayoutParams(0, dp(62), 1f))
        v.addView(how, lp(top = 6))
        note(if (show.direct) "Foco presses the desk's own keys: Record = [RECORD] (next cue), Update = [UPDATE], a group = [RECORD] & [GROUP], a look as preset = [RECORD] & [PRESET]. Keep the Main Playback or Live tab in front on the desk — Record and Update work on the tab that's in front."
            else "Foco runs a macro you record once on the desk for each job (a macro that doesn't exist simply does nothing). On Cobalt 7.3+ you can use the desk keys instead.")
        val mRec = field("Record cue — macro", show.macroRecord.toString(), true)
        val mUpd = field("Update cue — macro", show.macroUpdate.toString(), true)
        val mGrp = field("Record group — macro", show.macroGroup.toString(), true)
        val mClr = field("Clear selection — macro", show.macroClear.toString(), true)
        val mPre = field("Record preset — macro", show.macroPreset.toString(), true)
        if (show.direct) listOf(mRec, mUpd, mGrp, mClr, mPre).forEach { (it.parent as View).visibility = View.GONE }
        section("Move tab")
        val fr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fr.addView(key("Up = back", if (show.flipTilt) "tilt turned" else "tilt as is", size = 14f).apply { on = show.flipTilt; onTap = { saveSettings(); show.flipTilt = !show.flipTilt; show.save(); root.removeView(sheet); openSettings() } }, LinearLayout.LayoutParams(0, dp(60), 1f))
        fr.addView(key("Swap left/right", if (show.flipPan) "pan turned" else "pan as is", size = 14f).apply { on = show.flipPan; onTap = { saveSettings(); show.flipPan = !show.flipPan; show.save(); root.removeView(sheet); openSettings() } }, LinearLayout.LayoutParams(0, dp(60), 1f))
        v.addView(fr, lp(top = 6))
        v.addView(row(key("Swap up/down ↔ left/right", if (show.swapAxes) "on — heads hung sideways" else "off", size = 14f).apply { on = show.swapAxes; onTap = { saveSettings(); show.swapAxes = !show.swapAxes; show.save(); root.removeView(sheet); openSettings() } } to 1f, h = 60), lp(top = 4))
        note("The pad is the stage seen from above: up is the back, down is the audience. If the heads go the wrong way, change these.")
        val focusF = field("Focus palettes page", show.focusPage.toString(), true)
        val beam = field("Beam palettes page", show.beamPage.toString(), true)
        note("Cobalt 7.3 can't set zoom, focus or gobo by number over the network, so the Focus and Beam sections show palettes from these direct-select pages. On the desk, record palettes (zoom, iris, focus / gobo, prism, frost) on those pages.")

        section("Theme")
        val themes = col()
        Themes.all.chunked(2).forEach { pair ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (th in pair) r.addView(ThemeCard(this, th, fontsFor(th), th.id == show.theme).apply {
                setOnClickListener { saveSettings(); show.theme = th.id; show.save(); root.removeView(sheet); build(); openSettings() }
            }, LinearLayout.LayoutParams(0, dp(132), 1f))
            themes.addView(r, lp(top = 4))
        }
        v.addView(themes, lp(top = 6))

        section("What's been sent")
        val logText = synchronized(link.log) { link.log.toList().takeLast(14).joinToString("\n") }.ifEmpty { "Nothing yet." }
        v.addView(text(logText, 12f, t.sub).apply { typeface = Typeface.MONOSPACE; setLineSpacing(0f, 1.2f) }, lp(top = 6))

        val sc = ScrollView(this).apply { addView(v) }
        sheet.addView(sc, FrameLayout.LayoutParams(-1, -1))
        sheet.tag = Runnable {
            show.host = ip.text.toString().trim()
            show.sendPort = sp.text.toString().toIntOrNull() ?: 8000
            show.listenPort = lpt.text.toString().toIntOrNull() ?: 7000
            show.macroRecord = mRec.text.toString().toIntOrNull() ?: show.macroRecord
            show.macroUpdate = mUpd.text.toString().toIntOrNull() ?: show.macroUpdate
            show.macroGroup = mGrp.text.toString().toIntOrNull() ?: show.macroGroup
            show.macroClear = mClr.text.toString().toIntOrNull() ?: show.macroClear
            show.macroPreset = mPre.text.toString().toIntOrNull() ?: show.macroPreset
            bankFields.forEachIndexed { i, e -> e.text.toString().toIntOrNull()?.takeIf { it in 1..9999 }?.let { show.bankStart[i] = it } }
            show.beamPage = (beam.text.toString().toIntOrNull() ?: show.beamPage).coerceIn(1, 5)
            show.focusPage = (focusF.text.toString().toIntOrNull() ?: show.focusPage).coerceIn(1, 5)
        }
        settingsSheet = sheet
        root.addView(sheet, FrameLayout.LayoutParams(-1, -1))
    }

    private var settingsSheet: FrameLayout? = null

    private fun saveSettings() {
        (settingsSheet?.tag as? Runnable)?.run()
        show.save()
        link.configure(show.host, show.sendPort, show.listenPort)
        updateStatus()
    }

    override fun onBackPressed() {
        val s = settingsSheet
        if (s != null && s.parent != null) { saveSettings(); root.removeView(s); settingsSheet = null; build() }
        else @Suppress("DEPRECATION") super.onBackPressed()
    }

    // ---------------------------------------------------------------- dialogs

    /** A text box that's easy to see: clear text, a filled background and an outline that lights up while typing. */
    private fun input(): EditText = EditText(this).also { styleBox(it, onPage = false) }

    /**
     * [onPage]: on Foco's own screens, in the theme's colours. Otherwise inside a pop-up, which is light or dark with the theme.
     */
    private fun styleBox(e: EditText, onPage: Boolean) {
        val t = Look.t
        val dark = t.dark
        val ink = if (onPage) t.ink else if (dark) 0xFFF4F4F4.toInt() else 0xFF1C1C1E.toInt()
        val fill = if (onPage) (if (t.style == KeyStyle.CLAY && !dark) 0xFFFAF5F0.toInt() else Look.mix(t.bg, if (dark) Color.WHITE else Color.BLACK, if (dark) 0.08f else 0.04f))
            else if (dark) 0xFF2C2C30.toInt() else 0xFFF3F0EC.toInt()
        val edge = if (onPage) Look.alpha(t.ink, if (dark) 0.35f else 0.28f) else if (dark) 0x80FFFFFF.toInt() else 0x66000000
        val focus = if (t.id == "paper") 0xFF16161A.toInt() else t.accent
        e.setTextColor(ink); e.setHintTextColor(Look.alpha(ink, 0.45f)); e.highlightColor = Look.alpha(focus, 0.35f)
        fun shape(c: Int, w: Float) = GradientDrawable().apply { cornerRadius = dpf(12f); setColor(fill); setStroke(dp(1) + (w * resources.displayMetrics.density).toInt(), c) }
        e.background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), shape(focus, 1.2f))
            addState(intArrayOf(), shape(edge, 0.3f))
        }
        e.setPadding(dp(14), dp(12), dp(14), dp(12))
        e.textSize = 17f
        if (Build.VERSION.SDK_INT >= 29) e.textCursorDrawable = GradientDrawable().apply { setColor(focus); setSize(dp(2), dp(20)) }
    }

    private fun dialog() = AlertDialog.Builder(this, if (Look.t.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)

    private fun askNumber(title: String, start: Int, done: (Int) -> Unit) {
        val e = input().apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(start.toString()); selectAll() }
        val box = FrameLayout(this).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(e) }
        dialog().setTitle(title).setView(box).setPositiveButton("OK") { _, _ -> e.text.toString().toIntOrNull()?.let(done) }.setNegativeButton("Cancel", null).show()
        e.requestFocus()
    }

    private fun askText(title: String, msg: String, start: String, done: (String) -> Unit) {
        val e = input().apply { setText(start); hint = "Name"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        val box = FrameLayout(this).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(e) }
        dialog().setTitle(title).setMessage(msg).setView(box).setPositiveButton("Record") { _, _ -> done(e.text.toString()) }.setNegativeButton("Cancel", null).show()
    }

    // ---------------------------------------------------------------- testing

    private fun demo() {
        show.cues.clear()
        listOf(1 to "Preset · house to half", 2 to "Opening wash", 3 to "Verse – warm amber", 4 to "Chorus – blue & movers", 5 to "Solo spot", 6 to "Blackout").forEach { show.cues.add(Cue(it.first, it.second)) }
        listOf("Front", "Back", "Movers", "LED bar", "Cyc", "Spot", "Haze", "House", "Side L", "Side R").forEachIndexed { i, s -> masterLabel[i + 1] = s; masterLevel[i + 1] = listOf(0.8f, 0.55f, 1f, 0.3f, 0f, 0.65f, 0.2f, 0f, 0.45f, 0.45f)[i] }
        masterPageLabel[1] = "Concert"
        masterLabel[11] = "Green"; masterLabel[12] = "Red"; masterLabel[13] = "White"; masterLabel[14] = "Yellow"; masterLabel[31] = "Wash"; masterLabel[32] = "Back"
        show.channelNames.clear(); show.groups.clear(); show.masterNames.clear()
        listOf("Front L", "Front C", "Front R", "Back L", "Back C", "Back R", "Side L", "Side R", "LED 1", "LED 2", "LED 3", "LED 4", "Mover 1", "Mover 2", "Mover 3", "Mover 4").forEachIndexed { i, s -> show.channelNames[i + 1] = s }
        show.groups.add(Group("Front wash", mutableListOf(1, 2, 3))); show.groups.add(Group("LED bar", mutableListOf(9, 10, 11, 12)))
        show.groups.add(Group("Movers", mutableListOf(13, 14, 15, 16))); show.groups.add(Group("Choir", mutableListOf(41, 42, 43, 44, 45)))
        show.looks.clear()
        show.looks.add(Preset("Front wash – warm", mutableListOf(1, 2, 3), 0.7f, 0.08f to 0.32f, null))
        show.looks.add(Preset("LED bar – blue", mutableListOf(9, 10, 11, 12), 0.85f, 0.62f to 1f, null))
        show.looks.add(Preset("Movers on singer", mutableListOf(13, 14, 15, 16), 1f, 0.83f to 1f, 0.55f to 0.35f))
        show.masterNames["1:4"] = "LED bar stage left"
        show.faderGroups.clear(); show.faderGroups["1:5"] = show.groups[0].id; show.groups[0].level = 0.6f
        show.faderGroups["1:6"] = show.groups[2].id; show.groups[2].level = 0.35f
        selected.addAll(listOf(9, 10, 11, 12, 13, 14))
        listOf(19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30).forEach { chanLevel[it] = 0.8f }
        listOf(37, 38, 39, 40, 41, 42, 43, 44).forEach { chanLevel[it] = 0.45f }
        chanLevel[161] = 1f; chanLevel[171] = 1f; chanLevel[181] = 1f; chanLevel[76] = 0.6f
        lastCue = 3; intensity = 0.75f; hue = 0.085f; sat = 0.9f; pan = 0.62f; tilt = 0.4f
        show.spots[0] = 0.5f to 0.5f; show.spots[1] = 0.62f to 0.4f; show.spots[4] = 0.2f to 0.7f
        consoleLabels[4] = hashMapOf(1 to "Zoom wide", 2 to "Zoom mid", 3 to "Zoom tight", 4 to "Soft edge", 5 to "Sharp", 6 to "Iris small")
        consoleLabels[5] = hashMapOf(1 to "Open", 2 to "Gobo dots", 3 to "Gobo leaves", 4 to "Prism 3", 5 to "Frost", 6 to "Gobo spin")
    }

    /** For tests: "go", "back", "master:3:0.5", "colour:0.6:1", "pantilt:0.3:0.7", "select:5", "page:2", "macro:901", "goto:4". */
    private fun testPress(s: String) {
        for (cmd in s.split(';')) {
            val a = cmd.split(':')
            when (a[0]) {
                "go" -> { congo.go(true); congo.go(false) }
                "back" -> { congo.back(true); congo.back(false) }
                "master" -> congo.masterLevel(a[1].toInt(), a[2].toFloat())
                "colour" -> congo.hueSat(a[1].toFloat(), a[2].toFloat())
                "pantilt" -> congo.panTilt(a[1].toFloat(), a[2].toFloat())
                "swap" -> { show.swapAxes = a[1] == "1" }
                "pad" -> { pan = a[1].toFloat(); tilt = a[2].toFloat(); sendPosition(pan, tilt) }
                "select" -> { congo.selectKey(a[1].toInt(), true); congo.selectKey(a[1].toInt(), false) }
                "page" -> congo.selectPage(a[1].toInt())
                "macro" -> congo.macro(a[1].toInt())
                "goto" -> congo.gotoStep(a[1].toInt(), a.getOrNull(2)?.toFloat())
                "level" -> congo.intensity(a[1].toFloat())
                "refresh" -> congo.refresh()
                "ch" -> toggleChannel(a[1].toInt())
                "clear" -> clearSelection()
                "rec" -> deskRecordCue()
                "upd" -> deskUpdate()
                "recgroup" -> deskRecordGroup()
                "recpreset" -> deskRecordPreset()
                "recmaster" -> show.groups.getOrNull(a[1].toInt())?.let { deskRecordMaster(it, show.masterPage, a[2].toInt()) }
                "look" -> show.looks.getOrNull(a[1].toInt())?.let { applyLook(it) }
                "preset" -> show.looks.getOrNull(a[1].toInt())?.let { recordPreset(it) }
                "gfader" -> show.groups.getOrNull(a[1].toInt())?.let { groupLevel(it, a[2].toFloat()) }
            }
        }
    }

    // ---------------------------------------------------------------- small views

    /** A raised panel in the theme's style. */
    private class Panel(c: Context) : LinearLayout(c) {
        private val r = RectF()
        init { orientation = VERTICAL; setWillNotDraw(false); if (Paintwork.needsSoftware()) setLayerType(LAYER_TYPE_SOFTWARE, null) }
        override fun onDraw(cv: Canvas) {
            val m = if (Look.t.style == KeyStyle.CLAY) 7 * Look.d else 2 * Look.d
            r.set(m, m, width - m, height - m)
            Paintwork.surface(cv, r, Look.t.surface.let { if (Look.t.style == KeyStyle.CLAY) Look.t.key else it }, false, false)
        }
    }

    /** One cue in the list. */
    private class CueRow(c: Context, val step: Int, val name: String, val live: Boolean) : View(c) {
        private val r = RectF(); private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        init { isClickable = true; isLongClickable = true; contentDescription = "Cue $step, $name"; if (Paintwork.needsSoftware()) setLayerType(LAYER_TYPE_SOFTWARE, null) }
        private var down = false
        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) { android.view.MotionEvent.ACTION_DOWN -> { down = true; invalidate() }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> { down = false; invalidate() } }
            return super.onTouchEvent(e)
        }
        override fun onDraw(cv: Canvas) {
            val t = Look.t; val d = Look.d
            val m = if (t.style == KeyStyle.CLAY) 6 * d else 2 * d
            r.set(m, m, width - m, height - m)
            Paintwork.surface(cv, r, if (live) t.accent else t.key, down, live, min(t.radius * d, 16 * d))
            val ink = if (live) t.onAccent else t.ink
            p.typeface = Look.bold; p.textSize = 17 * resources.displayMetrics.scaledDensity; p.color = if (live) ink else t.accent
            val cy = r.centerY() - (p.descent() + p.ascent()) / 2
            cv.drawText("$step", r.left + 18 * d, cy, p)
            p.color = ink; p.typeface = Look.face; p.textSize = 16 * resources.displayMetrics.scaledDensity
            var s = name; val maxW = r.width() - 110 * d
            while (p.measureText(s) > maxW && s.length > 2) s = s.dropLast(2) + "…"
            cv.drawText(s, r.left + 64 * d, cy, p)
            p.textAlign = Paint.Align.RIGHT; p.color = if (live) ink else t.sub; p.textSize = 13 * resources.displayMetrics.scaledDensity
            cv.drawText(if (live) "LIVE" else "GO TO ›", r.right - 16 * d, cy, p); p.textAlign = Paint.Align.LEFT
        }
    }

    /** A theme to pick, drawn in its own colours. */
    private class ThemeCard(c: Context, val th: Theme, val f: Pair<Typeface, Typeface>, val picked: Boolean) : View(c) {
        private val r = RectF(); private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        init { isClickable = true; contentDescription = "Theme ${th.name}"; setLayerType(LAYER_TYPE_SOFTWARE, null) }
        override fun onDraw(cv: Canvas) {
            val keep = Look.t; val kf = Look.face; val kb = Look.bold
            Look.t = th; Look.face = f.first; Look.bold = f.second
            val d = Look.d
            r.set(5 * d, 5 * d, width - 5 * d, height - 5 * d)
            p.color = th.bg; cv.drawRoundRect(r, 18 * d, 18 * d, p)
            if (picked) { p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = keep.accent; cv.drawRoundRect(r, 18 * d, 18 * d, p); p.style = Paint.Style.FILL }
            // a key, a GO key and a fader, in this theme
            val k = RectF(r.left + 14 * d, r.top + 16 * d, r.left + 70 * d, r.top + 58 * d)
            Paintwork.surface(cv, k, th.key, false, false, min(th.radius * d, 14 * d))
            val g = RectF(k.right + 12 * d, k.top, k.right + 68 * d, k.bottom)
            Paintwork.surface(cv, g, th.go, false, true, min(th.radius * d, 14 * d))
            p.typeface = f.second; p.textSize = 13 * resources.displayMetrics.scaledDensity; p.textAlign = Paint.Align.CENTER
            p.color = th.ink; cv.drawText("Flash", k.centerX(), k.centerY() + 5 * d, p)
            p.color = th.onAccent; cv.drawText("GO", g.centerX(), g.centerY() + 5 * d, p)
            val tr = RectF(r.right - 34 * d, r.top + 14 * d, r.right - 18 * d, r.bottom - 14 * d)
            if (tr.left > g.right + 6 * d) {
                Paintwork.well(cv, tr, 8 * d)
                p.color = th.accent; cv.drawRoundRect(RectF(tr.left + 3 * d, tr.top + tr.height() * 0.4f, tr.right - 3 * d, tr.bottom - 3 * d), 6 * d, 6 * d, p)
            }
            p.textAlign = Paint.Align.LEFT; p.color = th.ink; p.textSize = 15 * resources.displayMetrics.scaledDensity
            cv.drawText(th.name, r.left + 16 * d, r.bottom - 16 * d, p)
            Look.t = keep; Look.face = kf; Look.bold = kb
        }
    }
}
