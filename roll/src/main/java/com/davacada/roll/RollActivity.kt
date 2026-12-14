package com.davacada.roll

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.ExoPlayer
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

@UnstableApi
class RollActivity : Activity() {
    private lateinit var store: Projects
    private lateinit var root: FrameLayout
    private lateinit var screen: FrameLayout
    private val main = Handler(Looper.getMainLooper())
    private val bg = Executors.newFixedThreadPool(2)
    /** Runs [f] in the background, unless the screen is already gone (then there's nothing to update). */
    private fun work(f: () -> Unit) { if (!bg.isShutdown && !isDestroyed) try { bg.execute(f) } catch (e: java.util.concurrent.RejectedExecutionException) {} }
    private var insetTop = 0; private var insetBottom = 0

    private var project: Project? = null
    private var player: ExoPlayer? = null
    private var timeline: Timeline? = null
    private var timeText: TextView? = null
    private var playBtn: ImageView? = null
    private var lookTag: TextView? = null
    private var bottom: FrameLayout? = null
    private var panelOpen = false
    private var exporting: Render.Job? = null
    private val undo = ArrayList<String>(); private val redo = ArrayList<String>()

    /** Updates from GitHub; checked once when Roll opens, and from the update sheet. */
    private val updater by lazy { Updater(this) { onUpdateState() } }
    private var updateSheetOpen = false
    private fun onUpdateState() {
        if (updateSheetOpen) updateSheet()
        else if (project == null && updater.step == Updater.Step.AVAILABLE) home()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Projects(this)
        C.DENSITY = resources.displayMetrics.density
        Themes.load(this)
        window.setDecorFitsSystemWindows(false)
        root = FrameLayout(this).apply { background = grain() }
        screen = FrameLayout(this)
        root.addView(screen, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars())
            if (b.top != insetTop || b.bottom != insetBottom) { insetTop = b.top; insetBottom = b.bottom; screen.setPadding(0, insetTop, 0, insetBottom) }
            ins
        }
        setContentView(root)
        applyBars()
        home()
        if (savedInstanceState == null) intent?.getStringExtra("selftest")?.let { selfTest() }
        if (savedInstanceState == null) intent?.let { receiveShare(it) }
        if (savedInstanceState == null && intent?.getStringExtra("selftest") == null) updater.check()
        // back into the edit you were in after a theme change
        getSharedPreferences("roll", MODE_PRIVATE).let { pr -> pr.getString("reopen", null)?.let { id -> pr.edit().remove("reopen").apply(); store.all().firstOrNull { it.id == id }?.let { open(it) } } }
    }

    /** Dark status-bar icons on the paper themes. */
    private fun applyBars() = try {
        @Suppress("DEPRECATION") run { window.statusBarColor = Color.TRANSPARENT; window.navigationBarColor = Color.TRANSPARENT }
        val both = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (Themes.current.light) both else 0, both)
    } catch (e: Exception) {}

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Updater.ACTION_INSTALLED) { updater.onResult(intent); return }
        setIntent(intent)
        receiveShare(intent)
    }

    // ================================================================ shared from other apps

    /** Videos, photos and sounds shared to Roll from another app (gallery, Files, WhatsApp, …). */
    @Suppress("DEPRECATION")
    private fun receiveShare(i: Intent) {
        if (i.action != Intent.ACTION_SEND && i.action != Intent.ACTION_SEND_MULTIPLE) return
        val uris = ArrayList<Uri>()
        if (i.action == Intent.ACTION_SEND) (i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { uris.add(it) }
        else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.addAll(it) }
        if (uris.isEmpty()) i.clipData?.let { cd -> for (k in 0 until cd.itemCount) cd.getItemAt(k).uri?.let { uris.add(it) } }
        android.util.Log.i("ROLLTEST", "share: ${uris.size} file(s) ${i.type}")
        i.action = Intent.ACTION_MAIN   // handled: don't take it again after a rotation
        if (uris.isEmpty()) { toast("Nothing Roll can use was shared"); return }
        toast("Getting ${uris.size} file${if (uris.size == 1) "" else "s"}…")
        // the other app only lends the files for a moment, so Roll keeps its own copy
        work {
            val dir = File(filesDir, "shared").apply { mkdirs() }
            val got = uris.mapNotNull { u ->
                try {
                    val type = contentResolver.getType(u) ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(u.toString().substringAfterLast('.', "").lowercase()) ?: ""
                    val name = contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    val ext = name?.substringAfterLast('.', "")?.takeIf { it.length in 1..5 } ?: android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "bin"
                    // its own folder, so the clip keeps the name it had
                    val safe = (name?.substringBeforeLast('.') ?: "shared").replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(60).ifBlank { "shared" }
                    val f = File(File(dir, java.util.UUID.randomUUID().toString().take(8)).apply { mkdirs() }, "$safe.$ext")
                    contentResolver.openInputStream(u)!!.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                    Shared(Uri.fromFile(f), type, name?.substringBeforeLast('.') ?: "Sound")
                } catch (e: Exception) { android.util.Log.i("ROLLTEST", "share: couldn't copy $u: $e"); null }
            }
            android.util.Log.i("ROLLTEST", "share: copied ${got.size}")
            main.post { if (got.isEmpty()) toast("Couldn't read what was shared") else shareSheet(got) }
        }
    }

    private class Shared(val uri: Uri, val type: String, val name: String) { val audio get() = type.startsWith("audio/") }

    /** Where shared things go: a new project, the one that's open, or a recent one. */
    private fun shareSheet(items: List<Shared>) {
        val pics = items.filter { !it.audio }; val sounds = items.filter { it.audio }
        val what = listOfNotNull(
            pics.count { it.type.startsWith("video/") }.takeIf { it > 0 }?.let { "$it video${if (it == 1) "" else "s"}" },
            pics.count { !it.type.startsWith("video/") }.takeIf { it > 0 }?.let { "$it photo${if (it == 1) "" else "s"}" },
            sounds.size.takeIf { it > 0 }?.let { "$it sound${if (it == 1) "" else "s"}" }).joinToString(" · ")
        fun into(p: Project, fresh: Boolean) {
            closeSheet()
            if (project !== p) { if (fresh) store.save(p); if (pics.isEmpty()) open(p) }
            if (pics.isNotEmpty()) { addingTo = p; importClips(pics.map { it.uri }) { sounds.forEach { s -> addMusicNamed(s.uri, s.name) } } }
            else sounds.forEach { s -> addMusicNamed(s.uri, s.name) }
        }
        val col = vcol()
        col.addView(headline("Add to Roll", what))
        if (pics.isNotEmpty()) col.addView(action(R.drawable.i_add, "New project", "Starts with what you shared") {
            into(Project(name = "Roll " + SimpleDateFormat("d MMM", Locale.getDefault()).format(Date())), true) })
        val open = project
        if (open != null) col.addView(action(R.drawable.i_film, "Add to “${open.name}”", if (pics.isEmpty()) "On a free audio track at the playhead" else "After the selected clip") { into(open, false) })
        store.all().filter { it.id != open?.id && it.clips.isNotEmpty() }.take(if (open != null) 2 else 3).forEach { p ->
            col.addView(action(R.drawable.ic_reel, "Add to “${p.name}”", "${fmt(p.lengthMs)} · ${p.clips.size} clip${if (p.clips.size == 1) "" else "s"} · at the end") { into(p, false) })
        }
        if (pics.isEmpty() && open == null && store.all().none { it.clips.isNotEmpty() }) { toast("Sounds need a project with clips: start one first"); return }
        sheet(col)
    }

    /**
     * A self-test for the build machine (adb shell am start ... --es selftest 1): builds a project from the
     * files in files/selftest, shows framing, a dissolve, a photo and a reversed clip, then exports.
     * Progress is written to the log under "ROLLTEST".
     */
    private fun selfTest() {
        fun log(m: String) = android.util.Log.i("ROLLTEST", m)
        if (intent?.getStringExtra("selftest") == "tour-land") requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        work {
            try {
                val dir = File(filesDir, "selftest")
                val vids = (dir.listFiles { f -> f.name.endsWith(".mp4") } ?: emptyArray()).sortedBy { it.name }
                val photo = dir.listFiles { f -> f.name.endsWith(".jpg") }?.firstOrNull()
                fun clip(f: File): Clip {
                    val mr = MediaMetadataRetriever(); mr.setDataSource(f.path)
                    val dur = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
                    val w = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt(); val h = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
                    mr.release(); return Clip(Uri.fromFile(f).toString(), dur, 0, minOf(dur, 4000), w = w, h = h)
                }
                val p = Project(name = "Selftest"); p.aspect = "9:16"
                val a = clip(vids[0]).apply { fit = true; bg = "blur"; trans = "dissolve"; transMs = 1000 }
                val ph = Stills.stillClip(this, Stills.decodePhoto(this, Uri.fromFile(photo!!)), "photo", 3000).apply { trans = "zoom"; transMs = 800 }
                val b = clip(vids.getOrElse(1) { vids[0] }).apply { trans = "whip"; transMs = 800; rot = 8f; scale = 1.2f; speed = 1.5f; endMs = 5000 }
                log("reversing")
                val r = Stills.reverse(this, clip(vids[0]).apply { endMs = 3000 }) { } ?: error("reverse failed")
                p.clips.addAll(listOf(a, ph, b, r))
                p.texts.add(TextItem("Hello Roll", 300, 5200).apply { style = "box"; font = "anton"; y = 0.2f })
                p.grade.look = "vision500t"; p.grade.halation = 0.6f; p.grade.shSat = 0.5f
                vids.getOrNull(1)?.let { f -> p.audio.add(AudioItem(Uri.fromFile(f).toString(), "Test music", "music", 2000, 0, 4000, 5000).apply { fadeIn = 500; fadeOut = 1000 }) }
                p.texts.add(TextItem("a caption line here", 7000, 11000).apply { caption = true; style = "shadow"; y = 0.8f; size = 0.045f; words.addAll(listOf(0L, 800L, 1600L, 2400L)) })
                // the export test also cuts through an adjustment layer
                if (intent?.getStringExtra("selftest")?.startsWith("tour") != true) p.adjusts.add(Project.Adjust(at = 2000, lengthMs = 3000, grade = Grade(look = "bleach")))
                log("clips " + p.clips.joinToString { "${it.lengthMs}" })
                main.post {
                    store.save(p); open(p)
                    if (intent?.getStringExtra("selftest")?.startsWith("tour") == true) {
                        // a tour of the panels, for screenshots
                        val steps = if (intent?.getStringExtra("selftest") == "tour-tracks") listOf<Pair<String, () -> Unit>>(
                            "tracks" to { seekTimeline(4500); timeline?.selected = -1; refresh() },
                            "tracks-on" to { p.vMute = true; p.tLock = true; p.aTracks[0].solo = true; p.aTracks.add(Project.Track()); store.save(p); clipParams(); timeline?.invalidate() },
                            "add-sound" to { trackControl("a+") },
                            "overlay" to { closeSheet(); seekTimeline(1200); placeOverlays(listOf(clip(vids.getOrElse(1) { vids[0] }).apply { endMs = 4000; fit = true; scale = 0.42f; ox = 0.3f; oy = 0.3f })); seekTimeline(2500) },
                            "overlay-frame" to { p.overlays.firstOrNull()?.let { framePanelFor(it) } },
                            "tail" to { closeClipPanel(false); seekTimeline(p.lengthMs - 1500); placeOverlays(listOf(clip(vids[0]).apply { endMs = 5000 })) },
                            "adjust-layer" to { seekTimeline(3000); addAdjust(); editingAdjust?.grade?.let { it.look = "bleach"; it.exposure = 0.3f }; applyGrade() },
                            "adjust-done" to { closePanel(true); seekTimeline(p.lengthMs - 600); refresh() },
                            "music-tail" to { vids.getOrNull(1)?.let { f -> p.audio.add(AudioItem(Uri.fromFile(f).toString(), "Long music", "music", p.lengthMs - 1000, 0, 4500, 5000).apply { track = 0 }) }; store.save(p); refreshSoundtrack() },
                            "music-tail-end" to { seekTimeline(p.lengthMs - 300); refresh() },
                            "lift" to { seekTimeline(6500); clipToTrack(1, 1, 6000) },
                            "blade" to { closeSheet(); p.overlays.firstOrNull()?.let { timeline?.selected = -1; timeline?.selectedText = it.id; seekTimeline(it.at + it.lengthMs / 2); split() } },
                            "play" to { closeSheet(); seekTimeline(1000); togglePlay() },
                            "pause" to { togglePlay(); main.postDelayed({ android.util.Log.i("ROLLTEST", "after pause: main=${player?.isPlaying}/${player?.playWhenReady} bed=${bed?.isPlaying} v2=${ovPlayers[0]?.isPlaying} v3=${ovPlayers[1]?.isPlaying}") }, 1500) },
                            "blade-adjust" to { closeSheet(); p.adjusts.firstOrNull()?.let { timeline?.selected = -1; timeline?.selectedText = it.id; seekTimeline(it.at + it.lengthMs / 2); split(); p.adjusts.lastOrNull()?.let { b -> editAdjust(b) { adjustPanel() }; b.grade.exposure = -0.8f; closePanel(true) }; timeline?.invalidate()
                                val (x, y) = p.adjusts[0] to p.adjusts.last()
                                android.util.Log.i("ROLLTEST", "adjust A: ${p.gradeAt(x.at + 100).next?.exposure} look ${p.gradeAt(x.at + 100).next?.look} · B: ${p.gradeAt(y.at + 100).next?.exposure} look ${p.gradeAt(y.at + 100).next?.look} · same grade object: ${x.grade === y.grade}") } },
                            "add-text" to { closeSheet(); seekTimeline(1000); addText() },
                            "second-adjust" to { editingText = null; closeClipPanel(true); seekTimeline(2000); addAdjust(); closePanel(true); android.util.Log.i("ROLLTEST", "fx tracks ${p.adjusts.map { it.track }} text tracks ${p.texts.map { it.track }}") },
                            "fonts" to { closeSheet(); p.texts.firstOrNull { !it.caption }?.let { t -> t.text = "THE LAST WINTER"; t.font = "cinzel"; t.style = "plain"; seekTimeline(t.startMs + 600); textTab = "font"; textEditor(t) } },
                            "transform" to { timeline?.selected = 0; timeline?.selectedText = null; refresh(); transformMenu() },
                        ) else listOf<Pair<String, () -> Unit>>(
                            "editor" to { seekTimeline(1500); timeline?.selected = 0; refresh() },
                            "frame" to { framePanel(0) },
                            "keyframes" to { closePanel(false); seekTimeline(300); startKeyframes(p.clips[0]); seekTimeline(1800); p.clips[0].scale = 1.5f; p.clips[0].ox = 0.2f; p.clips[0].setKey(localOf(p.clips[0])); framePanel(0) },
                            "ramp" to { closePanel(false); p.clips[1].ramp = Clip.RAMPS[0].second.copyOf(); reloadPlayer(true); rampPanel(1) },
                            "detach" to { closeClipPanel(true); p.clips[1].ramp = null; reloadPlayer(true); timeline?.selected = 0; seekTimeline(300); detachSound(0) },
                            "export-panel" to { closePanel(true); openExport(); exFps = 60; exQuality = 3; renderExport() },
                            "export-close" to { closeExport() },
                            "markers" to { closePanel(true); seekTimeline(2000); toggleMarker(); seekTimeline(6000); toggleMarker(); p.audio.firstOrNull()?.let { audioEditor(it) } },
                            "beats" to { work { val a0 = p.audio.firstOrNull() ?: return@work; val b = Beats.find(this, a0.uri, a0.inMs, a0.lengthMs); main.post { b.forEach { p.markers.add(Marker(a0.startMs + it, true)) }; log("beats ${b.size}"); timeline?.invalidate() } } },
                            "multi" to { closeClipPanel(true); startMulti(0); timeline?.multi?.add(2); timeline?.invalidate(); multiPanel() },
                            "multi-done" to { endMulti() },
                            "ov-add" to { seekTimeline(1200); placeOverlays(listOf(clip(vids.getOrElse(1) { vids[0] }).apply { endMs = 4000; fit = true; scale = 0.8f })); seekTimeline(2200) },
                            "mask" to { p.overlays.firstOrNull()?.let { it.mask = "circle"; it.maskW = 0.6f; it.maskH = 0.6f; it.feather = 0.15f; maskPanel(it) } },
                            "blend" to { closeClipPanel(true); p.overlays.firstOrNull()?.let { it.blend = "screen"; blendPanel(it) } },
                            "key" to { closeClipPanel(true); p.overlays.firstOrNull()?.let { it.keyOn = true; it.keySim = 0.3f; keyPanel(it) } },
                            "stab" to { closeClipPanel(true); timeline?.selected = 0; seekTimeline(500)
                                work { val r = Stab.analyse(this, p.clips[0]) {}; main.post { log("stab samples ${r?.first?.size} max ${r?.first?.maxOrNull()}"); r?.let { p.clips[0].stab = it.first; p.clips[0].stabStep = it.second; p.clips[0].stabMode = "strong" }; stabPanel(0) } } },
                            "transition" to { closeClipPanel(false); transitionPanel(0) },
                            "text-style" to { closeClipPanel(false); seekTimeline(1500); textTab = "style"; textEditor(p.texts[0]) },
                            "text-font" to { val k = clipPanelBefore; textTab = "font"; textEditor(p.texts[0]); clipPanelBefore = k },
                            "text-motion" to { val k = clipPanelBefore; textTab = "motion"; textEditor(p.texts[0]); clipPanelBefore = k },
                            "audio" to { editingText = null; closeClipPanel(false); audioPanel() },
                            "sound-eq" to { SoundFx.PRESETS[0].second(p.clipFx); fxTab = "eq"; fxEditor(p.clipFx, "Clip sound (A1)") { audioPanel() } },
                            "sound-voice" to { fxTab = "voice"; fxEditor(p.clipFx, "Clip sound (A1)") { audioPanel() } },
                            "sound-panel" to { audioPanel() },
                            "captions" to { panelOpen = false; editBottom(); captionsPanel() },
                            "film" to { panelOpen = false; editBottom(); seekTimeline(5000); filmPanel(Looks.CINEMA) },
                            "adjust-split" to { closePanel(false); adjTab = "split"; adjustPanel() },
                            "adjust-effects" to { closePanel(false); adjTab = "effects"; adjustPanel() },
                            "adjust-overlays" to { closePanel(false); adjTab = "overlays"; adjustPanel() },
                            "adjust-skin" to { closePanel(false); adjTab = "mix"; mixColor = 8; p.grade.skinHue = 0.42f; p.grade.skinSat = 0.22f; p.grade.skinLum = 0.06f; p.grade.skinUnify = 0.3f; applyGrade(); adjustPanel() },
                            "home" to { closePanel(true); store.save(p); store.save(Project.from(p.json().put("id", java.util.UUID.randomUUID().toString()).put("name", "Anja promo")).apply { aspect = "16:9"; grade.look = "bleach" }); store.save(Project.from(p.json().put("id", java.util.UUID.randomUUID().toString()).put("name", "Piel Tropico")).apply { grade.look = "none" }); releasePlayer(); project = null; home() },
                            "updates" to { updater.check(); updateSheet() },
                        ) + Themes.ALL.filter { it.id in listOf("hud", "neon", "chrome", "comic", "console", "sumi") }.flatMap { t -> listOf<Pair<String, () -> Unit>>(
                            "theme-${t.id}" to {
                                closeSheet(); updateSheetOpen = false; Themes.use(t); root.background = grain(); applyBars()
                                releasePlayer(); timeline = null; open(p)
                            },
                            "home-${t.id}" to { closePanel(true); releasePlayer(); project = null; timeline = null; home(); updateSheet() },
                        ) } + listOf(
                            "theme-sheet" to { Themes.use(Themes.ALL[0]); root.background = grain(); releasePlayer(); timeline = null; open(p); main.postDelayed({ updateSheet() }, 800) },
                            "aspect" to { closePanel(false); aspectMenu() },
                        ) + (if (intent?.getStringExtra("selftest") == "tour-land") listOf<Pair<String, () -> Unit>>(
                            "panel-left" to { closeSheet(); prefs().edit().putBoolean("panelLeft", true).apply(); relayout() },
                            "left-film" to { filmPanel(Looks.MOODS) },
                            "left-text" to { closePanel(false); seekTimeline(1500); textTab = "color"; textEditor(p.texts[0]) },
                            "left-timeline" to { editingText = null; closeClipPanel(false); seekTimeline(6500) },
                        ) else emptyList())
                        steps.forEachIndexed { k, (name, f) -> main.postDelayed({ try { f() } catch (e: Throwable) { log("step $name failed: $e") }; main.postDelayed({ log("shot $k $name") }, 2500) }, 5000L + k * 6000L) }
                        main.postDelayed({ closeSheet(); log("tour done") }, 5000L + steps.size * 6000L)
                        return@post
                    }
                    val starts = (0..3).map { p.startOf(it) }
                    val shots = listOf(1500L, starts[1] - 10, starts[1] + 300, starts[2] - 150, starts[2] + 1500, starts[3] + 800)
                    shots.forEachIndexed { k, t -> main.postDelayed({ seekTimeline(t); log("shot $k at $t") }, 4000L + k * 4000L) }
                    main.postDelayed({
                        // a speed ramp and keyframes, to check the export follows them
                        p.clips.last().ramp = Clip.RAMPS[1].second.copyOf()
                        p.clips[0].apply { keys.clear(); keys.add(Key(0, 1f, 0f, 0f, 0f, 1f)); keys.add(Key(lengthMs, 1.6f, 0.2f, 0f, 10f, 1f)) }
                        p.xfadeMs = 500
                        store.save(p); log("expected length ${p.lengthMs} ms")
                        log("export start (with music)"); openExport(); exFormat = "video"; exShort = 360; exFps = 25; startExport()
                        // then once more without the music, to compare
                        val again = object : Runnable { override fun run() {
                            if (exporting != null || exportView == null || exDissolve != null) { main.postDelayed(this, 1000); return }
                            if (p.audio.isEmpty()) return
                            p.audio.clear(); p.normalize = false; store.save(p); log("export start (no music, no loudness)"); startExport()
                        } }
                        main.postDelayed(again, 5000)
                    }, 4000L + shots.size * 4000L)
                }
            } catch (e: Throwable) { log("failed: $e"); android.util.Log.e("ROLLTEST", "failed", e) }
        }
    }

    override fun onPause() { super.onPause(); player?.pause(); project?.let { store.save(it) }; if (project != null && ::glView.isInitialized) glView.onPause() }
    override fun onResume() { super.onResume(); if (project != null && ::glView.isInitialized) glView.onResume() }
    override fun onDestroy() { main.removeCallbacksAndMessages(null); releasePlayer(); exporting?.cancel?.invoke(); bg.shutdownNow(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            recorder != null -> toast("Tap the red button to stop recording")
            sheetView != null -> closeSheet()
            exportView != null -> { if (exporting == null) closeExport() else toast("Exporting · wait or tap Cancel") }
            panelOpen -> if (clipPanelBefore != null) { editingText = null; timeline?.selectedText = null; closeClipPanel(false) } else if (bottom?.findViewWithTag<View>("grade") != null || gradeBefore != null) closePanel(false) else { panelOpen = false; editBottom() }
            project != null -> { store.save(project!!); releasePlayer(); project = null; home() }
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun prefs() = getSharedPreferences("roll", MODE_PRIVATE)

    /** Turned sideways (or back): rebuild the editor in the new shape, keeping the edit, the time and the undo history. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (project != null && exportView == null) relayout()
    }

    /** True while the editor is rebuilt around the same player and viewer (turning the phone, moving the panel). */
    private var reusing = false
    private var lastRecover = 0L

    private fun relayout() {
        val p = project ?: return
        closeSheet(); editingText = null; framingClip = null; clipPanelBefore = null; gradeBefore = null; endAdjustEdit()
        store.save(p)
        // keep the player and the picture; only the layout around them changes
        (glView.parent as? android.view.ViewGroup)?.removeView(glView)
        main.removeCallbacks(ticker); timeline?.release(); timeline = null
        val u = ArrayList(undo); val r = ArrayList(redo)
        val t = timelineTime()
        reusing = true
        try { open(p, keepHistory = true) } finally { reusing = false }
        undo.clear(); undo.addAll(u); redo.clear(); redo.addAll(r)
        timeline?.setTime(t); refreshTime(); applyGrade(); updateFrame()
        playBtn?.setImageResource(if (player?.playWhenReady == true) R.drawable.i_pause else R.drawable.i_play)
        if (player?.isPlaying == true) { main.removeCallbacks(ticker); main.post(ticker) }
    }


    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 9) { if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) recordVoice() else toast("Roll needs the microphone for voiceovers") }
    }

    // ================================================================ home

    private fun home() {
        if (project != null) endAdjustEdit()
        screen.removeAllViews()
        val all = store.all()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(48)) }
        val brand = TextDraw.face(this, "michroma")

        // top bar: the reel and the wordmark, the LUT library on the right
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(22), dp(18), dp(14), dp(4))
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_reel); setColorFilter(C.AMBER) }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) })
            addView(context.text("ROLL", 17f, C.TEXT).apply { typeface = Themes.brand(context) ?: brand; letterSpacing = if (Themes.current.bold != null) 0.08f else 0.32f; if (Themes.current.bold != null) textSize = 22f * Themes.current.scale }, LinearLayout.LayoutParams(0, -2, 1f))
            val luts = store.lutDir.listFiles()?.size ?: 0
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(14), dp(8))
                background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Themes.alpha(C.TEXT, 0x22 / 255f)), pill(0, dpf(18f), dp(1), Themes.alpha(C.TEXT, 0x26 / 255f)), pill(Color.WHITE, dpf(18f)))
                addView(ImageView(context).apply { setImageResource(R.drawable.i_lut); setColorFilter(C.SUB) }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(7) })
                addView(context.text(if (luts > 0) "LUTs · $luts" else "Add LUT", 12.5f, C.SUB, true))
                setOnClickListener { pickLut() }
            })
            if (updater.step == Updater.Step.AVAILABLE) addView(context.text("Update", 12.5f, C.ON, true).apply {
                setPadding(dp(12), dp(8), dp(12), dp(8)); background = pill(C.AMBER, dpf(18f)); setOnClickListener { updateSheet() }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
            addView(ImageView(context).apply {
                setImageResource(R.drawable.i_more); setColorFilter(C.SUB); setPadding(dp(8), dp(8), dp(8), dp(8)); background = ripple(); contentDescription = "About and updates"
                setOnClickListener { updateSheet() }
            }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(4) })
        })

        // greeting
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val hello = when (hour) { in 5..11 -> "Good morning"; in 12..17 -> "Good afternoon"; else -> "Good evening" }
        col.addView(text(hello, 13f, C.SUB).apply { setPadding(dp(22), dp(26), dp(22), dp(2)) })
        col.addView(text(if (all.isEmpty()) "Let's make your first cut." else "What are we cutting today?", 26f, C.TEXT, true).apply {
            setPadding(dp(22), 0, dp(22), dp(18)); setLineSpacing(0f, 1.05f); letterSpacing = -0.01f })

        // primary action
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), dp(16), dp(18), dp(16))
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33000000), pill(C.AMBER, dpf(18f)), null)
            addView(FrameLayout(context).apply {
                background = pill(0x26000000, dpf(14f))
                addView(ImageView(context).apply { setImageResource(R.drawable.i_add); setColorFilter(C.ON) }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(14) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(context.text("New project", 17f, C.ON, true))
                addView(context.text("Videos and photos from your gallery", 12.5f, Themes.alpha(C.ON, 0.7f)).apply { setPadding(0, dp(1), 0, 0) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(context).apply { setImageResource(R.drawable.i_right); setColorFilter(C.ON) }, LinearLayout.LayoutParams(dp(20), dp(20)))
            setOnClickListener { newProject() }
            Themes.lift(this, dpf(18f))
        }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(18), 0, dp(18), dp(28)) })

        if (all.isEmpty()) {
            // what Roll does, in three lines
            col.addView(sectionLabel("WHAT'S INSIDE", null))
            listOf(Triple(R.drawable.i_film, "Film looks & your own LUTs", "Camera stocks, colour mix, skin tones, grain"),
                Triple(R.drawable.i_text, "Titles, captions & sound", "Cinematic fonts, auto captions, music, voiceover"),
                Triple(R.drawable.i_export, "Export your way", "24 · 25 · 30 fps, GIF and Telegram stickers")).forEach { (ic, t, sub) ->
                col.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(22), dp(10), dp(22), dp(10))
                    addView(FrameLayout(context).apply {
                        background = pill(C.SURF, dpf(12f), dp(1), Themes.alpha(C.TEXT, 0x14 / 255f))
                        addView(ImageView(context).apply { setImageResource(ic); setColorFilter(C.AMBER) }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
                    }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(16) })
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(context.text(t, 15f, C.TEXT, true)); addView(context.text(sub, 12.5f, C.SUB).apply { setPadding(0, dp(2), 0, 0) })
                    })
                })
            }
        } else {
            // continue: the last edit, large
            val last = all.first()
            col.addView(sectionLabel("CONTINUE", null))
            col.addView(FrameLayout(this).apply {
                clipToOutline = true; background = pill(C.SURF, dpf(18f))
                val img = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                addView(img, FrameLayout.LayoutParams(-1, -1))
                addView(View(context).apply { background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x14000000, 0xE6000000.toInt())) }, FrameLayout.LayoutParams(-1, -1))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM; setPadding(dp(18), 0, dp(14), dp(16))
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(context.text(meta(last).uppercase(), 10.5f, 0xCCEFE8DF.toInt(), mono = true).apply { letterSpacing = 0.06f })
                        addView(context.text(last.name, 21f, 0xFFF4EEE6.toInt(), true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(3), 0, 0) })
                        addView(context.text("Edited " + ago(last.updated), 12f, 0xB3EFE8DF.toInt()).apply { setPadding(0, dp(2), 0, 0) })
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(14), dp(8)); background = pill(0xF2EFE8DF.toInt(), dpf(20f))
                        addView(ImageView(context).apply { setImageResource(R.drawable.i_play); setColorFilter(0xFF111111.toInt()) }, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(6) })
                        addView(context.text("Resume", 13f, 0xFF111111.toInt(), true))
                    })
                }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
                foreground = ripple(pill(Color.WHITE, dpf(18f)))
                setOnClickListener { open(last) }; setOnLongClickListener { projectMenu(last); true }
                thumb(last, img, 720)
            }, LinearLayout.LayoutParams(-1, dp(214)).apply { setMargins(dp(18), 0, dp(18), dp(30)) })

            // the library: an even grid
            if (all.size > 1) {
                col.addView(sectionLabel("ALL PROJECTS", "${all.size}"))
                val rest = all.drop(1)
                rest.chunked(2).forEach { pair ->
                    col.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; setPadding(dp(18), 0, dp(18), 0)
                        pair.forEachIndexed { k, p -> addView(projectCard(p, 0), LinearLayout.LayoutParams(0, -2, 1f).apply { if (k == 0) marginEnd = dp(6) else marginStart = dp(6) }) }
                        if (pair.size == 1) addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(6) })
                    })
                }
            }
        }
        screen.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(col) }, FrameLayout.LayoutParams(-1, -1))
    }

    /** About Roll and updates: the installed build, check, download and install. */
    private fun updateSheet() {
        val u = updater
        val col = vcol()
        col.addView(headline("Roll ${u.versionName}", "Build ${u.installed}"))
        // themes: a little preview of each
        col.addView(text("THEME", 11f, C.SUB, true).apply { letterSpacing = 0.16f; setPadding(dp(4), dp(6), 0, dp(10)) })
        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Themes.ALL.forEach { t ->
            val on = t.id == Themes.current.id
            strip.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = ripple()
                addView(ThemeSwatch(context, t, on), LinearLayout.LayoutParams(dp(104), dp(132)))
                addView(context.text(t.name, 13f, if (on) C.AMBER else C.TEXT, true).apply { setPadding(dp(2), dp(7), 0, 0); maxLines = 1 })
                addView(context.text(t.blurb, 11f, C.FAINT).apply { setPadding(dp(2), dp(1), 0, 0); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
                setOnClickListener { if (!on) {
                    Themes.save(this@RollActivity, t); closeSheet(); updateSheetOpen = false
                    project?.let { store.save(it); getSharedPreferences("roll", MODE_PRIVATE).edit().putString("reopen", it.id).apply() }
                    recreate()
                } }
            }, LinearLayout.LayoutParams(dp(104), -2).apply { marginEnd = dp(12) })
        }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        col.addView(text("UPDATES", 11f, C.SUB, true).apply { letterSpacing = 0.16f; setPadding(dp(4), dp(4), 0, dp(4)) })
        val (title, sub) = when (u.step) {
            Updater.Step.IDLE -> "Check for updates" to "Looks for a newer build on GitHub"
            Updater.Step.CHECKING -> "Checking…" to null
            Updater.Step.LATEST -> u.message to "Tap to check again"
            Updater.Step.AVAILABLE -> "Install build ${u.newBuild}" to (if (u.message.startsWith("Allow")) u.message else "Downloads it and installs over this one · your projects stay")
            Updater.Step.DOWNLOADING -> u.message to null
            Updater.Step.INSTALLING -> u.message to null
            Updater.Step.FAILED -> u.message to "Tap to try again"
        }
        col.addView(action(if (u.step == Updater.Step.AVAILABLE) R.drawable.i_down else R.drawable.i_redo, title, sub, if (u.step == Updater.Step.AVAILABLE) C.AMBER else C.TEXT) {
            when (u.step) {
                Updater.Step.AVAILABLE -> u.install()
                Updater.Step.FAILED -> if (u.newBuild > u.installed) u.install() else u.check()
                Updater.Step.CHECKING, Updater.Step.DOWNLOADING, Updater.Step.INSTALLING -> {}
                else -> u.check()
            }
        })
        if (u.step == Updater.Step.DOWNLOADING) col.addView(View(this).apply { background = pill(C.AMBER, dpf(2f)) },
            LinearLayout.LayoutParams((resources.displayMetrics.widthPixels - dp(40)) * u.progress.coerceIn(0.02f, 1f).let { (it * 1000).toInt() } / 1000, dp(4)).apply { topMargin = dp(4) })
        col.addView(text("Updates come from github.com/davacada/my-launcher", 11.5f, C.FAINT).apply { setPadding(dp(4), dp(14), 0, 0) })
        val again = updateSheetOpen
        sheet(col, !again) { updateSheetOpen = false }
        updateSheetOpen = true
    }

    /** A small section heading with a thin rule and an optional count. */
    private fun sectionLabel(title: String, count: String?): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(22), 0, dp(22), dp(12))
        addView(context.text(title, 11f, C.SUB, true).apply { letterSpacing = 0.18f })
        addView(View(context).apply { setBackgroundColor(Themes.alpha(C.TEXT, 0x1A / 255f)) }, LinearLayout.LayoutParams(0, dp(1), 1f).apply { marginStart = dp(12); marginEnd = if (count != null) dp(10) else 0 })
        if (count != null) addView(context.text(count, 11f, C.FAINT, mono = true))
    }

    /** "2:14 · 4 clips · Vision 500T" */
    private fun meta(p: Project) = listOf(fmt(p.lengthMs), "${p.clips.size} clip${if (p.clips.size == 1) "" else "s"}", lookName(p)).joinToString("  ·  ")
    private fun lookName(p: Project) = Looks.byId(p.grade.look)?.name ?: if (p.grade.look.startsWith("lut:")) p.grade.look.removePrefix("lut:").substringBeforeLast('.') else "No look"

    private fun ago(t: Long): String {
        val m = (System.currentTimeMillis() - t) / 60000
        return when {
            m < 1 -> "just now"; m < 60 -> "$m min ago"; m < 60 * 24 -> "${m / 60} h ago"; m < 60 * 48 -> "yesterday"
            m < 60 * 24 * 7 -> "${m / 1440} days ago"
            else -> SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(t))
        }
    }

    /** The first frame of the edit, with its grade, into [img]. */
    private fun thumb(p: Project, img: ImageView, h: Int) {
        p.clips.firstOrNull()?.let { c -> work { val bm = frameAt(c, c.startMs + 800, h); main.post { if (bm != null) img.setImageBitmap(gradePreview(bm, p.grade)) } } }
    }

    private fun projectCard(p: Project, i: Int): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(18))
        val box = FrameLayout(context).apply { clipToOutline = true; background = pill(C.SURF, dpf(14f)) }
        val img = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        box.addView(img, FrameLayout.LayoutParams(-1, -1))
        box.addView(context.text(fmt(p.lengthMs), 10.5f, 0xFFF4EEE6.toInt(), mono = true).apply { setPadding(dp(6), dp(2), dp(6), dp(2)); background = pill(0x99000000.toInt(), dpf(6f)) },
            FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(8), dp(8)) })
        if (p.aspect != "original") box.addView(context.text(p.aspect, 10f, 0xCCEFE8DF.toInt(), mono = true).apply { setPadding(dp(6), dp(2), dp(6), dp(2)); background = pill(0x66000000, dpf(6f)) },
            FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(8), 0, 0) })
        addView(box, LinearLayout.LayoutParams(-1, dp(124)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), dp(9), 0, 0)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(context.text(p.name, 14f, C.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                addView(context.text(lookName(p) + "  ·  " + ago(p.updated), 11.5f, C.SUB).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(1), 0, 0) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(context).apply { setImageResource(R.drawable.i_more); setColorFilter(C.FAINT); setPadding(dp(4), dp(4), dp(4), dp(4)); background = ripple(); setOnClickListener { projectMenu(p) } },
                LinearLayout.LayoutParams(dp(28), dp(28)))
        })
        background = ripple(); setOnClickListener { open(p) }
        setOnLongClickListener { projectMenu(p); true }
        thumb(p, img, 400)
    }

    // ================================================================ sheets (every menu slides up from the bottom)

    private var sheetView: View? = null
    private var sheetClosed: (() -> Unit)? = null

    private fun sheet(content: View, animate: Boolean = true, onClose: (() -> Unit)? = null) {
        closeSheet()
        val dim = FrameLayout(this).apply { setBackgroundColor(0xA6000000.toInt()); isClickable = true; setOnClickListener { closeSheet() } }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true
            background = android.graphics.drawable.LayerDrawable(arrayOf<android.graphics.drawable.Drawable>(
                android.graphics.drawable.GradientDrawable().apply { setColor(C.SHEET); cornerRadii = floatArrayOf(dpf(28f), dpf(28f), dpf(28f), dpf(28f), 0f, 0f, 0f, 0f) },
                android.graphics.drawable.GradientDrawable().apply { setColor(0); setStroke(dp(1), Themes.alpha(C.TEXT, 0x14 / 255f)); cornerRadii = floatArrayOf(dpf(28f), dpf(28f), dpf(28f), dpf(28f), 0f, 0f, 0f, 0f) }))
            setPadding(dp(20), dp(10), dp(20), insetBottom + dp(22))
            addView(View(context).apply { background = pill(Themes.alpha(C.TEXT, 0x40 / 255f), dpf(2f)) }, LinearLayout.LayoutParams(dp(38), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(16) })
            addView(content)
        }
        card.setOnApplyWindowInsetsListener { v, ins ->
            val ime = ins.getInsets(WindowInsets.Type.ime()).bottom
            v.setPadding(dp(20), dp(10), dp(20), maxOf(insetBottom, ime) + dp(22)); ins
        }
        dim.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))
        sheetView = dim; sheetClosed = onClose
        if (animate) card.translationY = dpf(400f)
        card.animate().translationY(0f).setDuration(230).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        card.requestApplyInsets()
    }

    private fun closeSheet() {
        val v = sheetView ?: return
        sheetView = null
        val c = sheetClosed; sheetClosed = null
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
        root.removeView(v); c?.invoke()
    }

    /** An action row in a sheet: icon, title, a line under it. */
    private fun action(icon: Int, title: String, sub: String? = null, color: Int = C.TEXT, onClick: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(12), dp(4), dp(12)); background = ripple()
        addView(ImageView(context).apply { setImageResource(icon); setColorFilter(color) }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(18) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(context.text(title, 16f, color, true))
            if (sub != null) addView(context.text(sub, 12.5f, C.SUB).apply { setPadding(0, dp(2), 0, 0) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener { onClick() }
    }

    private fun vcol() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun projectMenu(p: Project) {
        val col = vcol()
        col.addView(headline(p.name, "${fmt(p.lengthMs)} · ${p.clips.size} clip${if (p.clips.size == 1) "" else "s"} · ${Looks.byId(p.grade.look)?.name ?: "no look"}"))
        col.addView(action(R.drawable.i_edit, "Rename") { rename(p) { home() } })
        col.addView(action(R.drawable.i_copy, "Duplicate", "A copy of the edit to try something else") {
            closeSheet(); val c = Project.from(p.json().put("id", java.util.UUID.randomUUID().toString()).put("name", p.name + " copy")); store.save(c); home() })
        col.addView(action(R.drawable.i_trash, "Delete", "Your videos stay in the gallery", 0xFFFF6B5E.toInt()) { confirm("Delete “${p.name}”?", "Only the edit is deleted. Your original videos stay where they are.", "Delete") { store.delete(p); home() } })
        sheet(col)
    }

    private fun confirm(title: String, msg: String, yes: String, then: () -> Unit) {
        val col = vcol()
        col.addView(headline(title, msg))
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        r.addView(word("Cancel", false, 15f) { closeSheet() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(24) })
        r.addView(text(yes, 15f, 0xFFFF6B5E.toInt(), true).apply { setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple(); setOnClickListener { closeSheet(); then() } })
        col.addView(r)
        sheet(col)
    }

    private fun rename(p: Project, then: () -> Unit) {
        val col = vcol()
        col.addView(text("NAME", 11.5f, C.SUB, true).apply { letterSpacing = 0.14f })
        val e = EditText(this).apply {
            setText(p.name); setSelection(p.name.length); setTextColor(C.TEXT); textSize = 24f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = null; setPadding(0, dp(6), 0, dp(10)); isSingleLine = true
            backgroundTintList = android.content.res.ColorStateList.valueOf(C.AMBER)
        }
        col.addView(e)
        col.addView(View(this).apply { setBackgroundColor(C.AMBER) }, LinearLayout.LayoutParams(-1, dp(2)))
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, dp(14), 0, 0) }
        r.addView(word("Cancel", false, 15f) { closeSheet() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(24) })
        r.addView(text("Save", 15f, C.AMBER, true).apply { setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple()
            setOnClickListener { p.name = e.text.toString().trim().ifBlank { p.name }; store.save(p); closeSheet(); then() } })
        col.addView(r)
        sheet(col)
        e.requestFocus()
        main.postDelayed({ (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(e, 0) }, 250)
    }

    /** Speed: a big number and a rail of speeds; changes as you tap. */
    private fun speedMenu(i: Int) {
        val p = project ?: return
        snapshot()
        val speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f)
        val col = vcol()
        col.addView(text("SPEED", 11.5f, C.SUB, true).apply { letterSpacing = 0.14f })
        val big = text("", 54f, C.AMBER, true, mono = true).apply { setPadding(0, dp(2), 0, dp(4)) }
        val note = text("", 12.5f, C.SUB)
        col.addView(big); col.addView(note)
        val rail = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(18), 0, dp(6)) }
        fun draw() {
            val c = p.clips[i]
            big.text = (if (c.speed == c.speed.toInt().toFloat()) c.speed.toInt().toString() else c.speed.toString()) + "×"
            note.text = "Clip ${i + 1} lasts ${fmt(c.lengthMs, true)}" + if (c.speed < 1f) " · slow motion" else if (c.speed > 1f) " · faster" else ""
            rail.removeAllViews()
            speeds.forEach { sp ->
                val on = sp == c.speed
                rail.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(8), dp(4), dp(8), dp(4)); background = ripple()
                    addView(context.text(if (sp == sp.toInt().toFloat()) sp.toInt().toString() else sp.toString().removePrefix("0"), 16f, if (on) C.AMBER else C.TEXT, on, mono = true))
                    addView(View(context).apply { background = pill(if (on) C.AMBER else 0, dpf(2f)) }, LinearLayout.LayoutParams(dp(18), dp(3)).apply { topMargin = dp(6) })
                    setOnClickListener { p.clips[i].speed = sp; p.clips[i].ramp = null; store.save(p); reloadPlayer(keepTime = true); refresh(); draw() }
                })
            }
        }
        draw()
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(rail) })
        sheet(col)
    }

    private fun volumeMenu(i: Int) {
        val p = project ?: return
        snapshot()
        val col = vcol()
        col.addView(headline("Clip ${i + 1} volume", "Drag, or double-tap the slider for 100%"))
        col.addView(LrSlider(this, "Volume", p.clips[i].volume, 0f, 2f, null, { "${(it * 100).toInt()}%" }) { v -> p.clips[i].volume = v; clipParams() })
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, 0) }
        r.addView(action(R.drawable.i_mute, "Mute this clip") { p.clips[i].volume = 0f; clipParams(); closeSheet() }, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(action(if (p.mute) R.drawable.i_volume else R.drawable.i_mute, if (p.mute) "Sound on for all" else "Mute the whole edit") { p.mute = !p.mute; clipParams(); closeSheet() }, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(r)
        sheet(col) { store.save(p); refresh() }
    }

    private fun soundMenu() {
        val p = project ?: return
        val col = vcol()
        col.addView(headline("Sound", "Tap a clip to set its own volume"))
        col.addView(action(if (p.mute) R.drawable.i_volume else R.drawable.i_mute, if (p.mute) "Turn the sound on" else "Mute the whole edit", if (p.mute) "Exports will have sound again" else "Exports will be silent") {
            snapshot(); p.mute = !p.mute; store.save(p); clipParams(); refresh(); closeSheet() })
        sheet(col)
    }

    private fun clipMenu(i: Int) {
        val p = project ?: return
        timeline?.selected = i; editBottomTools()
        val c = p.clips[i]
        val col = vcol()
        col.addView(headline("Clip ${i + 1}", "${fmt(c.lengthMs, true)} · from ${fmt(c.startMs)} to ${fmt(c.endMs)} of the original"))
        fun move(to: Int) { snapshot(); val x = p.clips.removeAt(i); p.clips.add(to, x); timeline?.selected = to; store.save(p); reloadPlayer(true); refresh(); closeSheet() }
        col.addView(action(R.drawable.i_copy, "Select several", "Tap more clips, then delete, copy, move or change them together") { closeSheet(); startMulti(i) })
        if (i > 0) col.addView(action(R.drawable.i_left, "Move earlier") { move(i - 1) })
        if (i < p.clips.size - 1) col.addView(action(R.drawable.i_right, "Move later") { move(i + 1) })
        col.addView(action(R.drawable.i_aspect, "Frame", "Fit or fill, move, zoom, rotate, flip") { closeSheet(); framePanel(i) })
        if (i < p.clips.size - 1) col.addView(action(R.drawable.i_trans, "Transition", Scene.transition(c.trans).name + " into clip ${i + 2}") { closeSheet(); transitionPanel(i) })
        col.addView(action(R.drawable.i_speed, "Speed", "${c.speed}×") { closeSheet(); speedMenu(i) })
        if (c.still.isEmpty()) col.addView(action(R.drawable.i_reverse, if (c.revOf != null) "Play forwards again" else "Reverse", if (c.revOf != null) "Back to the original clip" else "Plays backwards (without sound)") { closeSheet(); reverseClip(i) })
        col.addView(action(R.drawable.i_freeze, "Freeze frame", "Holds the frame under the playhead for 2 s") { closeSheet(); freezeFrame() })
        col.addView(action(R.drawable.i_volume, "Volume", "${(c.volume * 100).toInt()}%") { closeSheet(); volumeMenu(i) })
        col.addView(action(R.drawable.i_copy, "Duplicate") { closeSheet(); duplicate(i) })
        col.addView(action(R.drawable.i_trash, "Delete", null, 0xFFFF6B5E.toInt()) { closeSheet(); deleteClip(i) })
        sheet(col)
    }

    /** Frame shapes drawn as their own outlines. */
    private fun aspectMenu() {
        val p = project ?: return
        val opts = listOf(Triple("original", "Original", 0f), Triple("9:16", "9:16", 9f / 16f), Triple("4:5", "4:5", 0.8f), Triple("1:1", "1:1", 1f), Triple("4:3", "4:3", 4f / 3f), Triple("16:9", "16:9", 16f / 9f), Triple("21:9", "Cinema", 2.39f))
        val col = vcol()
        col.addView(headline("Frame", "The shape of the finished video"))
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) })
        opts.forEach { (k, l, ratio) ->
            val on = p.aspect == k
            val rr = if (ratio == 0f) p.clips.firstOrNull()?.let { if (it.w > 0 && it.h > 0) it.w.toFloat() / it.h else 16f / 9f } ?: (16f / 9f) else ratio
            val box = 50f
            val w = if (rr >= 1f) box else box * rr; val h = if (rr >= 1f) box / rr else box
            r.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(6), dp(8), dp(6), dp(8)); background = ripple()
                addView(FrameLayout(context).apply { addView(View(context).apply { background = pill(if (on) Themes.alpha(C.AMBER, 0.15f) else 0, dpf(5f), dp(2), if (on) C.AMBER else Themes.alpha(C.TEXT, 0x80 / 255f).toInt()) },
                    FrameLayout.LayoutParams(dp(w.toInt()), dp(h.toInt()), Gravity.CENTER)) }, LinearLayout.LayoutParams(dp(54), dp(54)))
                addView(context.text(l, 12.5f, if (on) C.AMBER else C.TEXT, on).apply { setPadding(0, dp(8), 0, 0) })
                setOnClickListener { snapshot(); p.aspect = k; store.save(p); previewBox.requestLayout(); applyGrade(); updateFrame(); closeSheet() }
            }, LinearLayout.LayoutParams(dp(70), -2))
        }
        col.addView(text("Tap a clip, then Frame, to place it in the shape (fit, fill, move, zoom, rotate).", 12f, C.SUB).apply { setPadding(dp(4), dp(10), dp(4), 0) })
        sheet(col)
    }

    // ================================================================ picking clips

    private var addingTo: Project? = null

    private fun newProject() {
        addingTo = Project(name = "Roll " + SimpleDateFormat("d MMM", Locale.getDefault()).format(Date()))
        pickVideos()
    }

    private fun pickVideos() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"; putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "image/*")); putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try { startActivityForResult(i, 1) } catch (e: Exception) { toast("No file picker found") }
    }

    private fun pickLut() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }
        try { startActivityForResult(i, 2) } catch (e: Exception) { toast("No file picker found") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) { if (requestCode == 1 && project == null) addingTo = null; return }
        if (requestCode == 2) { data.data?.let { importLut(it) }; return }
        if (requestCode == 3) { data.data?.let { addMusic(it) }; return }
        val uris = ArrayList<Uri>()
        data.clipData?.let { cd -> for (k in 0 until cd.itemCount) uris.add(cd.getItemAt(k).uri) } ?: data.data?.let { uris.add(it) }
        importClips(uris)
    }

    /** Reads picked or shared videos and photos and puts them into [addingTo]. */
    private fun importClips(uris: List<Uri>, then: (() -> Unit)? = null) {
        val p = addingTo ?: return
        addingTo = null
        toast("Reading ${uris.size} clip${if (uris.size == 1) "" else "s"}…")
        work {
            val clips = uris.mapNotNull { u ->
                if (contentResolver.getType(u)?.startsWith("image/") == true) {
                    // a photo becomes a still clip (3 s, slow push-in)
                    return@mapNotNull try { Stills.stillClip(this, Stills.decodePhoto(this, u), "photo", 3000) } catch (e: Exception) { null }
                }
                try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
                try {
                    val mr = MediaMetadataRetriever(); mr.setDataSource(this, u)
                    val dur = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    var w = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    var h = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val rot = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    mr.release()
                    if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
                    if (dur <= 0) null else Clip(u.toString(), dur, 0, dur, w = w, h = h)
                } catch (e: Exception) { null }
            }
            main.post {
                if (clips.isEmpty()) { toast("Couldn't read those files"); return@post }
                if (project === p && addingOverlay) { addingOverlay = false; placeOverlays(clips) }
                else if (project === p) { snapshot(); val at = (timeline?.selected ?: -1).let { if (it >= 0) minOf(it + 1, p.clips.size - p.gapCount()) else p.clips.size - p.gapCount() }; p.clips.addAll(at, clips); store.save(p); reloadPlayer(keepTime = true); refresh() }
                else { p.clips.addAll(clips); store.save(p); open(p) }
                then?.invoke()
            }
        }
    }

    private fun importLut(u: Uri) {
        work {
            val name = (contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "look.cube")
                .replace(Regex("[^A-Za-z0-9._ -]"), "_")
            val textLines = try { contentResolver.openInputStream(u)?.bufferedReader()?.readLines() } catch (e: Exception) { null }
            val ok = textLines != null && Looks.parseCube(textLines) != null
            if (ok) File(store.lutDir, name).writeText(textLines!!.joinToString("\n"))
            main.post {
                if (!ok) toast("That isn't a 3D .cube LUT") else { toast("Added $name"); project?.let { p -> snapshot(); p.grade.look = "lut:$name"; p.grade.strength = 1f; applyGrade(); filmPanel(Looks.FILM, lutTab = true) } }
            }
        }
    }

    // ================================================================ editor

    private lateinit var previewBox: FrameLayout
    private lateinit var glView: GlPreview
    private var videoSurface: android.view.Surface? = null
    private var videoRatio = 16f / 9f

    private fun open(p: Project, keepHistory: Boolean = false) {
        project = p; if (!keepHistory) { undo.clear(); redo.clear() }; panelOpen = false
        screen.removeAllViews()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // top bar
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(4), dp(10), dp(4)) }
        top.addView(bare(R.drawable.i_back, null) { onBackPressed() })
        val name = text(p.name, 15f, C.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setOnClickListener { rename(p) { (this as TextView).text = p.name } } }
        top.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(8), dp(6), dp(8)); background = ripple()
            addView(ImageView(context).apply { setImageResource(R.drawable.i_export); setColorFilter(C.AMBER) }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(6) })
            addView(context.text("Export", 14.5f, C.AMBER, true))
            setOnClickListener { openExport() }
        })
        // ⋯ : themes and updates from anywhere
        top.addView(ImageView(this).apply {
            setImageResource(R.drawable.i_more); setColorFilter(C.SUB); setPadding(dp(8), dp(8), dp(8), dp(8)); background = ripple(); contentDescription = "Themes and updates"
            setOnClickListener { player?.pause(); updateSheet() }
        }, LinearLayout.LayoutParams(dp(38), dp(38)))
        col.addView(top)
        // preview
        previewBox = object : FrameLayout(this) {
            override fun onMeasure(w: Int, h: Int) {
                super.onMeasure(w, h)
                val pw = MeasureSpec.getSize(w); val ph = MeasureSpec.getSize(h)
                val ratio = Render.ratio(p)
                var sw = pw; var sh = (pw / ratio).toInt()
                if (sh > ph) { sh = ph; sw = (ph * ratio).toInt() }
                glView.measure(MeasureSpec.makeMeasureSpec(sw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(sh, MeasureSpec.EXACTLY))
            }
        }
        if (!reusing) {
            glView = GlPreview(this, store.lutDir)
            glView.onLayerSurface = { k, sf -> layerSurfaces[k] = sf; ovPlayers[k]?.setVideoSurface(sf); updateFrame() }
            glView.onSurface = { sf ->
                videoSurface = sf
                player?.let { pl -> pl.setVideoSurface(sf); if (!pl.isPlaying) pl.seekTo(pl.currentMediaItemIndex, pl.currentPosition) }
            }
        }
        previewBox.addView(glView, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        lookTag = text("", 10.5f, C.AMBER, true).apply { letterSpacing = 0.12f; setPadding(dp(8), dp(3), dp(8), dp(3)); background = pill(0x73000000, dpf(6f)) }
        previewBox.addView(lookTag, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(12), dp(10), 0, 0) })
        // hold the picture to see it without the look
        previewBox.setOnTouchListener { _, e ->
            if (framingClip != null) { frameTouch(e); return@setOnTouchListener true }
            if (editingText != null) { textTouch(e); return@setOnTouchListener true }
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { main.postDelayed(showOriginal, 250); true }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(showOriginal)
                    if (showingOriginal) { showingOriginal = false; glView.bypass = false; updateLookTag() }
                    else if (player?.isPlaying != true && textAt(e.x, e.y)?.let { textEditor(it); true } == true) {}
                    else togglePlay(); true
                }
                else -> true
            }
        }
        col.addView(previewBox, LinearLayout.LayoutParams(-1, 0, 1f))
        // transport
        val tr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(6), dp(8), dp(2)) }
        timeText = text("", 12f, C.TEXT, true, mono = true).apply { maxLines = 1; isSingleLine = true }
        tr.addView(timeText, LinearLayout.LayoutParams(0, -2, 1f))
        tr.addView(bare(R.drawable.i_undo, null, size = 20) { undoStep() })
        playBtn = ImageView(this).apply { setImageResource(R.drawable.i_play); setColorFilter(C.TEXT); setPadding(dp(10), dp(10), dp(10), dp(10)); background = ripple(); setOnClickListener { togglePlay() } }
        tr.addView(playBtn, LinearLayout.LayoutParams(dp(48), dp(48)))
        tr.addView(bare(R.drawable.i_redo, null, size = 20) { redoStep() })
        tr.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        tr.addView(bare(R.drawable.i_still, null, size = 20) { takeStill() }.apply { contentDescription = "Take a still" })
        tr.addView(bare(R.drawable.i_aspect, null, size = 20) { aspectMenu() })
        col.addView(tr)
        bottom = FrameLayout(this)
        if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            // sideways: the work panel on one side (drag its grip across to move it), the picture in the middle
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val side = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(0xFF070707.toInt()) }
            val left = prefs().getBoolean("panelLeft", false)
            val grip = FrameLayout(this).apply {
                addView(View(context).apply { background = pill(Themes.alpha(C.TEXT, 0x40 / 255f), dpf(2f)) }, FrameLayout.LayoutParams(dp(4), dp(44), Gravity.CENTER))
                contentDescription = "Drag to move the panel to the other side"
                var downX = 0f
                setOnTouchListener { v, e ->
                    when (e.actionMasked) {
                        android.view.MotionEvent.ACTION_DOWN -> { downX = e.rawX; true }
                        android.view.MotionEvent.ACTION_MOVE -> { side.translationX = e.rawX - downX; true }
                        android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                            val w = resources.displayMetrics.widthPixels
                            val toLeft = e.rawX < w / 2f
                            side.animate().translationX(0f).setDuration(120).start()
                            if (toLeft != left && kotlin.math.abs(e.rawX - downX) > dp(60)) { prefs().edit().putBoolean("panelLeft", toLeft).apply(); relayout() }
                            v.performClick(); true
                        }
                        else -> true
                    }
                }
            }
            val sideW = (resources.displayMetrics.widthPixels * 0.42f).toInt()
            if (left) { side.addView(bottom, LinearLayout.LayoutParams(0, -1, 1f)); side.addView(grip, LinearLayout.LayoutParams(dp(18), -1)) }
            else { side.addView(grip, LinearLayout.LayoutParams(dp(18), -1)); side.addView(bottom, LinearLayout.LayoutParams(0, -1, 1f)) }
            if (left) { row.addView(side, LinearLayout.LayoutParams(sideW, -1)); row.addView(col, LinearLayout.LayoutParams(0, -1, 1f)) }
            else { row.addView(col, LinearLayout.LayoutParams(0, -1, 1f)); row.addView(side, LinearLayout.LayoutParams(sideW, -1)) }
            screen.addView(row, FrameLayout.LayoutParams(-1, -1))
        } else {
            col.addView(bottom, LinearLayout.LayoutParams(-1, dp(392)))
            screen.addView(col, FrameLayout.LayoutParams(-1, -1))
        }
        editBottom()
        if (!reusing) setupPlayer()
    }

    private var showingOriginal = false
    private val showOriginal = Runnable { showingOriginal = true; glView.bypass = true; lookTag?.text = "ORIGINAL"; lookTag?.visibility = View.VISIBLE }

    /** The timeline and the tools under the preview. */
    private fun editBottom() {
        val b = bottom ?: return
        b.removeAllViews()
        val p = project ?: return
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tl = timeline ?: Timeline(this).also { timeline = it }
        (tl.parent as? ViewGroup)?.removeView(tl)
        tl.project = p
        tl.onScrub = { t -> seekTimeline(t) }
        tl.onSelect = { i -> tl.selected = i; editBottomTools() }
        tl.onTrimmed = { i -> snapshotBefore?.let { pushUndo(it) }; snapshotBefore = null; store.save(p); reloadPlayer(keepTime = true); refreshTime(); fitTail() }
        tl.onAdd = { addingTo = p; pickVideos() }
        tl.onHold = { i -> clipMenu(i) }
        tl.onJoint = { i -> transitionPanel(i) }
        tl.onText = { id -> p.texts.firstOrNull { it.id == id }?.let { textEditor(it) } }
        tl.onAudio = { id -> p.audio.firstOrNull { it.id == id }?.let { audioTarget = it.track; audioEditor(it) } }
        tl.onTrack = { k -> trackControl(k) }
        tl.onTrackHold = { i -> trackMenu(i) }
        tl.onOverlay = { id -> p.overlays.firstOrNull { it.id == id }?.let { overlayMenu(it) } }
        tl.onClipToTrack = { i, k, at -> clipToTrack(i, k, at) }
        tl.onOverlayToV1 = { id, at -> overlayToV1(id, at) }
        tl.onAdjust = { id -> p.adjusts.firstOrNull { it.id == id }?.let { adjustMenu(it) } }
        tl.onLocked = { lane -> toast("$lane track is locked · tap its lock to change it") }
        tl.onLaneDown = { snapshotBefore = p.json().toString() }
        tl.onLaneMoved = { snapshotBefore?.let { pushUndo(it) }; snapshotBefore = null; store.save(p); reloadOverlays(); updateFrame(); refreshSoundtrack(); fitTail(); applyGrade() }
        // the editing bar on top of the timeline: copy, paste, blade, title, snap
        val sideways = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(C.BAR); setPadding(dp(6), 0, dp(6), 0) }
        fun barBtn(icon: Int, label: String, color: Int = C.TEXT, onClick: () -> Unit) = LinearLayout(this).apply {
            // icons only; the name is shown on a long press
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(dp(13), 0, dp(13), 0); background = ripple()
            contentDescription = label
            addView(ImageView(context).apply { setImageResource(icon); setColorFilter(color) }, LinearLayout.LayoutParams(dp(21), dp(21)))
            setOnClickListener { onClick() }
            setOnLongClickListener { toast(label); true }
        }
        val snapOn = prefs().getBoolean("snap", true); tl.snapOn = snapOn
        bar.addView(barBtn(R.drawable.i_copy, "Copy") { copySelected() }, LinearLayout.LayoutParams(-2, -1))
        bar.addView(barBtn(R.drawable.i_paste, "Paste", if (clipboard != null) C.TEXT else C.FAINT) { pasteAtPlayhead() }, LinearLayout.LayoutParams(-2, -1))
        bar.addView(barBtn(R.drawable.i_split, "Blade") { split() }, LinearLayout.LayoutParams(-2, -1))
        bar.addView(barBtn(R.drawable.i_freeze, "Freeze") { freezeFrame() }, LinearLayout.LayoutParams(-2, -1))
        bar.addView(barBtn(R.drawable.i_marker, "Marker") { toggleMarker() }.apply { setOnLongClickListener { markerMenu(); true } }, LinearLayout.LayoutParams(-2, -1))
        bar.addView(barBtn(R.drawable.i_trans, "Transition") {
            val sel = timeline?.selected ?: -1
            when { sel < 0 -> toast("Tap a clip first"); sel >= p.clips.size - 1 -> toast("The last clip has nothing after it"); else -> transitionPanel(sel) } }, LinearLayout.LayoutParams(-2, -1))
        bar.addView(barBtn(R.drawable.i_text, "Text") { addText() }, LinearLayout.LayoutParams(-2, -1))
        bar.addView(barBtn(R.drawable.i_layer, "Adjustment layer") { addAdjust() }, LinearLayout.LayoutParams(-2, -1))
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(barBtn(R.drawable.i_magnet, "Snap", if (snapOn) C.AMBER else C.FAINT) { prefs().edit().putBoolean("snap", !tl.snapOn).apply(); toast(if (tl.snapOn) "Snap off" else "Snap on"); editBottom() }, LinearLayout.LayoutParams(-2, -1))
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; isFillViewport = true; addView(bar) }, LinearLayout.LayoutParams(-1, dp(38)))
        // sideways the timeline takes all the height there is; upright it has a fixed height
        col.addView(tl, if (sideways) LinearLayout.LayoutParams(-1, 0, 1f) else LinearLayout.LayoutParams(-1, dp(214)))
        toolsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; isFillViewport = true; addView(toolsRow) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (sideways) 6 else 14); if (sideways) bottomMargin = dp(8) })
        b.addView(col, FrameLayout.LayoutParams(-1, -1))
        editBottomTools()
        // remember the edit before a trim starts, so it can be undone
        tl.setOnTouchListener { _, e -> if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) snapshotBefore = p.json().toString(); false }
    }
    private var snapshotBefore: String? = null
    private var toolsRow: LinearLayout? = null

    private fun editBottomTools() {
        val row = toolsRow ?: return
        row.removeAllViews()
        val sel = timeline?.selected ?: -1
        val dim = if (sel >= 0) C.TEXT else C.FAINT
        listOf(
            bare(R.drawable.i_transform, "Transform", if (sel >= 0 || project?.overlays?.any { it.id == timeline?.selectedText } == true) C.TEXT else C.FAINT) { transformMenu() },
            bare(R.drawable.i_music, "Audio") { audioPanel() },
            bare(R.drawable.i_cc, "Captions") { captionsPanel() },
            // with an adjustment layer selected these grade that layer only; otherwise the whole edit
            bare(R.drawable.i_filter, "Film") { selectedAdjust()?.let { a -> editAdjust(a) { filmPanel(Looks.FILM) } } ?: filmPanel(Looks.FILM) },
            bare(R.drawable.i_adjust, "Adjust") { selectedAdjust()?.let { a -> editAdjust(a) { adjustPanel() } } ?: adjustPanel() },
            bare(R.drawable.i_trash, "Delete", if (sel >= 0 || timeline?.selectedText != null) C.TEXT else C.FAINT) { deleteSelected() },
        ).forEach { row.addView(it, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(2); marginEnd = dp(2) }) }
    }

    /** Frame, Speed and Reverse for the selected clip (Frame also for a V2 / V3 clip). */
    private fun transformMenu() {
        val p = project ?: return
        val sel = timeline?.selected ?: -1
        val o = p.overlays.firstOrNull { it.id == timeline?.selectedText }
        if (sel < 0 && o == null) { toast("Tap a clip first"); return }
        val c = o ?: p.clips[sel]
        if (c.still == "gap") { toast("That's empty space: tap a clip"); return }
        val col = vcol()
        col.addView(headline("Transform", if (o != null) "V${o.track + 2} clip" else "Clip ${sel + 1}"))
        col.addView(action(R.drawable.i_aspect, "Frame", "Size, position, rotation, crop to the format") { closeSheet(); if (o != null) framePanelFor(o) else framePanel(sel) })
        col.addView(action(R.drawable.i_key, "Keyframes", if (c.keys.isNotEmpty()) "${c.keys.size} on this clip · zoom, move, turn over time" else "Zoom, move, turn${if (o != null) ", fade" else ""} over time") { closeSheet(); startKeyframes(c) })
        if (o != null) {
            col.addView(action(R.drawable.i_mask, "Mask", if (o.mask != "none") o.mask.replaceFirstChar { it.uppercase() } + if (o.maskInv) " · inverted" else "" else "Show part of it: a rectangle or a circle, soft edges") { closeSheet(); maskPanel(o) })
            col.addView(action(R.drawable.i_layer, "Blend", Clip.BLENDS.firstOrNull { it.first == o.blend }?.second?.let { if (o.blend == "normal") "Screen, multiply, overlay …" else it } ?: "") { closeSheet(); blendPanel(o) })
            col.addView(action(R.drawable.i_drop, "Green screen", if (o.keyOn) "On · tap to adjust" else "Make a green or blue background see-through") { closeSheet(); keyPanel(o) })
        }
        if (o == null) {
            col.addView(action(R.drawable.i_stab, "Stabilise", when (c.stabMode) { "gentle" -> "Gentle"; "strong" -> "Strong"; "locked" -> "Locked"; else -> "Smooth out shaky hands" }) { closeSheet(); stabPanel(sel) })
            col.addView(action(R.drawable.i_speed, "Speed", if (c.ramp != null) "Ramped" else if (c.speed != 1f) "${c.speed}×" else "Slow motion, fast forward") { closeSheet(); speedMenu(sel) })
            col.addView(action(R.drawable.i_ramp, "Speed ramp", if (c.ramp != null) "On · tap to change" else "Montage, Hero, Bullet … or draw your own") { closeSheet(); rampPanel(sel) })
            if (c.still.isEmpty()) col.addView(action(R.drawable.i_reverse, "Reverse", if (c.revOf != null) "Play it forwards again" else "Play it backwards") { closeSheet(); reverseClip(sel) })
        }
        sheet(col)
    }

    // ---------------------------------------------------------------- player

    private fun baseEffects(): List<Effect> = listOf(Presentation.createForAspectRatio(Render.ratio(project!!), Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))

    /** The clips' sound effects, live in the editor. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private val clipFxProc = FxProcessor()

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun setupPlayer() {
        val p = project ?: return
        clipFxProc.fx = p.clipFx
        val rf = object : androidx.media3.exoplayer.DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink? =
                androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(clipFxProc)).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams).build()
        }
        val pl = ExoPlayer.Builder(this, rf).build()
        player = pl
        videoSurface?.let { pl.setVideoSurface(it) }
        glView.setGrade(p.grade); glView.setRatios(videoRatio, Render.ratio(p)); glView.hideVideo = p.vHide
        pl.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { clipParams(); updateFrame() }
            // the button follows what you asked for (play / pause), not short stalls while the next clip loads
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                playBtn?.setImageResource(if (playWhenReady) R.drawable.i_pause else R.drawable.i_play)
                if (!playWhenReady) stopOthers()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) { main.removeCallbacks(ticker); main.post(ticker) }
                bed?.let { b -> if (isPlaying) { b.seekTo(timelineTime()); b.play() } else b.pause() }
                if (!isPlaying) { for (o in ovPlayers) o?.pause() }
            }
            override fun onPlayerError(error: PlaybackException) {
                // a hiccup in the phone's decoder (e.g. when the picture's surface changes): quietly reload and carry on
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastRecover > 4000) {
                    lastRecover = now
                    val i = pl.currentMediaItemIndex; val pos = pl.currentPosition
                    pl.prepare(); pl.seekTo(i, pos)
                } else toast("Playback: ${error.errorCodeName}")
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) { videoRatio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height; project?.let { glView.setRatios(videoRatio, Render.ratio(it)) } }
            }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) { pl.pause(); pl.seekTo(0, 0) } }
        })
        loadItems(); pl.prepare(); refreshDissolves(); refreshSoundtrack(); reloadOverlays()
        updateLookTag(); refreshTime(); updateFrame()
        if (p.clips.isEmpty()) toast("Add a clip with +")
    }

    private fun loadItems() {
        val p = project ?: return; val pl = player ?: return
        pl.setMediaItems(p.clips.map { c ->
            MediaItem.Builder().setUri(Uri.parse(c.uri)).setMediaId(c.id).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.startMs).setEndPositionMs(c.endMs).build()).build()
        })
        clipParams()
    }

    /** Speed and volume follow the clip that's playing. */
    private fun clipParams() {
        val p = project ?: return; val pl = player ?: return
        val c = p.clips.getOrNull(pl.currentMediaItemIndex) ?: return
        pl.playbackParameters = PlaybackParameters(c.speedAtSrc(pl.currentPosition))
        pl.volume = if (!p.clipSound()) 0f else c.volume
        refreshSoundtrack()
    }

    private fun reloadPlayer(keepTime: Boolean) {
        val t = timeline?.time() ?: 0L
        loadItems(); player?.prepare(); refreshDissolves(); refreshSoundtrack(); reloadOverlays()
        if (keepTime) seekTimeline(t.coerceAtMost(maxOf(0, (project?.lengthMs ?: 0) - 1)))
        timeline?.invalidate(); refreshTime()
    }

    private fun releasePlayer() {
        bed?.release(); bed = null; bedKey = ""
        for (k in 0..1) { ovPlayers[k]?.release(); ovPlayers[k] = null; ovKeys[k] = "" }
        main.removeCallbacks(ticker); player?.release(); player = null; timeline?.release(); timeline = null
        if (::glView.isInitialized) glView.release(); videoSurface = null
    }

    private fun seekTimeline(t: Long) {
        val p = project ?: return; val pl = player ?: return
        if (p.clips.isEmpty()) return
        val (i, off) = p.at(t)
        pl.seekTo(i, p.clips[i].srcAt(off))
        if (p.clips[i].ramp != null) pl.playbackParameters = PlaybackParameters(p.clips[i].speedAtSrc(p.clips[i].srcAt(off)))
        timeline?.setTime(t); refreshTime(); updateFrame(i, off)
        bed?.seekTo(t)
    }

    private fun timelineTime(): Long {
        val p = project ?: return 0; val pl = player ?: return 0
        val i = pl.currentMediaItemIndex.coerceIn(0, maxOf(0, p.clips.size - 1))
        if (p.clips.isEmpty()) return 0
        return p.startOf(i) + p.clips[i].localAt(pl.currentPosition)
    }

    private val ticker = object : Runnable {
        override fun run() {
            val pl = player ?: return
            if (!pl.isPlaying) return
            timeline?.setTime(timelineTime()); refreshTime(); updateFrame()
            // crossfades: dip the clips' sound around each cut (the export blends them properly)
            project?.let { p -> if (p.xfadeMs > 0 && p.clipSound()) p.clips.getOrNull(pl.currentMediaItemIndex)?.let { c ->
                val local = c.localAt(pl.currentPosition); val half = p.xfadeMs / 2f; val i = pl.currentMediaItemIndex
                var g = 1f
                if (i > 0 && local < half) g = minOf(g, 0.5f + 0.5f * local / half)
                if (i < p.clips.size - 1 && c.lengthMs - local < half) g = minOf(g, 0.5f + 0.5f * (c.lengthMs - local) / half)
                pl.volume = c.volume * g } }
            // a speed ramp: follow it step by step
            project?.clips?.getOrNull(pl.currentMediaItemIndex)?.takeIf { it.ramp != null }?.let { c ->
                val sp = c.speedAtSrc(pl.currentPosition); if (kotlin.math.abs(pl.playbackParameters.speed - sp) > 0.01f) pl.playbackParameters = PlaybackParameters(sp) }
            bed?.let { b -> val t = timelineTime(); if (b.isPlaying && kotlin.math.abs(b.currentPosition - t) > 150) b.seekTo(t) }
            main.postDelayed(this, 16)
        }
    }

    private fun togglePlay() {
        val pl = player ?: return
        // playWhenReady, not isPlaying: while a clip is loading isPlaying is false, and a tap used to "play" instead of stopping
        if (pl.playWhenReady) { pl.pause(); stopOthers() }
        else { if (project?.clips?.isEmpty() != false) return; if (pl.playbackState == Player.STATE_ENDED) pl.seekTo(0, 0); pl.play() }
    }

    /** Music, voiceovers and V2 / V3 stop with the edit. */
    private fun stopOthers() {
        main.removeCallbacks(ticker)
        bed?.pause()
        for (o in ovPlayers) o?.pause()
        timeline?.setTime(timelineTime()); refreshTime(); updateFrame()
    }

    private fun refreshTime() {
        val p = project ?: return
        timeText?.text = android.text.SpannableStringBuilder(fmt(timeline?.time() ?: 0, true)).apply {
            val s = length; append("  /  ${fmt(p.lengthMs, true)}")
            setSpan(android.text.style.ForegroundColorSpan(C.FAINT), s, length, 0)
        }
    }

    private fun refresh() { timeline?.invalidate(); editBottomTools(); refreshTime(); previewBox.requestLayout(); updateFrame(); fitTail() }

    private var tailBusy = false
    /** Keeps black filler at the end of V1 as long as anything (V2 / V3, sound, titles) runs past the last clip, so the edit plays (and exports) to their end. */
    private fun fitTail() {
        val p = project ?: return
        if (tailBusy || p.clips.isEmpty()) return
        val gaps = p.gapCount()
        val real = p.clips.size - gaps
        if (real == 0) return
        val v1 = p.clips.take(real).sumOf { it.lengthMs }
        val cur = p.clips.takeLast(gaps).sumOf { it.lengthMs }
        // the edit runs to whatever ends last: V2 / V3, music and voiceovers, titles
        val end = maxOf(p.overlays.maxOfOrNull { it.endAt } ?: 0L, p.audio.maxOfOrNull { it.endMs } ?: 0L, p.texts.maxOfOrNull { it.endMs } ?: 0L)
        val need = maxOf(0L, end - v1)
        if (need < 60 && gaps == 0) return
        if (need >= 60 && kotlin.math.abs(need - cur) < 40) return
        tailBusy = true
        work {
            val parts = ArrayList<Clip>()
            try { var left = need; while (left >= 60) { val l = minOf(left, Stills.STILL_MS); parts.add(Stills.gapClip(this, l)); left -= l } } catch (e: Exception) {}
            main.post {
                tailBusy = false
                if (project !== p) return@post
                repeat(p.gapCount()) { p.clips.removeAt(p.clips.size - 1) }
                p.clips.addAll(parts)
                timeline?.selected?.let { if (it >= p.clips.size) timeline?.selected = -1 }
                store.save(p); reloadPlayer(keepTime = true); timeline?.invalidate(); refreshTime()
            }
        }
    }

    // ---------------------------------------------------------------- framing and transitions on the viewer

    /** Dissolves: the last frame of each clip that dissolves into the next, for the viewer. */
    private var dissolves: Map<String, Bitmap> = emptyMap()
    private var dissolveKey = ""
    private fun refreshDissolves() {
        val p = project ?: return
        val key = p.clips.joinToString("|") { "${it.uri}@${it.endMs}:${it.trans}" }
        if (key == dissolveKey) return
        dissolveKey = key
        val list = p.clips.map { Clip.from(it.json()) }
        work { val m = Render.dissolveFrames(this, list); main.post { if (dissolveKey == key) { dissolves = m; updateFrame() } } }
    }

    /** Tells the viewer how the clip under the playhead sits in the frame right now. */
    private fun updateFrame(index: Int = -1, localMs: Long = -1) {
        val p = project ?: return
        if (!::glView.isInitialized || p.clips.isEmpty()) return
        val pl = player
        val i = if (index >= 0) index else (pl?.currentMediaItemIndex ?: 0).coerceIn(0, p.clips.size - 1)
        val local = if (localMs >= 0) localMs else p.clips[i].localAt(pl?.currentPosition ?: 0L)
        val f = Scene.frame(p.clips, i, local, Render.ratio(p))
        glView.prevBitmap = f.prev?.let { dissolves[it.id] }
        glView.frame = f
        drawTexts(p.startOf(i) + local)
        syncOverlays(p.startOf(i) + local)
        if (p.adjusts.isNotEmpty() || p.baseGrade != null) { val g = p.gradeAt(p.startOf(i) + local); glView.setGrade(g); glView.fx = g.fx() }
    }

    // ---------------------------------------------------------------- titles on the viewer

    private var textBufs = arrayOfNulls<Bitmap>(2); private var textBuf = 0
    private var textKey = ""
    /** Draws the titles showing at [t] for the viewer (only when they'd look different). */
    private fun drawTexts(t: Long) {
        val p = project ?: return
        val w = glView.width; val h = glView.height
        if (w <= 0 || h <= 0) return
        if (p.texts.isEmpty() || p.tHide) { if (textKey != "") { textKey = ""; glView.textBitmap = null }; return }
        val key = TextDraw.key(p.texts, t, w, h) + (editingText?.id ?: "")
        if (key == textKey) return
        textKey = key
        textBuf = 1 - textBuf
        val b = textBufs[textBuf]?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { textBufs[textBuf] = it }
        b.eraseColor(Color.TRANSPARENT)
        val c = android.graphics.Canvas(b)
        TextDraw.draw(this, c, p.texts, t, w, h)
        // the title being edited gets a dashed box
        editingText?.let { it2 -> if (t in it2.startMs until it2.endMs) c.drawRect(TextDraw.bounds(this, it2, w, h), android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeWidth = dpf(1.5f); color = C.AMBER; pathEffect = android.graphics.DashPathEffect(floatArrayOf(dpf(6f), dpf(4f)), 0f) }) }
        glView.textBitmap = b
    }

    private fun textAt(x: Float, y: Float): TextItem? {
        val p = project ?: return null
        val gx = x - glView.left; val gy = y - glView.top
        val t = timeline?.time() ?: 0L
        return TextDraw.active(p.texts, t).lastOrNull { TextDraw.bounds(this, it, glView.width, glView.height).contains(gx, gy) }
    }

    // ---------------------------------------------------------------- grade

    /** The grade shows on the viewer straight away (drawn by GlPreview), paused or playing. */
    private fun applyGrade() {
        val p = project ?: return
        if (::glView.isInitialized) { val g = p.gradeAt(timeline?.time() ?: 0L); glView.setGrade(g); glView.setRatios(videoRatio, Render.ratio(p)); glView.fx = g.fx(); glView.hideVideo = p.vHide }
        updateLookTag()
    }

    private fun updateLookTag() {
        val g = project?.grade ?: return
        val name = Looks.byId(g.look)?.name ?: if (g.look.startsWith("lut:")) g.look.removePrefix("lut:").removeSuffix(".cube") else ""
        lookTag?.text = name.uppercase(); lookTag?.visibility = if (name.isEmpty()) View.GONE else View.VISIBLE
    }

    // ---------------------------------------------------------------- undo

    private fun snapshot() { pushUndo(project!!.json().toString()) }
    private fun pushUndo(s: String) { undo.add(s); if (undo.size > 40) undo.removeAt(0); redo.clear() }

    private fun restore(s: String) {
        val p = project ?: return
        val q = Project.from(JSONObject(s))
        p.copyFrom(q)
        timeline?.selected = -1
        store.save(p); reloadPlayer(keepTime = true); applyGrade(); refresh()
    }
    private fun undoStep() { val p = project ?: return; if (undo.isEmpty()) return; redo.add(p.json().toString()); restore(undo.removeAt(undo.size - 1)) }
    private fun redoStep() { val p = project ?: return; if (redo.isEmpty()) return; undo.add(p.json().toString()); restore(redo.removeAt(redo.size - 1)) }

    // ---------------------------------------------------------------- clip tools

    /** Cuts the clip under the playhead in two. */
    private fun split() {
        val p = project ?: return
        if (p.clips.isEmpty()) return
        val t = timeline?.time() ?: 0L
        // blade: a selected title or sound is cut at the playhead
        val selId = timeline?.selectedText
        p.texts.firstOrNull { it.id == selId }?.let { x ->
            if (t - x.startMs < 200 || x.endMs - t < 200) { toast("Put the playhead inside the title"); return }
            snapshot(); val b = TextItem.from(x.json().put("id", java.util.UUID.randomUUID().toString())); b.startMs = t; x.endMs = t
            p.texts.add(b); store.save(p); timeline?.invalidate(); updateFrame(); toast("Title cut in two"); return
        }
        p.audio.firstOrNull { it.id == selId }?.let { x ->
            if (t - x.startMs < 200 || x.endMs - t < 200) { toast("Put the playhead inside the sound"); return }
            snapshot(); val b = AudioItem.from(x.json().put("id", java.util.UUID.randomUUID().toString()))
            val cut = t - x.startMs
            b.startMs = t; b.inMs = x.inMs + cut; b.lengthMs = x.lengthMs - cut; b.fadeIn = 0; x.lengthMs = cut; x.fadeOut = 0
            p.audio.add(b); store.save(p); timeline?.invalidate(); refreshSoundtrack(); toast("Sound cut in two"); return
        }
        p.adjusts.firstOrNull { it.id == selId }?.let { x ->
            // an adjustment layer: two layers, each with its own copy of the grade to change separately
            if (t - x.at < 200 || x.endAt - t < 200) { toast("Put the playhead inside the adjustment layer"); return }
            snapshot()
            val b = Project.Adjust.from(x.json().put("id", java.util.UUID.randomUUID().toString()))
            b.at = t; b.lengthMs = x.endAt - t; x.lengthMs = t - x.at
            p.adjusts.add(b); timeline?.selectedText = b.id
            store.save(p); timeline?.invalidate(); applyGrade(); toast("Cut in two · tap a part twice to grade it on its own"); return
        }
        p.overlays.firstOrNull { it.id == selId }?.let { o ->
            // a V2 / V3 clip
            if (t - o.at < 200 || o.endAt - t < 200) { toast("Put the playhead inside the clip"); return }
            snapshot()
            val cut = o.startMs + ((t - o.at) * o.speed).toLong()
            val b = Clip.from(o.json().put("id", java.util.UUID.randomUUID().toString())); b.startMs = cut; b.at = t; o.endMs = cut
            p.overlays.add(b); timeline?.selectedText = b.id
            store.save(p); reloadOverlays(); timeline?.invalidate(); updateFrame(); return
        }
        // the selected V1 clip (or, with nothing selected, the one under the playhead)
        val selClip = timeline?.selected ?: -1
        val (i, off) = if (selClip in p.clips.indices) {
            val st = p.startOf(selClip)
            if (t <= st || t >= st + p.clips[selClip].lengthMs) { toast("Put the playhead inside the selected clip"); return }
            selClip to (t - st)
        } else p.at(t)
        val c = p.clips[i]
        if (c.still == "gap") { toast("Nothing to cut there"); return }
        val cut = c.startMs + c.srcAt(off)
        if (cut - c.startMs < 200 || c.endMs - cut < 200) { toast("Too close to the edge of the clip"); return }
        snapshot()
        val b = c.copy()
        // a ramp and keyframes carry on into both halves
        b.ramp = c.subRamp(cut - c.startMs, c.endMs - c.startMs); val ra = c.subRamp(0, cut - c.startMs)
        b.keys.clear(); c.keys.forEach { k -> if (k.t >= off) b.keys.add(Key(k.t - off, k.scale, k.ox, k.oy, k.rot, k.op)) }
        if (c.keys.isNotEmpty()) { val mid = c.poseAt(off); if (b.keys.none { it.t == 0L }) b.keys.add(0, Key(0, mid.scale, mid.ox, mid.oy, mid.rot, mid.op)); c.keys.removeAll { it.t > off }; c.keys.add(Key(off, mid.scale, mid.ox, mid.oy, mid.rot, mid.op)) }
        b.startMs = cut; c.endMs = cut; c.trans = "none"; c.ramp = ra
        p.clips.add(i + 1, b)
        timeline?.selected = i + 1
        store.save(p); reloadPlayer(keepTime = true); refresh()
    }

    private fun duplicate(i: Int) {
        val p = project ?: return
        snapshot(); p.clips.add(i + 1, p.clips[i].copy()); timeline?.selected = i + 1
        store.save(p); reloadPlayer(keepTime = true); refresh()
    }

    private fun deleteClip(i: Int) {
        val p = project ?: return
        snapshot(); p.clips.removeAt(i); timeline?.selected = -1
        store.save(p); reloadPlayer(keepTime = true); refresh()
    }

    // ================================================================ clip panels: frame, transition

    /** A panel for one clip's settings: Cancel puts everything back, Done keeps it (one undo step). */
    private var clipPanelBefore: String? = null
    private fun openClipPanel(view: View) {
        val b = bottom ?: return
        if (clipPanelBefore == null) clipPanelBefore = project!!.json().toString()
        panelOpen = true
        b.removeAllViews(); b.addView(view, FrameLayout.LayoutParams(-1, -1))
    }
    private fun closeClipPanel(keep: Boolean) {
        val p = project ?: return
        val before = clipPanelBefore; clipPanelBefore = null
        framingClip = null
        if (before != null) {
            if (!keep) p.copyFrom(Project.from(JSONObject(before)))
            else if (before != p.json().toString()) pushUndo(before)
        }
        store.save(p); panelOpen = false
        reloadPlayer(keepTime = true); editBottom(); updateFrame()
    }
    private fun clipFooter(note: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
        addView(context.word("Cancel", false, 14f) { closeClipPanel(false) })
        addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        addView(context.text(note, 11.5f, C.FAINT))
        addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        addView(context.text("Done", 14f, C.AMBER, true).apply { setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple(); setOnClickListener { closeClipPanel(true) } })
    }

    /** Which clip is being framed (drag and pinch on the picture move and zoom it), or -1. */
    private var framingClip: Clip? = null

    /** Frame: fill or fit the shape, background, position, zoom, rotation, flip, Ken Burns. */
    private fun framePanel(i: Int) { project?.clips?.getOrNull(i)?.let { framePanelFor(it) } }

    private fun framePanelFor(c: Clip) {
        val p = project ?: return
        val i = p.clips.indexOf(c)
        val isOverlay = i < 0
        framingClip = c
        // show this clip on the viewer
        if (isOverlay) { val t = timeline?.time() ?: 0L; if (t < c.at || t >= c.endAt) seekTimeline(c.at + minOf(400L, c.lengthMs / 2)) }
        else if ((player?.currentMediaItemIndex ?: -1) != i) seekTimeline(p.startOf(i) + minOf(400L, c.lengthMs / 2))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), dp(6)) }
        fun again() { val keep = clipPanelBefore; framePanelFor(c); clipPanelBefore = keep }
        // keyframes: the sliders show (and change) the framing at the playhead
        val local = localOf(c)
        if (c.keys.isNotEmpty()) { val k = c.poseAt(local); c.scale = k.scale; c.ox = k.ox; c.oy = k.oy; c.rot = k.rot; c.opacity = k.op }
        fun changed() { if (c.keys.isNotEmpty()) { c.setKey(localOf(c)); timeline?.invalidate() }; updateFrame() }
        s.addView(keyRow(c) { again() })
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row1.addView(word("Fill", !c.fit, 14f) { c.fit = false; changed(); again() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) })
        row1.addView(word("Fit", c.fit, 14f) { c.fit = true; changed(); again() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(22) })
        row1.addView(text("Background", 12f, C.SUB), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
        listOf("blur" to "Blur", "black" to "Black", "white" to "White").forEach { (k, l) ->
            row1.addView(word(l, c.bg == k, 14f) { c.bg = k; changed(); again() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
        }
        s.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row1) })
        s.addView(LrSlider(this, "Zoom", c.scale, 0.3f, 3f, null, { "%.2f×".format(it) }) { c.scale = it; changed() }.also { it.value = c.scale })
        s.addView(LrSlider(this, "Left · right", c.ox, -1f, 1f, null, { "%+d".format((it * 100).toInt()) }) { c.ox = it; changed() })
        s.addView(LrSlider(this, "Down · up", c.oy, -1f, 1f, null, { "%+d".format((it * 100).toInt()) }) { c.oy = it; changed() })
        s.addView(LrSlider(this, "Rotate", c.rot, -180f, 180f, null, { "%+.0f°".format(it) }) { c.rot = it; changed() })
        if (isOverlay) s.addView(LrSlider(this, "Opacity", c.opacity, 0f, 1f, null, { "${(it * 100).toInt()}%" }) { c.opacity = it; changed() })
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, 0) }
        row2.addView(bare(R.drawable.i_rotate, "90°", size = 20) { c.rot = ((c.rot + 90f + 180f) % 360f) - 180f; changed(); again() })
        row2.addView(bare(R.drawable.i_flip, "Flip", if (c.flip) C.AMBER else C.TEXT, 20) { c.flip = !c.flip; changed(); again() })
        row2.addView(bare(R.drawable.i_zoom, "Ken Burns", if (c.kenBurns) C.AMBER else C.TEXT, 20) { c.kenBurns = !c.kenBurns; changed(); again() })
        row2.addView(bare(R.drawable.i_undo, "Reset", size = 20) { c.fit = false; c.bg = "blur"; c.scale = 1f; c.ox = 0f; c.oy = 0f; c.rot = 0f; c.flip = false; c.kenBurns = false; changed(); again() })
        if (isOverlay) {
            // quick picture-in-picture corners
            listOf("↖" to (-0.3f to 0.3f), "↗" to (0.3f to 0.3f), "↙" to (-0.3f to -0.3f), "↘" to (0.3f to -0.3f)).forEach { (l, xy) ->
                row2.addView(text(l, 20f, C.TEXT, true).apply { setPadding(dp(12), dp(8), dp(12), dp(8)); background = ripple(); setOnClickListener { c.fit = true; c.scale = 0.42f; c.ox = xy.first; c.oy = xy.second; c.rot = 0f; changed(); again() } })
            }
        } else row2.addView(bare(R.drawable.i_copy, "To all", size = 20) { p.clips.forEach { o -> if (o !== c) o.framingFrom(c) }; toast("Same framing on every clip"); changed() })
        s.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row2) })
        s.addView(text("Drag the picture to move it, pinch to zoom.", 11.5f, C.FAINT).apply { setPadding(dp(4), dp(6), 0, 0) })
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(clipFooter(if (isOverlay) "V${c.track + 2}" else "Clip ${i + 1}"), LinearLayout.LayoutParams(-1, dp(46)))
        openClipPanel(col)
        updateFrame()
    }

    /** Where the playhead is inside clip [c] (edit time from its start). */
    private fun localOf(c: Clip): Long {
        val p = project ?: return 0; val t = timeline?.time() ?: 0L
        val i = p.clips.indexOf(c)
        return (if (i >= 0) t - p.startOf(i) else t - c.at).coerceIn(0, c.lengthMs)
    }

    /** ◆ add / remove a keyframe at the playhead, ‹ › jump between them. */
    private fun keyRow(c: Clip, again: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(6))
        val p = project!!
        val i = p.clips.indexOf(c); val start = if (i >= 0) p.startOf(i) else c.at
        val here = c.keyNear(localOf(c))
        fun jump(k: Key?) { if (k == null) return; seekTimeline(start + k.t); again() }
        addView(context.text("◆", 18f, if (here != null) C.AMBER else C.SUB, true).apply { setPadding(dp(2), dp(4), dp(8), dp(4)) })
        addView(context.word(if (here != null) "Remove keyframe" else if (c.keys.isEmpty()) "Add keyframe" else "Keyframe here", here != null, 14f) {
            snapshot()
            if (here != null) c.keys.remove(here) else c.setKey(localOf(c))
            store.save(p); timeline?.invalidate(); updateFrame(); again()
        })
        addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        if (c.keys.isNotEmpty()) {
            val now = localOf(c)
            addView(bare(R.drawable.i_left, null, size = 20) { jump(c.keys.lastOrNull { it.t < now - 60 }) })
            addView(context.text("${c.keys.size}", 13f, C.SUB, mono = true).apply { setPadding(dp(4), 0, dp(4), 0) })
            addView(bare(R.drawable.i_right, null, size = 20) { jump(c.keys.firstOrNull { it.t > now + 60 }) })
            addView(context.word("Clear", false, 13f) { snapshot(); c.keys.clear(); store.save(p); timeline?.invalidate(); updateFrame(); again() }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        }
    }

    /** Keyframes: the first one goes at the playhead (inside the clip), then the frame panel does the rest. */
    private fun startKeyframes(c: Clip) {
        val p = project ?: return
        val i = p.clips.indexOf(c); val start = if (i >= 0) p.startOf(i) else c.at
        val t = timeline?.time() ?: 0L
        if (t < start || t > start + c.lengthMs) seekTimeline(start + 40)
        if (c.keys.isEmpty()) {
            snapshot(); c.setKey(localOf(c)); store.save(p); timeline?.invalidate()
            toast("First keyframe set. Move the playhead, then change the framing: Roll adds the next one")
        }
        framePanelFor(c)
    }

    // ---------------------------------------------------------------- markers

    /** A marker at the playhead (or takes away the one that's there). */
    private fun toggleMarker() {
        val p = project ?: return
        val t = timeline?.time() ?: 0L
        val tol = 150L
        val here = p.markers.firstOrNull { !it.beat && kotlin.math.abs(it.t - t) < tol }
        snapshot()
        if (here != null) { p.markers.remove(here); toast("Marker removed") } else { p.markers.add(Marker(t)); toast("Marker at ${fmt(t, true)} · hold the flag for more") }
        store.save(p); timeline?.invalidate()
    }

    private fun markerMenu() {
        val p = project ?: return
        val t = timeline?.time() ?: 0L
        val mine = p.markers.filter { !it.beat }.sortedBy { it.t }; val beats = p.markers.count { it.beat }
        val col = vcol()
        col.addView(headline("Markers", "${mine.size} of yours · $beats beats"))
        col.addView(action(R.drawable.i_marker, "Marker here", "Or tap the flag") { closeSheet(); toggleMarker() })
        mine.lastOrNull { it.t < t - 100 }?.let { m -> col.addView(action(R.drawable.i_left, "Previous marker", fmt(m.t, true)) { closeSheet(); seekTimeline(m.t) }) }
        mine.firstOrNull { it.t > t + 100 }?.let { m -> col.addView(action(R.drawable.i_right, "Next marker", fmt(m.t, true)) { closeSheet(); seekTimeline(m.t) }) }
        if (mine.isNotEmpty()) col.addView(action(R.drawable.i_trash, "Clear your markers", null, 0xFFFF6B5E.toInt()) { closeSheet(); snapshot(); p.markers.removeAll { !it.beat }; store.save(p); timeline?.invalidate() })
        if (beats > 0) col.addView(action(R.drawable.i_trash, "Clear the beats", null, 0xFFFF6B5E.toInt()) { closeSheet(); snapshot(); p.markers.removeAll { it.beat }; store.save(p); timeline?.invalidate() })
        if (p.audio.none { it.kind == "music" }) col.addView(text("Add music and tap it → Find the beats, to get beat markers.", 12f, C.SUB).apply { setPadding(dp(4), dp(10), 0, 0) })
        sheet(col)
    }

    // ---------------------------------------------------------------- several clips at once

    private fun startMulti(first: Int) {
        val tl = timeline ?: return
        tl.multi = mutableSetOf(first); tl.selected = -1
        tl.onMulti = { multiPanel() }
        tl.invalidate(); multiPanel()
    }

    private fun endMulti() { timeline?.let { it.multi = null; it.onMulti = null; it.invalidate() }; panelOpen = false; editBottom() }

    private fun multiPanel() {
        val p = project ?: return
        val m = timeline?.multi ?: return
        val sel = m.filter { it in p.clips.indices }.sorted()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text("${sel.size} CLIP${if (sel.size == 1) "" else "S"} SELECTED · TAP CLIPS TO ADD OR REMOVE", 11f, C.SUB, true).apply { letterSpacing = 0.1f; setPadding(dp(18), dp(2), dp(18), dp(8)) })
        fun done(keepSel: List<Int>? = null) { store.save(p); reloadPlayer(keepTime = true); refresh(); timeline?.multi = keepSel?.toMutableSet() ?: mutableSetOf(); timeline?.invalidate(); multiPanel() }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), 0) }
        fun btn(icon: Int, label: String, color: Int = C.TEXT, f: () -> Unit) = row.addView(bare(icon, label, color, 20) { if (sel.isEmpty()) toast("Tap clips to select them") else f() })
        btn(R.drawable.i_trash, "Delete", 0xFFFF6B5E.toInt()) { snapshot(); sel.sortedDescending().forEach { p.clips.removeAt(it) }; done() }
        btn(R.drawable.i_copy, "Duplicate") { snapshot(); val copies = sel.map { p.clips[it].copy() }; val at = sel.last() + 1; p.clips.addAll(at, copies); done((at until at + copies.size).toList()) }
        btn(R.drawable.i_left, "Earlier") {
            if (sel.first() == 0) { toast("Already at the start"); return@btn }
            snapshot(); val block = sel.map { p.clips[it] }; sel.sortedDescending().forEach { p.clips.removeAt(it) }
            val at = (sel.first() - 1).coerceAtLeast(0); p.clips.addAll(at, block); done((at until at + block.size).toList()) }
        btn(R.drawable.i_right, "Later") {
            if (sel.last() >= p.clips.size - 1) { toast("Already at the end"); return@btn }
            snapshot(); val block = sel.map { p.clips[it] }; sel.sortedDescending().forEach { p.clips.removeAt(it) }
            val at = (sel.first() + 1).coerceAtMost(p.clips.size); p.clips.addAll(at, block); done((at until at + block.size).toList()) }
        btn(R.drawable.i_volume, if (sel.all { p.clips[it].volume == 0f }) "Unmute" else "Mute") { snapshot(); val mute = !sel.all { p.clips[it].volume == 0f }; sel.forEach { p.clips[it].volume = if (mute) 0f else 1f }; done(sel) }
        btn(R.drawable.i_trans, "Dissolve") { snapshot(); sel.forEach { if (it < p.clips.size - 1) { p.clips[it].trans = "dissolve"; p.clips[it].transMs = 500 } }; refreshDissolves(); done(sel) }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })
        val sp = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), dp(10), dp(18), 0) }
        sp.addView(text("Speed", 13.5f, C.SUB), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) })
        listOf(0.5f, 1f, 1.5f, 2f).forEach { v -> sp.addView(word("${if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()}×", sel.isNotEmpty() && sel.all { p.clips[it].speed == v && p.clips[it].ramp == null }, 14f) {
            if (sel.isEmpty()) return@word; snapshot(); sel.forEach { p.clips[it].speed = v; p.clips[it].ramp = null }; done(sel) }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(16) }) }
        col.addView(sp)
        col.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
            addView(context.word("All", false, 14f) { timeline?.multi = p.clips.indices.filter { p.clips[it].still != "gap" }.toMutableSet(); timeline?.invalidate(); multiPanel() })
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(context.text("Done", 14f, C.AMBER, true).apply { setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple(); setOnClickListener { endMulti() } })
        }, LinearLayout.LayoutParams(-1, dp(46)))
        val b = bottom ?: return
        panelOpen = true; b.removeAllViews(); b.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    /** A small panel for a V2 / V3 clip: [build] adds the controls; changes show straight away. */
    private fun overlayPanel(o: Clip, title: String, build: (LinearLayout, () -> Unit, () -> Unit) -> Unit) {
        val p = project ?: return
        if ((timeline?.time() ?: 0L) !in o.at until o.endAt) seekTimeline(o.at + minOf(400L, o.lengthMs / 2))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(title.uppercase() + " · V${o.track + 2}", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(18), dp(2), 0, dp(6)) })
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), dp(6)) }
        lateinit var again: () -> Unit
        again = { val keep = clipPanelBefore; overlayPanel(o, title, build); clipPanelBefore = keep }
        build(s, { reloadOverlaysQuiet(); updateFrame() }, again)
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(clipFooter("V${o.track + 2}"), LinearLayout.LayoutParams(-1, dp(46)))
        openClipPanel(col); updateFrame()
        store.save(p)
    }
    private fun reloadOverlaysQuiet() { syncOverlays(timeline?.time() ?: 0L) }

    private fun maskPanel(o: Clip) = overlayPanel(o, "Mask") { s, changed, again ->
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(6)) }
        listOf("none" to "None", "rect" to "Rectangle", "circle" to "Circle").forEach { (k, l) -> r.addView(word(l, o.mask == k, 14f) { o.mask = k; changed(); again() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(16) }) }
        r.addView(word("Invert", o.maskInv, 14f) { o.maskInv = !o.maskInv; changed(); again() })
        s.addView(r)
        if (o.mask != "none") {
            s.addView(LrSlider(this, "Width", o.maskW, 0.05f, 1.2f, null, { "${(it * 100).toInt()}%" }) { o.maskW = it; changed() })
            s.addView(LrSlider(this, "Height", o.maskH, 0.05f, 1.2f, null, { "${(it * 100).toInt()}%" }) { o.maskH = it; changed() })
            s.addView(LrSlider(this, "Soft edge", o.feather, 0f, 0.5f, null, { "${(it * 200).toInt()}%" }) { o.feather = it; changed() })
        }
    }

    private fun blendPanel(o: Clip) = overlayPanel(o, "Blend") { s, changed, again ->
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Clip.BLENDS.forEach { (k, l) -> r.addView(word(l, o.blend == k, 14f) { o.blend = k; changed(); again() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(16) }) }
        s.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) })
        s.addView(LrSlider(this, "Opacity", o.opacity, 0f, 1f, null, { "${(it * 100).toInt()}%" }) { o.opacity = it; changed() })
        s.addView(text("Screen and Add brighten (light leaks, fire, sparks on black). Multiply darkens (textures, paper). Overlay adds contrast.", 11.5f, C.FAINT).apply { setPadding(dp(4), dp(6), 0, 0) })
    }

    private fun keyPanel(o: Clip) = overlayPanel(o, "Green screen") { s, changed, again ->
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(6)) }
        r.addView(word(if (o.keyOn) "On" else "Off", o.keyOn, 14f) { o.keyOn = !o.keyOn; changed(); again() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(20) })
        listOf(0xFF00FF00.toInt() to "Green", 0xFF0047FF.toInt() to "Blue").forEach { (col, l) ->
            r.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(6), dp(10), dp(6)); background = ripple()
                addView(View(context).apply { background = pill(col, dpf(8f), if (o.keyColor == col) dp(2) else 0, C.TEXT) }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(6) })
                addView(context.text(l, 14f, if (o.keyColor == col) C.AMBER else C.TEXT))
                setOnClickListener { o.keyColor = col; o.keyOn = true; changed(); again() }
            })
        }
        s.addView(r)
        if (o.keyOn) {
            s.addView(LrSlider(this, "Strength", o.keySim, 0f, 0.8f, null, { "${(it * 125).toInt()}" }) { o.keySim = it; changed() })
            s.addView(LrSlider(this, "Soft edge", o.keySmooth, 0f, 0.5f, null, { "${(it * 200).toInt()}" }) { o.keySmooth = it; changed() })
            s.addView(text("Raise Strength until the background is gone; soften the edge if hair looks cut out.", 11.5f, C.FAINT).apply { setPadding(dp(4), dp(6), 0, 0) })
        }
    }

    /** Stabilise clip [i]: measured once, then Gentle / Strong / Locked. */
    private fun stabPanel(i: Int) {
        val p = project ?: return
        val c = p.clips.getOrNull(i) ?: return
        if (c.still.isNotEmpty()) { toast("Photos don't shake"); return }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun again() { val keep = clipPanelBefore; stabPanel(i); clipPanelBefore = keep }
        col.addView(text("STABILISE · CLIP ${i + 1}", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(18), dp(2), 0, dp(6)) })
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), dp(6)) }
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val status = text(if (c.stab != null) "Shake measured · the picture is zoomed ${((c.stabZoom - 1) * 100).toInt()}% to hide the edges" else "Pick a strength: Roll measures the shake once (a few seconds)", 12f, C.SUB).apply { setPadding(dp(4), dp(10), 0, 0) }
        listOf("off" to "Off", "gentle" to "Gentle", "strong" to "Strong", "locked" to "Locked").forEach { (k, l) ->
            r.addView(word(l, c.stabMode == k, 15f) {
                snapshot()
                if (k == "off" || c.stab != null) { c.stabMode = k; store.save(p); updateFrame(); again(); return@word }
                status.text = "Measuring the shake… 0%"
                work {
                    val res = Stab.analyse(this, c) { pc -> main.post { status.text = "Measuring the shake… $pc%" } }
                    main.post {
                        if (res == null) { status.text = "Couldn't read this clip's frames"; return@post }
                        c.stab = res.first; c.stabStep = res.second; c.stabMode = k; store.save(p); updateFrame(); again()
                        toast("Stabilised: play it to see")
                    }
                }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(18) })
        }
        s.addView(r); s.addView(status)
        s.addView(text("Gentle keeps the camera's moves and takes out the jitter. Strong smooths more. Locked holds the frame still, like a tripod.", 11.5f, C.FAINT).apply { setPadding(dp(4), dp(8), 0, 0) })
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(clipFooter("Clip ${i + 1}"), LinearLayout.LayoutParams(-1, dp(46)))
        openClipPanel(col)
    }

    /** Speed ramp: ready-made curves, or drag your own (6 points, 0.1× … 10×). */
    private fun rampPanel(i: Int) {
        val p = project ?: return
        val c = p.clips.getOrNull(i) ?: return
        timeline?.selected = i
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun again() { val keep = clipPanelBefore; rampPanel(i); clipPanelBefore = keep }
        fun apply() { store.save(p); reloadPlayer(keepTime = true); refresh(); again() }
        col.addView(text("SPEED RAMP · CLIP ${i + 1}", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(18), dp(2), 0, dp(6)) })
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(14), 0, dp(14), dp(4)) }
        chips.addView(word("Steady", c.ramp == null, 14f) { snapshot(); c.ramp = null; apply() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) })
        Clip.RAMPS.forEach { (name, r) ->
            chips.addView(word(name, c.ramp?.contentEquals(r) == true, 14f) { snapshot(); c.ramp = r.copyOf(); c.speed = 1f; apply(); main.postDelayed({ seekTimeline(p.startOf(i)); player?.play() }, 400) },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) })
        }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(4), dp(18), 0) }
        val r = c.ramp ?: floatArrayOf(1f, 1f, 1f, 1f, 1f, 1f)
        s.addView(RampView(this, r) { if (c.ramp == null) { snapshot(); c.ramp = r; c.speed = 1f }; apply() })
        s.addView(text("Clip ${i + 1} lasts ${fmt(c.lengthMs, true)} · drag a point up to speed up, down to slow down", 11.5f, C.FAINT).apply { setPadding(dp(4), dp(4), 0, 0) })
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(clipFooter("Clip ${i + 1}"), LinearLayout.LayoutParams(-1, dp(46)))
        openClipPanel(col)
    }

    private var touchX = 0f; private var touchY = 0f; private var touchDist = 0f; private var touchScale = 1f
    private fun frameTouch(e: android.view.MotionEvent) {
        val c = framingClip ?: return
        val w = glView.width.coerceAtLeast(1); val h = glView.height.coerceAtLeast(1)
        fun dist() = if (e.pointerCount >= 2) Math.hypot((e.getX(0) - e.getX(1)).toDouble(), (e.getY(0) - e.getY(1)).toDouble()).toFloat() else 0f
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> { touchX = e.x; touchY = e.y }
            android.view.MotionEvent.ACTION_POINTER_DOWN -> { touchDist = dist(); touchScale = c.scale }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2 && touchDist > 0f) c.scale = (touchScale * dist() / touchDist).coerceIn(0.3f, 3f)
                else if (e.pointerCount == 1) {
                    c.ox = (c.ox + (e.x - touchX) / w).coerceIn(-1f, 1f); c.oy = (c.oy - (e.y - touchY) / h).coerceIn(-1f, 1f)
                    touchX = e.x; touchY = e.y
                }
                if (c.keys.isNotEmpty()) c.setKey(localOf(c))
                updateFrame()
            }
            android.view.MotionEvent.ACTION_POINTER_UP -> { touchDist = 0f; val k = if (e.actionIndex == 0) 1 else 0; touchX = e.getX(k); touchY = e.getY(k) }
            android.view.MotionEvent.ACTION_UP -> { val keep = clipPanelBefore; framePanelFor(c); clipPanelBefore = keep }
        }
    }

    /** Transition from clip [i] into the next one. */
    private fun transitionPanel(i: Int) {
        val p = project ?: return
        val c = p.clips.getOrNull(i) ?: return
        if (i >= p.clips.size - 1) return
        timeline?.selected = i
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun again() { val keep = clipPanelBefore; transitionPanel(i); clipPanelBefore = keep }
        /** Plays the cut with a little run-up so you see it. */
        fun preview() { val at = p.startOf(i + 1); seekTimeline(maxOf(0, at - c.transMs / 2 - 700)); player?.play() }
        col.addView(text("CLIP ${i + 1} → ${i + 2}", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(18), dp(2), 0, dp(8)) })
        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(14), 0, dp(14), 0) }
        Scene.TRANSITIONS.forEach { t ->
            val on = c.trans == t.id
            strip.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = pill(if (on) Themes.alpha(C.AMBER, 0.15f) else C.SURF, dpf(14f), dp(if (on) 2 else 1), if (on) C.AMBER else Themes.alpha(C.TEXT, 0x14 / 255f))
                addView(ImageView(context).apply { setImageResource(transIcon(t.id)); setColorFilter(if (on) C.AMBER else C.TEXT) }, LinearLayout.LayoutParams(dp(26), dp(26)))
                addView(context.text(t.name, 11.5f, if (on) C.AMBER else C.TEXT, true).apply { gravity = Gravity.CENTER; setPadding(dp(4), dp(8), dp(4), 0) })
                setOnClickListener { c.trans = t.id; refreshDissolves(); again(); if (t.id != "none") main.postDelayed({ preview() }, 250) }
            }, LinearLayout.LayoutParams(dp(84), dp(84)).apply { marginEnd = dp(8) })
        }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) }, LinearLayout.LayoutParams(-1, dp(92)))
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(4), dp(18), 0) }
        if (c.trans != "none") {
            s.addView(LrSlider(this, "Length", c.transMs / 1000f, 0.2f, 2f, null, { "%.1f s".format(it) }) { c.transMs = (it * 1000).toLong(); updateFrame() })
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(bare(R.drawable.i_play, "Play it", size = 20) { preview() })
            r.addView(bare(R.drawable.i_copy, "On every cut", size = 20) { p.clips.dropLast(1).forEach { o -> o.trans = c.trans; o.transMs = c.transMs }; refreshDissolves(); toast("${Scene.transition(c.trans).name} on every cut"); timeline?.invalidate() })
            s.addView(r)
        } else s.addView(text("A straight cut. Pick a transition above; it plays straight away.", 12.5f, C.SUB).apply { setPadding(dp(2), dp(8), 0, 0) })
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(clipFooter("Tap ◆ between clips"), LinearLayout.LayoutParams(-1, dp(46)))
        openClipPanel(col)
        timeline?.invalidate()
    }

    private fun transIcon(id: String) = when (id) {
        "none" -> R.drawable.i_split; "dissolve" -> R.drawable.i_trans; "black", "white" -> R.drawable.i_sun
        "zoom" -> R.drawable.i_zoom; "whip", "slide" -> R.drawable.i_right; "spin" -> R.drawable.i_rotate
        "blur" -> R.drawable.i_drop; "burn" -> R.drawable.i_fx; else -> R.drawable.i_film
    }

    // ---------------------------------------------------------------- titles

    private var editingText: TextItem? = null

    /** All titles: add one, or pick one to edit. */
    private fun textsPanel() {
        val p = project ?: return
        player?.pause()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), dp(6)) }
        s.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12))
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22F2A541), pill(0, dpf(16f), dp(1), 0x59F2A541), pill(Color.WHITE, dpf(16f)))
            addView(ImageView(context).apply { setImageResource(R.drawable.i_add); setColorFilter(C.AMBER) }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(12) })
            addView(context.text("Add text at ${fmt(timeline?.time() ?: 0, true)}", 15.5f, C.TEXT, true))
            setOnClickListener { addText() }
        })
        val sorted = p.texts.filter { !it.caption }.sortedBy { it.startMs }
        if (sorted.isEmpty()) s.addView(text("Titles sit on top of the look. Tap one on the picture or on the timeline to change it.", 12.5f, C.SUB).apply { setPadding(dp(4), dp(12), dp(4), 0) })
        sorted.forEach { t ->
            s.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(12), dp(4), dp(12)); background = ripple()
                addView(context.text(t.text.replace('\n', ' '), 15f, C.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(context.text("${fmt(t.startMs, true)} – ${fmt(t.endMs, true)}", 11.5f, C.SUB, mono = true))
                setOnClickListener { seekTimeline(t.startMs + minOf(600, (t.endMs - t.startMs) / 2)); textEditor(t) }
            })
        }
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(context.text("Done", 14f, C.AMBER, true).apply { setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple(); setOnClickListener { panelOpen = false; editBottom() } })
        }, LinearLayout.LayoutParams(-1, dp(46)))
        val b = bottom ?: return
        panelOpen = true; b.removeAllViews(); b.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    private fun addText() {
        val p = project ?: return
        val t0 = (timeline?.time() ?: 0L).coerceAtMost(maxOf(0, p.lengthMs - 500))
        val last = p.texts.lastOrNull { !it.caption }
        val it = TextItem("Your text", t0, minOf(maxOf(p.lengthMs, t0 + 500), t0 + 3000)).apply { last?.let { l -> copyStyleFrom(l); y = 0.5f } }
        clipPanelBefore = p.json().toString()
        it.track = freeTextTrack(it.startMs, it.endMs)   // an empty channel above the footage
        p.texts.add(it)
        timeline?.invalidate()
        textEditor(it, fresh = true)
    }

    /** The lowest text channel with nothing on it between [a] and [b] (a new one if they're all busy). */
    private fun freeTextTrack(a: Long, b: Long, except: TextItem? = null): Int {
        val p = project ?: return 0
        return (0..p.textCount()).first { k -> p.texts.none { it !== except && it.track == k && it.startMs < b && it.endMs > a } }
    }

    private var textTab = "style"

    /** Everything about one title: words, font, style, colour, size, motion and timing. */
    private fun textEditor(t: TextItem, fresh: Boolean = false) {
        val p = project ?: return
        player?.pause()
        editingText = t; timeline?.selectedText = t.id
        val now = timeline?.time() ?: 0L
        if (now !in t.startMs until t.endMs) seekTimeline(t.startMs + minOf(500, (t.endMs - t.startMs) / 2))
        fun again() { val keep = clipPanelBefore; textEditor(t); clipPanelBefore = keep }
        fun changed() { textKey = ""; updateFrame(); timeline?.invalidate() }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val edit = EditText(this).apply {
            setText(t.text); setSelection(t.text.length); setTextColor(C.TEXT); textSize = 17f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = pill(C.SURF, dpf(12f)); setPadding(dp(14), dp(10), dp(14), dp(10)); maxLines = 3
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) { t.text = e?.toString() ?: ""; changed() }
            })
        }
        col.addView(edit, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), 0, dp(16), dp(6)) })
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(14), 0, dp(14), 0) }
        listOf("style" to "Style", "font" to "Font", "color" to "Colour", "motion" to "Motion", "time" to "Timing").forEach { (k, l) ->
            tabs.addView(word(l, textTab == k, 13f) { textTab = k; again() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) })
        }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs) })
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(2), dp(16), dp(4)) }
        fun chips(opts: List<Pair<String, String>>, sel: String, pick: (String) -> Unit): View {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            opts.forEach { (k, l) -> r.addView(word(l, sel == k, 14f) { pick(k); changed(); again() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) }) }
            return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) }
        }
        fun dots(sel: Int, pick: (Int) -> Unit): View {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            TextDraw.COLORS.forEach { col0 ->
                val on = (sel or 0xFF000000.toInt()) == col0
                r.addView(FrameLayout(this).apply {
                    setPadding(dp(5), dp(5), dp(5), dp(5)); background = ripple()
                    addView(View(context).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(col0); setStroke(dp(if (on) 3 else 1), if (on) C.AMBER else Themes.alpha(C.TEXT, 0x40 / 255f)) } },
                        FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
                    setOnClickListener { pick(col0); changed(); again() }
                }, LinearLayout.LayoutParams(dp(40), dp(40)))
            }
            return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) }
        }
        when (textTab) {
            "style" -> {
                s.addView(chips(TextDraw.STYLES, t.style) { t.style = it })
                s.addView(LrSlider(this, "Size", t.size, 0.025f, 0.2f, null, { "${(it * 1000).toInt()}" }) { t.size = it; changed() })
                s.addView(LrSlider(this, "Rotate", t.rot, -45f, 45f, null, { "%+.0f°".format(it) }) { t.rot = it; changed() })
                s.addView(chips(listOf("top" to "Top", "middle" to "Middle", "bottom" to "Bottom", "left" to "Align left", "center" to "Centre", "right" to "Align right"), "") { k ->
                    when (k) { "top" -> t.y = 0.16f; "middle" -> t.y = 0.5f; "bottom" -> t.y = 0.82f; else -> t.align = k } })
                s.addView(text("Drag the words on the picture to move them, pinch to resize.", 11.5f, C.FAINT).apply { setPadding(dp(4), dp(4), 0, 0) })
            }
            "font" -> {
                // two rows: everyday fonts, and cinematic ones (trailers, credits, period, sci-fi, script pages)
                val cine = TextDraw.FONTS.indexOfFirst { it.id == "cinzel" }
                for ((title, list) in listOf("FONTS" to TextDraw.FONTS.filterIndexed { i, f -> i < cine || f.file == null }, "CINEMATIC" to TextDraw.FONTS.filterIndexed { i, f -> i >= cine && f.file != null })) {
                s.addView(text(title, 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(4), dp(8), 0, dp(6)) })
                val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                list.forEach { f ->
                    val on = t.font == f.id
                    r.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                        background = pill(if (on) Themes.alpha(C.AMBER, 0.15f) else C.SURF, dpf(12f), dp(if (on) 2 else 1), if (on) C.AMBER else Themes.alpha(C.TEXT, 0x14 / 255f))
                        addView(TextView(context).apply { text = if (f.caps) "AA" else "Aa"; textSize = 24f; setTextColor(if (on) C.AMBER else C.TEXT); typeface = TextDraw.face(context, f.id); gravity = Gravity.CENTER })
                        addView(context.text(f.name, 10.5f, C.SUB).apply { gravity = Gravity.CENTER })
                        setOnClickListener { t.font = f.id; changed(); again() }
                    }, LinearLayout.LayoutParams(dp(78), dp(78)).apply { marginEnd = dp(8) })
                }
                s.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) })
                }
            }
            "color" -> {
                s.addView(text("TEXT", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(4), dp(4), 0, 0) })
                s.addView(dots(t.color) { t.color = it })
                if (t.style == "box" || t.style == "pill") {
                    s.addView(text("BOX", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(4), dp(8), 0, 0) })
                    s.addView(dots(t.boxColor) { c -> t.boxColor = (c and 0x00FFFFFF) or (t.boxColor and 0xFF000000.toInt()).let { a -> if (a == 0) 0xCC000000.toInt() else a } })
                    s.addView(LrSlider(this, "Box opacity", (t.boxColor ushr 24) / 255f, 0f, 1f, null, { "${(it * 100).toInt()}%" }) { v -> t.boxColor = (t.boxColor and 0x00FFFFFF) or ((v * 255).toInt() shl 24); changed() })
                }
            }
            "motion" -> {
                s.addView(text("IN", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(4), dp(4), 0, 0) })
                s.addView(chips(TextDraw.ANIMS, t.animIn) { t.animIn = it; seekTimeline(t.startMs); player?.play() })
                s.addView(text("OUT", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(4), dp(8), 0, 0) })
                s.addView(chips(TextDraw.ANIMS.filter { it.first != "type" }, t.animOut) { t.animOut = it; seekTimeline(maxOf(t.startMs, t.endMs - 900)); player?.play() })
            }
            else -> {
                s.addView(text("${fmt(t.startMs, true)} – ${fmt(t.endMs, true)}  ·  %.1f s".format((t.endMs - t.startMs) / 1000f), 15f, C.TEXT, true, mono = true).apply { setPadding(dp(4), dp(6), 0, dp(6)) })
                val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                r.addView(bare(R.drawable.i_left, "Starts here", size = 20) { val n = timeline?.time() ?: 0L; if (n < t.endMs - 200) { t.startMs = n; changed(); again() } else toast("That's after it ends") })
                r.addView(bare(R.drawable.i_right, "Ends here", size = 20) { val n = timeline?.time() ?: 0L; if (n > t.startMs + 200) { t.endMs = n; changed(); again() } else toast("That's before it starts") })
                r.addView(bare(R.drawable.i_film, "Whole edit", size = 20) { t.startMs = 0; t.endMs = p.lengthMs; changed(); again() })
                s.addView(r)
                s.addView(LrSlider(this, "Length", (t.endMs - t.startMs) / 1000f, 0.5f, maxOf(1f, minOf(30f, p.lengthMs / 1000f)), null, { "%.1f s".format(it) }) { v -> t.endMs = t.startMs + (v * 1000).toLong(); changed() })
                s.addView(text("Or drag its purple bar along the timeline.", 11.5f, C.FAINT).apply { setPadding(dp(4), dp(4), 0, 0) })
            }
        }
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
            addView(context.word("Cancel", false, 14f) { editingText = null; timeline?.selectedText = null; closeClipPanel(false) })
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(bare(R.drawable.i_copy, null, size = 18) { val c2 = TextItem.from(t.json().put("id", java.util.UUID.randomUUID().toString())).apply { y = (t.y + 0.1f).coerceAtMost(0.9f) }; c2.track = freeTextTrack(c2.startMs, c2.endMs); p.texts.add(c2); textEditor(c2) })
            addView(bare(R.drawable.i_trash, null, 0xFFFF6B5E.toInt(), 18) { p.texts.remove(t); editingText = null; timeline?.selectedText = null; closeClipPanel(true) })
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(context.text("Done", 14f, C.AMBER, true).apply { setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple(); setOnClickListener {
                if (t.text.isBlank()) p.texts.remove(t)
                editingText = null; closeClipPanel(true) } })
        }, LinearLayout.LayoutParams(-1, dp(46)))
        openClipPanel(col)
        changed()
        if (fresh) main.postDelayed({ edit.requestFocus(); edit.selectAll(); (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(edit, 0) }, 200)
    }

    private var tDist = 0f; private var tSize = 0f
    private fun textTouch(e: android.view.MotionEvent) {
        val t = editingText ?: return
        val w = glView.width.coerceAtLeast(1); val h = glView.height.coerceAtLeast(1)
        fun dist() = if (e.pointerCount >= 2) Math.hypot((e.getX(0) - e.getX(1)).toDouble(), (e.getY(0) - e.getY(1)).toDouble()).toFloat() else 0f
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                // tapping a different title switches to it
                val other = textAt(e.x, e.y)
                if (other != null && other !== t) { val keep = clipPanelBefore; textEditor(other); clipPanelBefore = keep; return }
                touchX = e.x; touchY = e.y
            }
            android.view.MotionEvent.ACTION_POINTER_DOWN -> { tDist = dist(); tSize = t.size }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2 && tDist > 0f) t.size = (tSize * dist() / tDist).coerceIn(0.02f, 0.25f)
                else if (e.pointerCount == 1) {
                    t.x = (t.x + (e.x - touchX) / w).coerceIn(0.05f, 0.95f); t.y = (t.y + (e.y - touchY) / h).coerceIn(0.05f, 0.95f)
                    touchX = e.x; touchY = e.y
                }
                textKey = ""; updateFrame()
            }
            android.view.MotionEvent.ACTION_POINTER_UP -> { tDist = 0f; val k = if (e.actionIndex == 0) 1 else 0; touchX = e.getX(k); touchY = e.getY(k) }
        }
    }

    // ---------------------------------------------------------------- V2 / V3 (clips over V1)

    private val ovPlayers = arrayOfNulls<ExoPlayer>(2)
    private val ovLists = arrayOf(emptyList<Clip>(), emptyList<Clip>())
    private val ovKeys = arrayOf("", "")
    private val layerSurfaces = arrayOfNulls<android.view.Surface>(2)
    private var addingOverlay = false

    /** (Re)loads the players for V2 and V3 when their clips change. */
    private fun reloadOverlays() {
        val p = project ?: return
        for (k in 0..1) {
            val list = p.overlays.filter { it.track == k }.sortedBy { it.at }
            val key = list.joinToString("|") { "${it.uri}@${it.startMs}-${it.endMs}" }
            if (key == ovKeys[k]) { ovLists[k] = list; continue }
            ovKeys[k] = key; ovLists[k] = list
            if (list.isEmpty()) { ovPlayers[k]?.release(); ovPlayers[k] = null; continue }
            val pl = ovPlayers[k] ?: ExoPlayer.Builder(this).build().also { ovPlayers[k] = it; layerSurfaces[k]?.let { s -> it.setVideoSurface(s) } }
            pl.setMediaItems(list.map { c ->
                MediaItem.Builder().setUri(c.uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.startMs).setEndPositionMs(c.endMs).build()).build()
            })
            pl.prepare()
        }
        updateFrame()
    }

    /** Keeps V2 / V3 on the same moment as the edit, and tells the viewer how they sit. */
    private fun syncOverlays(t: Long) {
        val p = project ?: return
        val playing = player?.isPlaying == true && player?.playWhenReady == true
        val out = arrayOfNulls<FloatArray>(2)
        for (k in 0..1) {
            val pl = ovPlayers[k]
            val o = p.overlayAt(k, t)
            if (o == null || pl == null) { pl?.let { if (it.playWhenReady) it.pause() }; continue }
            val idx = ovLists[k].indexOfFirst { it.id == o.id }
            if (idx < 0) continue
            val target = ((t - o.at) * o.speed).toLong()
            if (pl.currentMediaItemIndex != idx || kotlin.math.abs(pl.currentPosition - target) > (if (playing) 180 else 40)) pl.seekTo(idx, target)
            if (pl.playbackParameters.speed != o.speed) pl.playbackParameters = PlaybackParameters(o.speed)
            pl.volume = if (p.clipSound()) o.volume else 0f
            if (playing && !pl.playWhenReady) pl.play() else if (!playing && pl.playWhenReady) pl.pause()
            if (p.vTracks.getOrNull(k)?.hide == true) continue
            val kb = if (o.kenBurns) 1f + 0.14f * ((t - o.at).toFloat() / o.lengthMs.coerceAtLeast(1)).coerceIn(0f, 1f) else 1f
            val ps = o.poseAt(t - o.at)
            out[k] = floatArrayOf(o.aspect, if (o.fit) 1f else 0f, ps.scale * kb, (ps.rot * Math.PI / 180).toFloat(), ps.ox, ps.oy, if (o.flip) 1f else 0f, ps.op) + o.layerExtra()
        }
        glView.layers = out
    }

    /** A V1 clip dragged up to V2 / V3 ([i] -1: an overlay was dragged above the top track, which only needs the track made). */
    private fun clipToTrack(i: Int, k: Int, at: Long) {
        val p = project ?: return
        while (p.vTracks.size <= k) p.vTracks.add(Project.Track())
        if (i < 0) { store.save(p); reloadOverlays(); timeline?.invalidate(); return }
        val c = p.clips.getOrNull(i) ?: return
        if (p.clips.size - p.gapCount() <= 1) { toast("V1 needs at least one clip"); return }
        if (p.overlays.any { it.track == k && it.at < at + c.lengthMs && it.endAt > at }) { toast("V${k + 2} is busy there"); timeline?.invalidate(); return }
        snapshot()
        p.clips.removeAt(i)
        c.at = at; c.track = k; c.trans = "none"
        p.overlays.add(c)
        timeline?.selected = -1; timeline?.selectedText = c.id
        store.save(p); reloadPlayer(keepTime = true); reloadOverlays(); refresh()
    }

    /** A V2 / V3 clip dragged down into V1: it goes in at the cut nearest to where it was. */
    private fun overlayToV1(id: String, at: Long) {
        val p = project ?: return
        val o = p.overlays.firstOrNull { it.id == id } ?: return
        val pre = snapshotBefore; snapshotBefore = null
        if (pre != null) pushUndo(pre) else snapshot()
        p.overlays.remove(o)
        val real = p.clips.size - p.gapCount()
        var best = real; var bestD = Long.MAX_VALUE; var t = 0L
        for (j in 0..real) { val d = kotlin.math.abs(t - at); if (d < bestD) { bestD = d; best = j }; if (j < real) t += p.clips[j].lengthMs }
        p.clips.add(best, o)
        timeline?.selectedText = null; timeline?.selected = best
        store.save(p); reloadPlayer(keepTime = true); reloadOverlays(); refresh()
    }

    /** New clips from "+ video": over V1 at the playhead, on V2 (or V3 if V2 is busy there). */
    private fun placeOverlays(clips: List<Clip>) {
        val p = project ?: return
        snapshot()
        var t = (timeline?.time() ?: 0L).coerceAtMost(maxOf(0, p.lengthMs - 300))
        for (c in clips) {
            val len = c.lengthMs
            c.endMs = c.startMs + (len * c.speed).toLong()
            c.at = t
            val free = (0..1).firstOrNull { k -> (k >= p.vTracks.size || p.vTracks[k].lock != true) && p.overlays.none { it.track == k && it.at < t + len && it.endAt > t } }
            if (free == null) { toast("V2 and V3 are both busy there"); break }
            while (p.vTracks.size <= free) p.vTracks.add(Project.Track())
            c.track = free
            p.overlays.add(c)
            t += len
        }
        store.save(p); reloadOverlays(); timeline?.invalidate(); fitTail()
        clips.lastOrNull()?.let { timeline?.selectedText = it.id }
        toast("On V${(clips.firstOrNull()?.track ?: 0) + 2} at the playhead · tap it again to place it in the frame")
    }

    private fun overlayMenu(o: Clip) {
        val p = project ?: return
        val col = vcol()
        col.addView(headline("V${o.track + 2} clip", "${fmt(o.at, true)} – ${fmt(o.endAt, true)}"))
        col.addView(action(R.drawable.i_aspect, "Frame", "Size, position, opacity · picture in picture") { closeSheet(); framePanelFor(o) })
        col.addView(action(R.drawable.i_volume, "Volume", "${(o.volume * 100).toInt()}%") {
            closeSheet(); snapshot(); o.volume = if (o.volume > 0f) 0f else 1f; store.save(p); toast(if (o.volume > 0f) "Sound on" else "Muted") })
        col.addView(action(R.drawable.i_copy, "Copy", "Then Paste at the playhead") { closeSheet(); timeline?.selectedText = o.id; copySelected() })
        col.addView(action(R.drawable.i_trash, "Delete", "Takes it off V${o.track + 2}") { closeSheet(); snapshot(); p.overlays.remove(o); timeline?.selectedText = null; store.save(p); reloadOverlays(); timeline?.invalidate(); fitTail() })
        sheet(col)
    }

    // ---------------------------------------------------------------- adjustment layers

    /** The adjustment layer whose grade the look / adjust / overlay panels are changing right now. */
    private var editingAdjust: Project.Adjust? = null

    private fun selectedAdjust() = project?.adjusts?.firstOrNull { it.id == timeline?.selectedText }

    private fun endAdjustEdit() {
        val p = project ?: return
        p.baseGrade?.let { p.grade = it }
        p.baseGrade = null; editingAdjust = null
        updateLookTag()
    }

    /** A new adjustment layer at the playhead, over everything below it, then its look. */
    private fun addAdjust() {
        val p = project ?: return
        if (p.clips.isEmpty()) return
        var t = timeline?.time() ?: 0L
        if (t > p.lengthMs - 500) t = 0L
        snapshot()
        val a = Project.Adjust(at = t, lengthMs = minOf(5000L, p.lengthMs - t)).apply { track = p.fxCount() }   // a new channel on top
        p.adjusts.add(a)
        timeline?.selectedText = a.id; timeline?.selected = -1
        store.save(p); refresh()
        toast("Adjustment layer on FX${a.track + 1} · drag its ends to cover more")
        editAdjust(a) { filmPanel(Looks.FILM) }
    }

    /** Opens a grade panel on [a] (the viewer shows it over the project's grade). */
    private fun editAdjust(a: Project.Adjust, panel: () -> Unit) {
        val p = project ?: return
        if (editingAdjust != null && editingAdjust !== a) closePanel(true)
        val t = timeline?.time() ?: 0L
        if (t < a.at || t >= a.endAt) seekTimeline(a.at + minOf(400L, a.lengthMs / 2))
        if (p.baseGrade == null) p.baseGrade = p.grade
        p.grade = a.grade; editingAdjust = a
        panel()
        applyGrade()
    }

    private fun adjustMenu(a: Project.Adjust) {
        val p = project ?: return
        val col = vcol()
        col.addView(headline("Adjustment layer · FX${a.track + 1}", "${fmt(a.at, true)} – ${fmt(a.endAt, true)} · over everything below"))
        col.addView(action(R.drawable.i_filter, "Look", Looks.byId(a.grade.look)?.name ?: "Film looks and your LUTs") { closeSheet(); editAdjust(a) { filmPanel(Looks.FILM) } })
        col.addView(action(R.drawable.i_adjust, "Adjust", "Light, colour, effects") { closeSheet(); editAdjust(a) { adjustPanel() } })
        col.addView(action(R.drawable.i_fx, "Overlay", "Light leaks, dust, film burn …") { closeSheet(); editAdjust(a) { overlayPanel() } })
        col.addView(action(R.drawable.i_copy, "Copy", "Then Paste at the playhead") { closeSheet(); timeline?.selectedText = a.id; copySelected() })
        col.addView(action(R.drawable.i_trash, "Delete", "Takes it off FX${a.track + 1}") { closeSheet(); snapshot(); p.adjusts.remove(a); timeline?.selectedText = null; store.save(p); applyGrade(); refresh() })
        sheet(col)
    }

    // ---------------------------------------------------------------- copy, paste, delete

    /** What Copy took: its kind ("clip", "overlay", "text", "audio") and its data. */
    private var clipboard: Pair<String, JSONObject>? = null

    private fun copySelected() {
        val p = project ?: return
        val id = timeline?.selectedText
        val sel = timeline?.selected ?: -1
        clipboard = when {
            id != null && p.overlays.any { it.id == id } -> "overlay" to p.overlays.first { it.id == id }.json()
            id != null && p.adjusts.any { it.id == id } -> "adjust" to p.adjusts.first { it.id == id }.json()
            id != null && p.texts.any { it.id == id } -> "text" to p.texts.first { it.id == id }.json()
            id != null && p.audio.any { it.id == id } -> "audio" to p.audio.first { it.id == id }.json()
            sel >= 0 -> "clip" to p.clips[sel].json()
            else -> { toast("Tap a clip, title or sound first"); return }
        }
        toast("Copied · move the playhead and tap Paste"); editBottom()
    }

    private fun pasteAtPlayhead() {
        val p = project ?: return
        val (kind, o) = clipboard ?: run { toast("Copy something first"); return }
        val t = timeline?.time() ?: 0L
        val fresh = JSONObject(o.toString()).put("id", java.util.UUID.randomUUID().toString())
        snapshot()
        when (kind) {
            "clip" -> {
                // goes in at the cut nearest the playhead
                val c = Clip.from(fresh)
                val (i, off) = if (p.clips.isEmpty()) 0 to 0L else p.at(t)
                val at = if (p.clips.isEmpty() || off < p.clips[i].lengthMs / 2) i else i + 1
                p.clips.add(at, c); timeline?.selected = at
                store.save(p); reloadPlayer(keepTime = true); refresh(); return
            }
            "overlay" -> { placeOverlays(listOf(Clip.from(fresh))); return }
            "adjust" -> { val x = Project.Adjust.from(fresh); x.at = t.coerceAtMost(maxOf(0, p.lengthMs - 300)); x.lengthMs = minOf(x.lengthMs, p.lengthMs - x.at); x.track = (0..p.fxCount()).first { k -> p.adjusts.none { it.track == k && it.at < x.endAt && it.endAt > x.at } }; p.adjusts.add(x); timeline?.selectedText = x.id; applyGrade() }
            "text" -> { val x = TextItem.from(fresh); val len = x.endMs - x.startMs; x.startMs = t; x.endMs = t + len; x.track = freeTextTrack(x.startMs, x.endMs); p.texts.add(x); timeline?.selectedText = x.id; textKey = "" }
            "audio" -> { val x = AudioItem.from(fresh); x.startMs = t; x.track = freeTrack(t, t + x.lengthMs); p.audio.add(x); timeline?.selectedText = x.id; refreshSoundtrack() }
        }
        store.save(p); timeline?.invalidate(); updateFrame()
    }

    /** Delete: whatever is selected — a V1 clip, a V2 / V3 clip, a title or a sound. */
    private fun deleteSelected() {
        val p = project ?: return
        val id = timeline?.selectedText
        val sel = timeline?.selected ?: -1
        when {
            id != null && p.overlays.any { it.id == id } -> { snapshot(); p.overlays.removeAll { it.id == id }; reloadOverlays(); fitTail() }
            id != null && p.adjusts.any { it.id == id } -> { snapshot(); p.adjusts.removeAll { it.id == id }; applyGrade() }
            id != null && p.texts.any { it.id == id } -> { snapshot(); p.texts.removeAll { it.id == id }; textKey = "" }
            id != null && p.audio.any { it.id == id } -> { snapshot(); p.audio.removeAll { it.id == id }; refreshSoundtrack() }
            sel >= 0 -> { deleteClip(sel); return }
            else -> { toast("Tap a clip, title or sound first"); return }
        }
        timeline?.selectedText = null
        store.save(p); timeline?.invalidate(); updateFrame(); editBottomTools()
    }

    // ---------------------------------------------------------------- track controls

    /** The audio track new sounds go on (0 = A2). */
    private var audioTarget = 0

    /** [audioTarget] if it's free from [a] to [b] (and unlocked), else the first track that is, else a new track. */
    private fun freeTrack(a: Long, b: Long): Int {
        val p = project ?: return 0
        fun free(i: Int) = !p.trackLocked(i) && p.audio.none { it.track == i && it.startMs < b && it.endMs > a }
        if (audioTarget in p.aTracks.indices && free(audioTarget)) return audioTarget
        p.aTracks.indices.firstOrNull { free(it) }?.let { return it }
        p.aTracks.add(Project.Track()); return p.aTracks.size - 1
    }

    /** The buttons beside each track: hide, lock, mute, solo, add. */
    private fun trackControl(k: String) {
        val p = project ?: return
        fun say(m: String) { toast(m) }
        when {
            k == "vH" -> { p.vHide = !p.vHide; say(if (p.vHide) "V1 hidden: the picture is black (also in the export)" else "V1 showing") }
            k == "vL" -> { p.vLock = !p.vLock; say(if (p.vLock) "V1 locked: no trimming or clip changes" else "V1 unlocked") }
            k == "vM" -> { p.vMute = !p.vMute; say(if (p.vMute) "A1 (the clips' sound) muted" else "A1 on") }
            k == "vS" -> { p.vSolo = !p.vSolo; say(if (p.vSolo) "A1 solo" else "Solo off") }
            k == "v+" -> { addingOverlay = true; addingTo = p; pickVideos(); return }
            k.startsWith("o") && k.length >= 3 -> {
                val i = k.substring(1, k.length - 1).toIntOrNull() ?: return
                val tr = p.vTracks.getOrNull(i) ?: return
                when (k.last()) { 'H' -> { tr.hide = !tr.hide; say(if (tr.hide) "V${i + 2} hidden" else "V${i + 2} showing") }; 'L' -> { tr.lock = !tr.lock; say(if (tr.lock) "V${i + 2} locked" else "V${i + 2} unlocked") } }
            }
            k == "tH" -> { p.tHide = !p.tHide; textKey = ""; say(if (p.tHide) "Titles and captions hidden (also in the export)" else "Titles and captions showing") }
            k == "tL" -> { p.tLock = !p.tLock; say(if (p.tLock) "T1 locked" else "T1 unlocked") }
            k == "t+" -> { if (p.tLock) { say("T1 is locked"); return }; addText(); return }
            k == "a+" -> {
                // a new audio track under the others, and something to put on it
                snapshot(); p.aTracks.add(Project.Track()); audioTarget = p.aTracks.size - 1
                store.save(p); timeline?.invalidate()
                val col = vcol()
                col.addView(headline("A${p.aTracks.size + 1} added", "Put something on it at ${fmt(timeline?.time() ?: 0, true)}"))
                col.addView(action(R.drawable.i_music, "Music or a sound file", "From your phone") { closeSheet(); pickAudio() })
                col.addView(action(R.drawable.i_mic, "Record a voiceover", "Plays the edit while you speak") { closeSheet(); recordVoice() })
                sheet(col); return
            }
            k.startsWith("a") -> {
                val i = k.substring(1, k.length - 1).toIntOrNull() ?: return
                val t = p.aTracks.getOrNull(i) ?: return
                val n = "A${i + 2}"
                when (k.last()) {
                    'M' -> { t.mute = !t.mute; say(if (t.mute) "$n muted" else "$n on") }
                    'S' -> { t.solo = !t.solo; say(if (t.solo) "$n solo" else "Solo off") }
                    'L' -> { t.lock = !t.lock; say(if (t.lock) "$n locked" else "$n unlocked") }
                }
                audioTarget = i
            }
        }
        store.save(p); clipParams(); updateFrame(); refreshSoundtrack(); timeline?.invalidate()
        glView.hideVideo = p.vHide
    }

    /** Held an audio track's name: put new sounds there, or delete the track. */
    private fun trackMenu(i: Int) {
        val p = project ?: return
        val n = "A${i + 2}"; val count = p.audio.count { it.track == i }
        val col = vcol()
        col.addView(headline(n, if (count == 0) "Empty" else "$count sound${if (count == 1) "" else "s"}"))
        col.addView(action(R.drawable.i_music, "New sounds go here", "Music and voiceovers you add go on $n") { audioTarget = i; closeSheet(); toast("New sounds go on $n") })
        if (p.aTracks.size > 1) col.addView(action(R.drawable.i_trash, "Delete $n", if (count == 0) "The track goes" else "With its $count sound${if (count == 1) "" else "s"}") {
            snapshot()
            p.audio.removeAll { it.track == i }
            p.audio.forEach { if (it.track > i) it.track-- }
            p.aTracks.removeAt(i); audioTarget = 0
            store.save(p); closeSheet(); refreshSoundtrack(); timeline?.invalidate()
        })
        sheet(col)
    }

    // ---------------------------------------------------------------- music and voiceovers

    /** Plays the mixed music + voiceovers alongside the clips. */
    private var bed: ExoPlayer? = null
    private var bedKey = ""
    private fun refreshSoundtrack() {
        val p = project ?: return
        fitTail()
        val key = Audio.key(p) + p.mute
        if (key == bedKey) return
        bedKey = key
        if (p.audio.isEmpty() || p.mute) { bed?.release(); bed = null; return }
        val copy = Project.from(p.json())
        work {
            val f = try { Audio.mix(this, copy) } catch (e: Throwable) { null }
            main.post {
                if (bedKey != key || project == null) return@post
                if (f == null) { bed?.release(); bed = null; return@post }
                val b = bed ?: ExoPlayer.Builder(this).build().also { bed = it }
                b.setMediaItem(MediaItem.fromUri(Uri.fromFile(f))); b.prepare()
                b.seekTo(timelineTime())
                if (player?.isPlaying == true && player?.playWhenReady == true) b.play()
            }
        }
    }

    private fun audioPanel() {
        val p = project ?: return
        player?.pause()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), dp(6)) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun big(icon: Int, label: String, color: Int, onClick: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(dp(12), dp(12), dp(12), dp(12))
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Themes.alpha(C.TEXT, 0x22 / 255f)), pill(0, dpf(16f), dp(1), (color and 0x00FFFFFF) or 0x66000000), pill(Color.WHITE, dpf(16f)))
            addView(ImageView(context).apply { setImageResource(icon); setColorFilter(color) }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) })
            addView(context.text(label, 14f, C.TEXT, true))
            setOnClickListener { onClick() }
        }
        row.addView(big(R.drawable.i_music, "Add music", 0xFF7CD1FF.toInt()) { pickAudio() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(big(R.drawable.i_mic, "Voiceover", 0xFFFF7E6B.toInt()) { recordVoice() }, LinearLayout.LayoutParams(0, -2, 1f))
        s.addView(row)
        s.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), dp(10), 0, dp(4))
            addView(context.text("Music dips under the voice", 13.5f, C.TEXT), LinearLayout.LayoutParams(0, -2, 1f))
            addView(context.word(if (p.duck) "On" else "Off", p.duck, 14f) { snapshot(); p.duck = !p.duck; store.save(p); refreshSoundtrack(); audioPanel() })
        })
        s.addView(text("VOLUME", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(2), dp(10), 0, dp(2)) })
        run {
            val sel = timeline?.selected ?: -1
            val c = p.clips.getOrNull(sel)?.takeIf { it.still != "gap" } ?: return@run
            s.addView(LrSlider(this, "Clip ${sel + 1}", c.volume, 0f, 2f, null, { if (it == 0f) "Muted" else "${(it * 100).toInt()}%" }) { v -> c.volume = v; clipParams() })
        }
                s.addView(LrSlider(this, "Sound of the clips", p.clips.firstOrNull { !it.detached }?.volume ?: 1f, 0f, 2f, null, { "${(it * 100).toInt()}%" }) { v -> p.clips.forEach { if (!it.detached) it.volume = v }; clipParams() })
        s.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), dp(4), 0, dp(2))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(context.text("Mute the whole edit", 13.5f, C.TEXT)); addView(context.text(if (p.mute) "Exports will be silent" else "Clips, music and voice all off", 11.5f, C.FAINT))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(context.word(if (p.mute) "Muted" else "Off", p.mute, 14f) { snapshot(); p.mute = !p.mute; store.save(p); clipParams(); audioPanel() })
        })
        // crossfades at the cuts
        s.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), dp(8), 0, dp(2))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(context.text("Crossfade at cuts", 13.5f, C.TEXT)); addView(context.text("The clips' sound blends instead of jumping", 11.5f, C.FAINT))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        s.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(2), 0, dp(6))
            listOf(0L to "Off", 200L to "0.2 s", 500L to "0.5 s", 1000L to "1 s").forEach { (ms, l) ->
                addView(context.word(l, p.xfadeMs == ms, 14f) { snapshot(); p.xfadeMs = ms; store.save(p); audioPanel() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(16) })
            }
        })
        // detach: the selected clip's sound onto its own track, to slide it (J and L cuts)
        run {
            val sel = timeline?.selected ?: -1
            val c = p.clips.getOrNull(sel)?.takeIf { it.still.isEmpty() && it.revOf == null } ?: return@run
            s.addView(action(R.drawable.i_unlink, if (c.detached) "Sound of clip ${sel + 1} is detached" else "Detach sound of clip ${sel + 1}",
                if (c.detached) "It's on an A track · tap to put it back on the clip" else "Its own bar on an A track: slide it for J and L cuts") {
                if (c.detached) reattachSound(sel) else detachSound(sel)
            })
        }
        s.addView(fxButton("Clip sound effects", p.clipFx) { fxEditor(p.clipFx, "Clip sound (A1)") { store.save(p); audioPanel() } })
        s.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), dp(8), 0, dp(4))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(context.text("Even loudness on export", 13.5f, C.TEXT))
                addView(context.text("−14 LUFS, peaks kept under −1 dB", 11.5f, C.FAINT))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(context.word(if (p.normalize) "On" else "Off", p.normalize, 14f) { snapshot(); p.normalize = !p.normalize; store.save(p); audioPanel() })
        })
        p.audio.sortedBy { it.startMs }.forEach { a ->
            s.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), dp(12), dp(2), dp(12)); background = ripple()
                addView(ImageView(context).apply { setImageResource(if (a.kind == "voice") R.drawable.i_mic else R.drawable.i_music); setColorFilter(if (a.kind == "voice") 0xFFFF7E6B.toInt() else 0xFF7CD1FF.toInt()) }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(12) })
                addView(context.text(a.name, 14.5f, C.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(context.text("${fmt(a.startMs, true)} · ${fmt(a.lengthMs)}", 11.5f, C.SUB, mono = true))
                setOnClickListener { audioEditor(a) }
            })
        }
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
            addView(context.text("Music goes in at the playhead", 11.5f, C.FAINT), LinearLayout.LayoutParams(0, -2, 1f))
            addView(context.text("Done", 14f, C.AMBER, true).apply { setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple(); setOnClickListener { store.save(p); panelOpen = false; editBottom() } })
        }, LinearLayout.LayoutParams(-1, dp(46)))
        val b = bottom ?: return
        panelOpen = true; b.removeAllViews(); b.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    /** Clip [i]'s sound becomes an item on an A track (same place, same length); the clip goes quiet. */
    private fun detachSound(i: Int) {
        val p = project ?: return
        val c = p.clips[i]
        if (c.speed != 1f || c.ramp != null) { toast("Set the clip back to 1× first: detached sound plays at normal speed"); return }
        snapshot()
        val at = p.startOf(i)
        val free = p.aTracks.indices.firstOrNull { k -> p.audio.none { it.track == k && it.startMs < at + c.lengthMs && it.endMs > at } }
            ?: run { p.aTracks.add(Project.Track()); p.aTracks.size - 1 }
        val a = AudioItem(c.uri, "Sound · clip ${i + 1}", "clip", at, c.startMs, c.lengthMs, c.sourceMs).apply { volume = c.volume; track = free }
        p.audio.add(a); c.detached = true; c.detachedId = a.id; c.volume = 0f
        store.save(p); clipParams(); bedKey = ""; refreshSoundtrack(); timeline?.invalidate(); audioPanel()
        toast("Sound on A${free + 2}: drag it to start before or after the picture")
    }

    private fun reattachSound(i: Int) {
        val p = project ?: return
        val c = p.clips[i]
        snapshot()
        val a = p.audio.firstOrNull { it.id == c.detachedId }
        c.volume = a?.volume ?: 1f; c.detached = false; c.detachedId = ""
        if (a != null) p.audio.remove(a)
        store.save(p); clipParams(); bedKey = ""; refreshSoundtrack(); timeline?.invalidate(); audioPanel()
    }

    private fun pickAudio() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "audio/*"; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) }
        try { startActivityForResult(i, 3) } catch (e: Exception) { toast("No file picker found") }
    }

    private fun addMusic(u: Uri) {
        try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
        val name = (contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Music").substringBeforeLast('.')
        addMusicNamed(u, name)
    }

    private fun addMusicNamed(u: Uri, name: String) {
        val p = project ?: return
        work {
            val len = Audio.lengthOf(this, u.toString())
            main.post {
                if (len <= 0) { toast("Couldn't read that sound file"); return@post }
                snapshot()
                val at = (timeline?.time() ?: 0L).let { if (it > p.lengthMs - 1000) 0L else it }
                val a = AudioItem(u.toString(), name, "music", at, 0, len, len).apply { fadeOut = minOf(1500, lengthMs / 4) }
                a.track = freeTrack(at, at + a.lengthMs)
                p.audio.add(a); store.save(p); refreshSoundtrack(); timeline?.invalidate(); fitTail()
                audioEditor(a)
            }
        }
    }

    private var recorder: VoiceRecorder? = null
    /** Voiceover: plays the edit from the playhead (quietly) while you speak; Stop puts it on the timeline. */
    private fun recordVoice() {
        val p = project ?: return
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 9); return }
        val start = (timeline?.time() ?: 0L).let { if (it > p.lengthMs - 500) 0L else it }
        val file = File(Stills.dir(this), "voice-" + java.util.UUID.randomUUID() + ".wav")
        val r = VoiceRecorder(file)
        if (!r.start()) { toast("Couldn't use the microphone"); return }
        recorder = r
        seekTimeline(start)
        val keepVol = player?.volume ?: 1f
        player?.volume = 0.15f; bed?.volume = 0.15f; player?.play()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(18), dp(10), dp(18), dp(10)) }
        val clock = text("0:00.0", 34f, C.TEXT, true, mono = true)
        val meter = View(this).apply { background = pill(0xFFFF7E6B.toInt(), dpf(3f)) }
        col.addView(text("RECORDING FROM ${fmt(start, true)}", 11f, 0xFFFF7E6B.toInt(), true).apply { letterSpacing = 0.14f })
        col.addView(clock)
        col.addView(FrameLayout(this).apply { addView(meter, FrameLayout.LayoutParams(dp(4), dp(6), Gravity.CENTER_VERTICAL)) }, LinearLayout.LayoutParams(-1, dp(14)).apply { setMargins(dp(40), dp(6), dp(40), dp(12)) })
        val stop = FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(0xFFFF5A4A.toInt()) }
            addView(View(context).apply { background = pill(Color.WHITE, dpf(4f)) }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        col.addView(stop, LinearLayout.LayoutParams(dp(72), dp(72)))
        col.addView(text("Tap to stop · headphones keep the edit's sound out of the recording", 11.5f, C.SUB).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) })
        val b = bottom ?: return
        panelOpen = true; b.removeAllViews(); b.addView(col, FrameLayout.LayoutParams(-1, -1))
        val t0 = android.os.SystemClock.elapsedRealtime()
        val tick = object : Runnable { override fun run() {
            if (recorder !== r) return
            val ms = android.os.SystemClock.elapsedRealtime() - t0
            clock.text = fmt(ms, true)
            meter.layoutParams = (meter.layoutParams as FrameLayout.LayoutParams).apply { width = (dp(4) + (col.width - dp(80)) * minOf(1f, r.level * 2.5f)).toInt() }; meter.requestLayout()
            main.postDelayed(this, 50)
        } }
        main.post(tick)
        stop.setOnClickListener {
            recorder = null; player?.pause(); player?.volume = keepVol; bed?.volume = 1f
            val ms = android.os.SystemClock.elapsedRealtime() - t0
            work {
                r.stop()
                main.post {
                    if (ms < 400) { file.delete(); toast("Too short"); audioPanel(); return@post }
                    snapshot()
                    val n = p.audio.count { it.kind == "voice" } + 1
                    val a = AudioItem(Uri.fromFile(file).toString(), "Voiceover $n", "voice", start, 0, ms, ms)
                    a.track = freeTrack(start, start + a.lengthMs)
                    p.audio.add(a); store.save(p); refreshSoundtrack(); timeline?.invalidate(); audioPanel()
                }
            }
        }
    }

    private fun audioEditor(a: AudioItem) {
        val p = project ?: return
        player?.pause()
        timeline?.selectedText = a.id
        fun again() { val keep = clipPanelBefore; audioEditor(a); clipPanelBefore = keep }
        fun changed() { timeline?.invalidate() }
        val beatRow = action(R.drawable.i_marker, "Find the beats", "Beat markers on the ruler: cuts and clips snap to them") {
            toast("Listening for the beat…")
            work {
                val beats = Beats.find(this, a.uri, a.inMs, a.lengthMs)
                main.post {
                    p.markers.removeAll { it.beat && it.t >= a.startMs && it.t <= a.endMs }
                    beats.forEach { b -> p.markers.add(Marker(a.startMs + b, beat = true)) }
                    store.save(p); timeline?.invalidate()
                    val bpm = if (beats.size > 1) (60000.0 * (beats.size - 1) / (beats.last() - beats.first())).toInt() else 0
                    toast(if (beats.isEmpty()) "No clear beat found" else "${beats.size} beats · about $bpm bpm")
                    android.util.Log.i("ROLLTEST", "beats ${beats.size} bpm $bpm")
                }
            }
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), 0, dp(18), dp(4))
            addView(ImageView(context).apply { setImageResource(if (a.kind == "voice") R.drawable.i_mic else R.drawable.i_music); setColorFilter(if (a.kind == "voice") 0xFFFF7E6B.toInt() else 0xFF7CD1FF.toInt()) }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) })
            addView(context.text(a.name, 16f, C.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(context.text("${fmt(a.startMs, true)} – ${fmt(a.endMs, true)}", 11.5f, C.SUB, mono = true))
        })
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), dp(6)) }
        s.addView(LrSlider(this, "Volume", a.volume, 0f, 2f, null, { "${(it * 100).toInt()}%" }) { a.volume = it })
        s.addView(LrSlider(this, "Fade in", a.fadeIn / 1000f, 0f, 5f, null, { "%.1f s".format(it) }) { a.fadeIn = (it * 1000).toLong() })
        s.addView(LrSlider(this, "Fade out", a.fadeOut / 1000f, 0f, 5f, null, { "%.1f s".format(it) }) { a.fadeOut = (it * 1000).toLong() })
        if (a.sourceMs > 1500) s.addView(LrSlider(this, "Starts in the file at", a.inMs / 1000f, 0f, maxOf(0.1f, (a.sourceMs - 1000) / 1000f), null, { fmt((it * 1000).toLong(), true) }) { v ->
            a.inMs = (v * 1000).toLong(); a.lengthMs = minOf(a.lengthMs, a.sourceMs - a.inMs); changed() })
        s.addView(LrSlider(this, "Length", a.lengthMs / 1000f, 0.5f, maxOf(0.6f, minOf((a.sourceMs - a.inMs) / 1000f, maxOf(1f, (p.lengthMs - a.startMs) / 1000f))), null, { "%.1f s".format(it) }) { v -> a.lengthMs = (v * 1000).toLong(); changed() })
        if (a.kind == "music") s.addView(beatRow)
        s.addView(fxButton("Effects", a.fx) { val keep = clipPanelBefore; fxEditor(a.fx, a.name) { bedKey = ""; refreshSoundtrack(); audioEditor(a); clipPanelBefore = keep }; clipPanelBefore = keep })
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r.addView(bare(R.drawable.i_left, "Starts here", size = 20) { a.startMs = (timeline?.time() ?: 0L).coerceAtMost(maxOf(0, p.lengthMs - 500)); changed(); again() })
        r.addView(bare(R.drawable.i_film, "From the start", size = 20) { a.startMs = 0; changed(); again() })
        r.addView(bare(R.drawable.i_play, "Listen", size = 20) { store.save(p); bedKey = ""; refreshSoundtrack(); seekTimeline(a.startMs); main.postDelayed({ player?.play() }, 600) })
        s.addView(r)
        s.addView(text("Drag its bar on the timeline to move it.", 11.5f, C.FAINT).apply { setPadding(dp(4), dp(4), 0, 0) })
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
            addView(context.word("Cancel", false, 14f) { timeline?.selectedText = null; closeClipPanel(false) })
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(bare(R.drawable.i_trash, null, 0xFFFF6B5E.toInt(), 18) { p.audio.remove(a); timeline?.selectedText = null; closeClipPanel(true) })
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(context.text("Done", 14f, C.AMBER, true).apply { setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple(); setOnClickListener { closeClipPanel(true) } })
        }, LinearLayout.LayoutParams(-1, dp(46)))
        openClipPanel(col)
    }

    // ---------------------------------------------------------------- sound effects

    /** A row that opens the effects, with a line saying what's on. */
    private fun fxButton(title: String, fx: SoundFx, open: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(12), dp(12), dp(12))
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Themes.alpha(C.TEXT, 0x22 / 255f)), pill(0x0DFFFFFF, dpf(14f), dp(1), Themes.alpha(C.TEXT, 0x1A / 255f)), pill(Color.WHITE, dpf(14f)))
        addView(ImageView(context).apply { setImageResource(R.drawable.i_volume); setColorFilter(if (fx.on) C.AMBER else C.SUB) }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(12) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(context.text(title, 14.5f, C.TEXT, true))
            addView(context.text(fxSummary(fx), 11.5f, if (fx.on) C.AMBER else C.FAINT).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(ImageView(context).apply { setImageResource(R.drawable.i_right); setColorFilter(C.SUB) }, LinearLayout.LayoutParams(dp(18), dp(18)))
        setOnClickListener { open() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(4) }
    }

    private fun fxSummary(f: SoundFx): String = listOfNotNull(
        if (f.speech > 0f) "Voice isolated" else null, if (f.gate > 0f) "Silence" else null, if (f.eq.any { it != 0f }) "EQ" else null,
        if (f.comp > 0f) "Compressor" else null, if (f.reverb > 0f) "Reverb" else null, if (f.balance != 0f) (if (f.balance < 0) "Left" else "Right") + " ${(kotlin.math.abs(f.balance) * 100).toInt()}%" else null,
        if (f.gain != 0f) "%+.1f dB".format(f.gain) else null, if (f.limiter) "Limiter" else null).joinToString(" · ").ifEmpty { "EQ · compressor · reverb · silence · limiter · balance · voice" }

    private var fxTab = "eq"
    /** Effects for one sound: presets, then EQ, Voice, Dynamics, Space and Balance. */
    private fun fxEditor(fx: SoundFx, title: String, done: () -> Unit) {
        val p = project ?: return
        player?.pause()
        val before = SoundFx().apply { copyFrom(fx) }
        fun again() { fxEditor(fx, title, done) }
        fun live() { clipFxProc.fx = p.clipFx }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), 0, dp(14), dp(2))
            addView(context.text(title, 15.5f, C.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(context.word("Reset", false, 13f) { fx.reset(); live(); again() })
        })
        // presets
        val pr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(14), dp(4), dp(14), dp(6)) }
        SoundFx.PRESETS.forEach { (name, set) ->
            pr.addView(text(name, 12.5f, C.TEXT, true).apply {
                setPadding(dp(12), dp(7), dp(12), dp(7)); background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Themes.alpha(C.TEXT, 0x22 / 255f)), pill(Themes.alpha(C.TEXT, 0x14 / 255f), dpf(16f)), pill(Color.WHITE, dpf(16f)))
                setOnClickListener { set(fx); live(); again() }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
        // tabs
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(18), dp(2), dp(18), dp(2)) }
        listOf("eq" to "EQ", "voice" to "Voice", "dyn" to "Dynamics", "space" to "Reverb", "bal" to "Balance").forEach { (k, l) ->
            tabs.addView(word(l, fxTab == k, 14f) { fxTab = k; again() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(18) })
        }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs) })
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(4), dp(18), dp(6)) }
        val pm = { v: Float -> val n = (v * 100).toInt(); if (n > 0) "+$n" else "$n" }
        val pct = { v: Float -> "${(v * 100).toInt()}" }
        fun add(name: String, value: Float, min: Float, max: Float, f: (Float) -> String, set: (Float) -> Unit) = s.addView(LrSlider(this, name, value, min, max, null, f) { set(it); live() })
        when (fxTab) {
            "eq" -> {
                s.addView(EqView(this, fx.eq) { live() })
                s.addView(text("Drag a band up or down · ±12 dB", 11.5f, C.FAINT).apply { setPadding(dp(4), dp(2), 0, 0) })
            }
            "voice" -> {
                add("Speech isolation", fx.speech, 0f, 1f, pct) { fx.speech = it }
                s.addView(text("Keeps the voice, takes away steady noise: wind, traffic, hum, hiss.", 11.5f, C.FAINT).apply { setPadding(dp(4), 0, 0, dp(6)) })
                add("Silence", fx.gate, 0f, 1f, pct) { fx.gate = it }
                s.addView(text("Mutes everything quieter than this between words and phrases.", 11.5f, C.FAINT).apply { setPadding(dp(4), 0, 0, 0) })
            }
            "dyn" -> {
                add("Compressor", fx.comp, 0f, 1f, pct) { fx.comp = it }
                s.addView(text("Evens out loud and quiet parts, then brings the level up.", 11.5f, C.FAINT).apply { setPadding(dp(4), 0, 0, dp(6)) })
                add("Gain", fx.gain, -12f, 12f, { "%+.1f dB".format(it) }) { fx.gain = it }
                s.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), dp(10), 0, dp(4))
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(context.text("Limiter", 13.5f, C.TEXT)); addView(context.text("Nothing goes over −1 dB, no crackle", 11.5f, C.FAINT))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(context.word(if (fx.limiter) "On" else "Off", fx.limiter, 14f) { fx.limiter = !fx.limiter; live(); again() })
                })
            }
            "space" -> {
                add("Reverb", fx.reverb, 0f, 1f, pct) { fx.reverb = it }
                add("Room size", fx.room, 0f, 1f, { v -> when { v < 0.34f -> "Small"; v < 0.67f -> "Medium"; else -> "Hall" } }) { fx.room = it }
            }
            else -> {
                add("Balance", fx.balance, -1f, 1f, { v -> when { v < -0.005f -> "L ${(-v * 100).toInt()}"; v > 0.005f -> "R ${(v * 100).toInt()}"; else -> "Centre" } }) { fx.balance = it }
            }
        }
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
            addView(context.word("Cancel", false, 14f) { fx.copyFrom(before); live(); done() })
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(bare(R.drawable.i_play, "Listen", size = 18) { bedKey = ""; refreshSoundtrack(); main.postDelayed({ player?.play() }, 700) })
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(context.text("Done", 14f, C.AMBER, true).apply { setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple(); setOnClickListener { snapshotIfChanged(before, fx); done() } })
        }, LinearLayout.LayoutParams(-1, dp(46)))
        val b = bottom ?: return
        panelOpen = true; b.removeAllViews(); b.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    private fun snapshotIfChanged(before: SoundFx, now: SoundFx) { if (before.key() != now.key()) project?.let { store.save(it) } }

    // ---------------------------------------------------------------- captions

    private var capLang = Locale.getDefault().toLanguageTag().let { t -> Captions.LANGS.firstOrNull { it.first.substringBefore('-') == t.substringBefore('-') }?.first ?: "en-US" }
    private var capStyle = "karaoke"
    private var capRun: Captions.Run? = null

    private fun captionsPanel() {
        val p = project ?: return
        player?.pause()
        val caps = p.texts.filter { it.caption }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), dp(6)) }
        s.addView(text("LANGUAGE SPOKEN", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(2), 0, 0, dp(2)) })
        val lr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Captions.LANGS.forEach { (k, l) -> lr.addView(word(l, capLang == k, 14f) { capLang = k; captionsPanel() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) }) }
        s.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(lr) })
        s.addView(text("LOOK", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(2), dp(10), 0, dp(2)) })
        val sr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Captions.STYLES.forEach { st -> sr.addView(word(st.name, capStyle == st.id, 14f) {
            capStyle = st.id
            if (caps.isNotEmpty()) { snapshot(); caps.forEach { c -> st.apply(c) }; store.save(p); textKey = ""; updateFrame() }
            captionsPanel() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) }) }
        s.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(sr) })
        if (caps.isNotEmpty()) {
            val pr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            listOf(0.16f to "Top", 0.5f to "Middle", 0.8f to "Bottom").forEach { (y, l) -> pr.addView(word(l, kotlin.math.abs(caps[0].y - y) < 0.05f, 14f) {
                snapshot(); caps.forEach { it.y = y }; store.save(p); textKey = ""; updateFrame(); captionsPanel() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) }) }
            s.addView(pr)
            s.addView(text("${caps.size} caption lines · tap one on the picture or the timeline to fix a word", 12f, C.SUB).apply { setPadding(dp(2), dp(6), 0, 0) })
        }
        val status = text("", 12.5f, C.SUB).apply { setPadding(dp(2), dp(10), 0, 0) }
        s.addView(status)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE; progressTintList = android.content.res.ColorStateList.valueOf(C.AMBER); progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Themes.alpha(C.TEXT, 0x22 / 255f))
        }
        s.addView(bar, LinearLayout.LayoutParams(-1, dp(12)).apply { topMargin = dp(6) })
        val act = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        act.addView(cta(if (caps.isEmpty()) "Make captions" else "Make them again", R.drawable.i_cc, true) {
            if (capRun != null) return@cta
            status.text = "Listening to the edit…"; bar.visibility = View.VISIBLE; bar.progress = 0
            val copy = Project.from(p.json())
            work {
                val pcm = Captions.sound(this, copy) { pr -> main.post { bar.progress = pr } }
                val ph = Captions.phrases(pcm)
                main.post {
                    status.text = "Writing out ${ph.size} phrase${if (ph.size == 1) "" else "s"}…"
                    capRun = Captions.recognise(this, pcm, ph, capLang, { pr -> bar.progress = pr }) { items, err ->
                        capRun = null; bar.visibility = View.GONE
                        if (items == null) { status.text = err; return@recognise }
                        snapshot()
                        val st = Captions.STYLES.firstOrNull { it.id == capStyle } ?: Captions.STYLES[0]
                        p.texts.removeAll { it.caption }
                        // captions share one channel of their own
                        val ca = items.minOfOrNull { it.startMs } ?: 0L; val cb = items.maxOfOrNull { it.endMs } ?: 0L
                        val ck = freeTextTrack(ca, cb)
                        items.forEach { st.apply(it); it.track = ck; p.texts.add(it) }
                        store.save(p); textKey = ""; updateFrame(); timeline?.invalidate()
                        toast("${items.size} caption lines"); captionsPanel()
                    }
                }
            }
        }.apply { layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f) })
        if (caps.isNotEmpty()) act.addView(cta("Remove", R.drawable.i_trash, false) { snapshot(); p.texts.removeAll { it.caption }; store.save(p); textKey = ""; updateFrame(); timeline?.invalidate(); captionsPanel() }
            .apply { layoutParams = LinearLayout.LayoutParams(-2, dp(52)).apply { marginStart = dp(8) }; setPadding(dp(18), 0, dp(18), 0) })
        s.addView(act)
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
            addView(context.text("Uses the phone's speech recogniser", 11.5f, C.FAINT), LinearLayout.LayoutParams(0, -2, 1f))
            addView(context.text("Done", 14f, C.AMBER, true).apply { setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple(); setOnClickListener { capRun?.cancel?.invoke(); capRun = null; panelOpen = false; editBottom() } })
        }, LinearLayout.LayoutParams(-1, dp(46)))
        val b = bottom ?: return
        panelOpen = true; b.removeAllViews(); b.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    // ---------------------------------------------------------------- reverse, freeze

    private fun busySheet(title: String): Pair<TextView, ProgressBar> {
        val col = vcol()
        col.addView(headline(title, "This takes a moment"))
        val pct = text("0%", 13f, C.TEXT, mono = true)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressTintList = android.content.res.ColorStateList.valueOf(C.AMBER); progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Themes.alpha(C.TEXT, 0x22 / 255f))
        }
        col.addView(pct); col.addView(bar, LinearLayout.LayoutParams(-1, dp(14)).apply { topMargin = dp(8) })
        sheet(col)
        return pct to bar
    }

    private fun reverseClip(i: Int) {
        val p = project ?: return
        val c = p.clips.getOrNull(i) ?: return
        if (c.still.isNotEmpty()) { toast("A still doesn't move, so there's nothing to reverse"); return }
        player?.pause()
        if (c.revOf != null) {
            snapshot()
            Stills.unreverse(this, c)?.let { p.clips[i] = it }
            store.save(p); reloadPlayer(true); refresh(); toast("Plays forwards again"); return
        }
        if (c.lengthMs > 60_000) toast("A long clip: reversing it takes a while")
        val (pct, bar) = busySheet("Reversing clip ${i + 1}")
        val before = p.json().toString()
        work {
            val r = try { Stills.reverse(this, c) { pr -> main.post { pct.text = "$pr%"; bar.progress = pr } } } catch (e: Throwable) { null }
            main.post {
                closeSheet()
                if (r == null) { toast("Couldn't reverse this clip"); return@post }
                pushUndo(before)
                val at = p.clips.indexOf(c).takeIf { it >= 0 } ?: i
                p.clips[at] = r
                store.save(p); reloadPlayer(true); refresh(); toast("Reversed · it plays without sound")
            }
        }
    }

    /** Holds the frame under the playhead for 2 s: the clip is cut there and the still goes in between. */
    private fun freezeFrame() {
        val p = project ?: return
        if (p.clips.isEmpty()) return
        player?.pause()
        val t = timeline?.time() ?: 0L
        val (i, off) = p.at(t)
        val c = p.clips[i]
        val srcMs = c.startMs + c.srcAt(off)
        toast("Freezing ${fmt(t, true)}…")
        work {
            val still = try {
                val mr = MediaMetadataRetriever(); mr.setDataSource(this, Uri.parse(c.uri))
                val k = minOf(1f, 1920f / maxOf(c.w, c.h, 1))
                val bm = mr.getScaledFrameAtTime(srcMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST, maxOf(2, (c.w * k).toInt()), maxOf(2, (c.h * k).toInt()))
                mr.release()
                bm?.let { Stills.stillClip(this, it, "freeze", 2000).apply { framingFrom(c) } }
            } catch (e: Throwable) { null }
            main.post {
                if (still == null) { toast("Couldn't grab that frame"); return@post }
                snapshot()
                val idx = p.clips.indexOf(c).takeIf { it >= 0 } ?: i
                when {
                    srcMs - c.startMs < 150 -> p.clips.add(idx, still)
                    c.endMs - srcMs < 150 -> p.clips.add(idx + 1, still)
                    else -> { val b = c.copy(); b.startMs = srcMs; c.endMs = srcMs; c.trans = "none"; p.clips.add(idx + 1, still); p.clips.add(idx + 2, b) }
                }
                timeline?.selected = p.clips.indexOf(still)
                store.save(p); reloadPlayer(true); refresh(); toast("Frozen for 2 s · drag its end to make it longer")
            }
        }
    }

    // ================================================================ panels: film looks and adjust

    private var gradeBefore: Grade? = null

    private fun openPanel(view: View) {
        val b = bottom ?: return
        if (!panelOpen) gradeBefore = Grade().apply { copyFrom(project!!.grade) }
        panelOpen = true
        b.removeAllViews(); b.addView(view, FrameLayout.LayoutParams(-1, -1))
    }

    private fun closePanel(keep: Boolean) {
        val p = project ?: return
        val before = gradeBefore
        editingAdjust?.let { a ->
            if (!keep && before != null) a.grade.copyFrom(before)
            if (keep && before != null && before.json().toString() != a.grade.json().toString()) {
                val now = Grade().apply { copyFrom(a.grade) }; a.grade.copyFrom(before); pushUndo(p.json().toString()); a.grade.copyFrom(now)
            }
            endAdjustEdit()
            store.save(p); applyGrade(); timeline?.invalidate()
            panelOpen = false; gradeBefore = null
            editBottom(); return
        }
        if (!keep && before != null) { p.grade.copyFrom(before); applyGrade() }
        if (keep && before != null && before.json().toString() != p.grade.json().toString()) {
            val now = p.grade.json(); p.grade = Grade.from(before.json()); pushUndo(p.json().toString()); p.grade = Grade.from(now)
        }
        store.save(p)
        panelOpen = false; gradeBefore = null
        editBottom()
    }

    private fun panelFooter(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
        addView(context.word("Cancel", false, 14f) { closePanel(false) })
        addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        addView(context.text(if (editingAdjust != null) "Applies to the adjustment layer" else "Applies to the whole edit", 11.5f, C.FAINT))
        addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        addView(context.text("Done", 14f, C.AMBER, true).apply { setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple(); setOnClickListener { closePanel(true) } })
    }

    private var sample: Bitmap? = null

    private fun filmPanel(tab: String, lutTab: Boolean = false) {
        val p = project ?: return
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(16), 0, dp(16), dp(6)) }
        (listOf(MINE) + Looks.GROUPS + "LUTs").forEach { t ->
            val on = if (lutTab) t == "LUTs" else t == tab
            tabs.addView(word(t, on, 13f) { if (t == "LUTs") filmPanel(tab, lutTab = true) else filmPanel(t) }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) })
        }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs) })
        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(14), 0, dp(14), 0) }
        if (lutTab) {
            strip.addView(lookTile(null, "None", p.grade.look == "none") { p.grade.look = "none"; applyGrade(); filmPanel(tab, true) })
            store.lutDir.listFiles()?.sortedBy { it.name }?.forEach { f ->
                strip.addView(lookTile(null, f.name.removeSuffix(".cube"), p.grade.look == "lut:${f.name}", lut = f.name) { p.grade.look = "lut:${f.name}"; applyGrade(); filmPanel(tab, true) })
            }
            strip.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = ripple()
                addView(ImageView(context).apply { setImageResource(R.drawable.i_import); setColorFilter(C.AMBER) }, LinearLayout.LayoutParams(dp(26), dp(26)))
                addView(context.text("Import .cube", 11.5f, C.AMBER, true).apply { setPadding(0, dp(8), 0, 0) })
                setOnClickListener { pickLut() }
            }, LinearLayout.LayoutParams(dp(84), dp(118)))
        } else if (tab == MINE) {
            // your saved grades: tap to use, hold to delete
            Presets(this).all().forEach { pr ->
                strip.addView(lookTile(null, pr.name, false, preset = pr.grade) { p.grade.copyFrom(pr.grade); applyGrade(); toast("“${pr.name}” applied"); filmPanel(tab) }.apply {
                    setOnLongClickListener { confirm("Delete “${pr.name}”?", "The preset goes; edits that used it keep their look.", "Delete") { Presets(this@RollActivity).delete(pr.name); filmPanel(tab) }; true }
                })
            }
            strip.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = ripple()
                addView(ImageView(context).apply { setImageResource(R.drawable.i_add); setColorFilter(C.AMBER) }, LinearLayout.LayoutParams(dp(26), dp(26)))
                addView(context.text("Save this\ngrade", 11.5f, C.AMBER, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
                setOnClickListener { savePreset() }
            }, LinearLayout.LayoutParams(dp(84), dp(118)))
        } else {
            strip.addView(lookTile(null, "None", p.grade.look == "none") { p.grade.look = "none"; applyGrade(); filmPanel(tab) })
            Looks.ALL.filter { it.group == tab }.forEach { l ->
                strip.addView(lookTile(l, l.name, p.grade.look == l.id) {
                    p.grade.look = l.id; p.grade.grain = -1f; p.grade.vignette = -1f; applyGrade(); filmPanel(tab)
                })
            }
        }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) }, LinearLayout.LayoutParams(-1, dp(124)))
        if (p.grade.look != "none") {
            val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(6), dp(14), 0) }
            s.addView(slider("Strength", p.grade.strength, 0f, 1f) { p.grade.strength = it; applyGrade() })
            s.addView(slider("Grain", Looks.grainOf(p.grade), 0f, 1f) { p.grade.grain = it; applyGrade() })
            s.addView(slider("Vignette", Looks.vignetteOf(p.grade), 0f, 1f) { p.grade.vignette = it; applyGrade() })
            col.addView(ScrollView(this).apply { addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        } else col.addView(text(when { lutTab -> "Your own .cube LUTs (from Resolve, Premiere, …) show up here."; tab == MINE -> "Save the whole grade (look, Adjust, effects, overlay) and use it on any project. Hold a preset to delete it."
            else -> "Pick a look. Hold the picture to compare with the original." }, 12.5f, C.SUB).apply { setPadding(dp(20), dp(10), dp(20), 0) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(panelFooter(), LinearLayout.LayoutParams(-1, dp(46)))
        openPanel(col)
    }

    /** A look shown on a frame of your own video. */
    private fun lookTile(l: Looks.Look?, name: String, on: Boolean, lut: String? = null, preset: Grade? = null, onClick: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val img = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = pill(C.SURF, dpf(10f))
            if (on) foreground = pill(0, dpf(10f), dp(2), C.AMBER)
        }
        addView(img, LinearLayout.LayoutParams(dp(76), dp(92)))
        addView(context.text(name, 11.5f, if (on) C.AMBER else C.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(1), dp(6), 0, 0) },
            LinearLayout.LayoutParams(dp(76), -2))
        background = ripple(); setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) }
        work {
            val s = sample ?: project?.let { p -> p.clips.getOrNull(p.at(timeline?.time() ?: 0).first)?.let { c -> frameAt(c, c.startMs + 500, 180) } }?.also { sample = it }
            if (s != null) {
                val g = preset ?: Grade(look = when { l != null -> l.id; lut != null -> "lut:$lut"; else -> "none" })
                val bm = gradePreview(s, g)
                main.post { img.setImageBitmap(bm) }
            }
        }
    }

    private val MINE = "Mine"

    private fun savePreset() {
        val p = project ?: return
        val col = vcol()
        col.addView(text("SAVE GRADE AS", 11.5f, C.SUB, true).apply { letterSpacing = 0.14f })
        val e = EditText(this).apply {
            val def = Looks.byId(p.grade.look)?.name?.let { "$it · mine" } ?: "My grade"
            setText(def); setSelection(def.length); setTextColor(C.TEXT); textSize = 22f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = null; setPadding(0, dp(6), 0, dp(10)); isSingleLine = true
        }
        col.addView(e)
        col.addView(View(this).apply { setBackgroundColor(C.AMBER) }, LinearLayout.LayoutParams(-1, dp(2)))
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, dp(14), 0, 0) }
        r.addView(word("Cancel", false, 15f) { closeSheet() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(24) })
        r.addView(text("Save", 15f, C.AMBER, true).apply { setPadding(dp(4), dp(8), dp(4), dp(8)); background = ripple()
            setOnClickListener { val n = e.text.toString().trim().ifBlank { "My grade" }; Presets(this@RollActivity).save(n, p.grade); closeSheet(); toast("Saved “$n”"); val keep = gradeBefore; panelOpen = false; filmPanel(MINE); gradeBefore = keep } })
        col.addView(r)
        sheet(col)
        e.requestFocus()
        main.postDelayed({ (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(e, 0) }, 250)
    }

    /** Adjust, laid out like Lightroom: Light, Color and Effects, each a set of fine sliders. */
    private var adjTab = "light"
    private var mixColor = 0
    /** Light · Color · Mix · Split · Effects · Overlays — the tabs of Adjust. */
    private fun adjustTabs(): LinearLayout {
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(14), dp(2)) }
        listOf(Triple("light", R.drawable.i_sun, "Light"), Triple("color", R.drawable.i_drop, "Color"), Triple("mix", R.drawable.i_filter, "Mix"), Triple("split", R.drawable.i_split, "Split"),
            Triple("effects", R.drawable.i_fx, "Effects"), Triple("overlays", R.drawable.i_overlay, "Overlays")).forEach { (k, ic, l) ->
            tabs.addView(bare(ic, l, if (adjTab == k) C.AMBER else C.SUB, 20) {
                adjTab = k; val keep = gradeBefore; panelOpen = false
                if (k == "overlays") overlayPanel() else adjustPanel()
                gradeBefore = keep
            })
        }
        tabs.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        return tabs
    }

    private fun adjustPanel() {
        if (adjTab == "overlays") { overlayPanel(); return }
        val p = project ?: return
        val g = p.grade
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabs = adjustTabs()
        tabs.addView(word("Reset", false, 13f) {
            when (adjTab) {
                "light" -> { g.exposure = 0f; g.contrast = 0f; g.highlights = 0f; g.shadows = 0f; g.whites = 0f; g.blacks = 0f; g.fade = 0f }
                "color" -> { g.warmth = 0f; g.tint = 0f; g.vibrance = 0f; g.saturation = 0f; g.hue = 0f }
                "mix" -> { java.util.Arrays.fill(g.mix, 0f); g.skinHue = 0f; g.skinSat = 0f; g.skinLum = 0f; g.skinUnify = 0f }
                "split" -> { g.shSat = 0f; g.hiSat = 0f; g.balance = 0f }
                else -> { g.grain = -1f; g.vignette = -1f; g.bloom = 0f; g.halation = 0f; g.aberration = 0f; g.sharpen = 0f }
            }
            applyGrade(); val keep = gradeBefore; panelOpen = false; adjustPanel(); gradeBefore = keep
        })
        col.addView(tabs)
        val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), dp(6)) }
        val pm = { v: Float -> val n = (v * 100).toInt(); if (n > 0) "+$n" else "$n" }
        fun add(name: String, value: Float, min: Float, max: Float, grad: IntArray?, f: (Float) -> String, set: (Float) -> Unit) =
            s.addView(LrSlider(this, name, value, min, max, grad, f) { set(it); applyGrade() })
        when (adjTab) {
            "light" -> {
                add("Exposure", g.exposure, -1f, 1f, null, { "%+.2f EV".format(it * 2f) }) { g.exposure = it }
                add("Contrast", g.contrast, -1f, 1f, null, pm) { g.contrast = it }
                add("Highlights", g.highlights, -1f, 1f, null, pm) { g.highlights = it }
                add("Shadows", g.shadows, -1f, 1f, null, pm) { g.shadows = it }
                add("Whites", g.whites, -1f, 1f, null, pm) { g.whites = it }
                add("Blacks", g.blacks, -1f, 1f, null, pm) { g.blacks = it }
                add("Fade", g.fade, 0f, 1f, null, { "${(it * 100).toInt()}" }) { g.fade = it }
            }
            "color" -> {
                add("Temp", g.warmth, -1f, 1f, intArrayOf(0xFF4A86D9.toInt(), 0xFFB7B7B7.toInt(), 0xFFE8C23A.toInt()), pm) { g.warmth = it }
                add("Tint", g.tint, -1f, 1f, intArrayOf(0xFF4DBB5F.toInt(), 0xFFB7B7B7.toInt(), 0xFFD24FC4.toInt()), pm) { g.tint = it }
                add("Vibrance", g.vibrance, -1f, 1f, null, pm) { g.vibrance = it }
                add("Saturation", g.saturation, -1f, 1f, intArrayOf(0xFF8A8A8A.toInt(), 0xFFFF5A3C.toInt(), 0xFFFFC23C.toInt(), 0xFF3CC86E.toInt(), 0xFF3C8CFF.toInt(), 0xFFB45AFF.toInt()), pm) { g.saturation = it }
                add("Hue", g.hue, -1f, 1f, intArrayOf(0xFF3C8CFF.toInt(), 0xFFB45AFF.toInt(), 0xFFFF5A3C.toInt(), 0xFFFFC23C.toInt(), 0xFF3CC86E.toInt()), { "%+.0f°".format(it * 45f) }) { g.hue = it }
            }
            "mix" -> {
                // pick a colour, then move its hue, saturation and luminance
                val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(2), 0, dp(6)) }
                Looks.MIX_COLORS.forEachIndexed { i, col ->
                    val on = i == mixColor; val changed = g.mix[i * 3] != 0f || g.mix[i * 3 + 1] != 0f || g.mix[i * 3 + 2] != 0f
                    dots.addView(FrameLayout(this).apply {
                        setPadding(dp(5), dp(5), dp(5), dp(5)); background = ripple()
                        addView(View(context).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(col); if (on) setStroke(dp(3), Color.WHITE) } },
                            FrameLayout.LayoutParams(dp(if (on) 30 else 24), dp(if (on) 30 else 24), Gravity.CENTER))
                        if (changed && !on) addView(View(context).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Color.WHITE) } },
                            FrameLayout.LayoutParams(dp(5), dp(5), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
                        setOnClickListener { mixColor = i; val keep = gradeBefore; panelOpen = false; adjustPanel(); gradeBefore = keep }
                    }, LinearLayout.LayoutParams(0, dp(42), 1f))
                }
                // the 9th dot: skin tones
                run {
                    val on = mixColor == 8; val skin = 0xFFD4A07E.toInt()
                    dots.addView(FrameLayout(this).apply {
                        setPadding(dp(5), dp(5), dp(5), dp(5)); background = ripple(); contentDescription = "Skin tones"
                        addView(View(context).apply { background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                            intArrayOf(0xFFF1CDB5.toInt(), skin, 0xFF7A4B30.toInt())).apply { shape = android.graphics.drawable.GradientDrawable.OVAL; if (on) setStroke(dp(3), Color.WHITE) } },
                            FrameLayout.LayoutParams(dp(if (on) 30 else 24), dp(if (on) 30 else 24), Gravity.CENTER))
                        if (g.skinned && !on) addView(View(context).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Color.WHITE) } },
                            FrameLayout.LayoutParams(dp(5), dp(5), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
                        setOnClickListener { mixColor = 8; val keep = gradeBefore; panelOpen = false; adjustPanel(); gradeBefore = keep }
                    }, LinearLayout.LayoutParams(0, dp(42), 1f))
                }
                s.addView(dots)
                if (mixColor == 8) {
                    s.addView(text("SKIN TONES", 11f, 0xFFE0AE8A.toInt(), true).apply { letterSpacing = 0.14f; setPadding(dp(4), dp(2), 0, dp(6)) })
                    // quick looks for skin, then fine sliders
                    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, dp(8), dp(6)) }
                    for (k in Looks.SKIN_LOOKS) {
                        val on = g.skinHue == k.hue && g.skinSat == k.sat && g.skinLum == k.lum && g.skinUnify == k.unify
                        row.addView(LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(6), dp(4), dp(6), dp(4)); background = ripple()
                            addView(View(context).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(k.swatch); if (on) setStroke(dp(2), C.AMBER) else setStroke(dp(1), Themes.alpha(C.TEXT, 0x33 / 255f)) } },
                                LinearLayout.LayoutParams(dp(34), dp(34)))
                            addView(context.text(k.name, 11f, if (on) C.AMBER else C.SUB, on).apply { setPadding(0, dp(4), 0, 0); maxLines = 1; gravity = Gravity.CENTER })
                            setOnClickListener { g.skinHue = k.hue; g.skinSat = k.sat; g.skinLum = k.lum; g.skinUnify = k.unify; applyGrade(); val keep = gradeBefore; panelOpen = false; adjustPanel(); gradeBefore = keep }
                        }, LinearLayout.LayoutParams(dp(70), -2))
                    }
                    s.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })
                    add("Hue", g.skinHue, -1f, 1f, intArrayOf(0xFFE08C98.toInt(), 0xFFD4A07E.toInt(), 0xFFE0B054.toInt()), pm) { g.skinHue = it }
                    add("Saturation", g.skinSat, -1f, 1f, intArrayOf(0xFFB9A89C.toInt(), 0xFFE0905A.toInt()), pm) { g.skinSat = it }
                    add("Luminance", g.skinLum, -1f, 1f, intArrayOf(0xFF4A2E20.toInt(), 0xFFD4A07E.toInt(), 0xFFF6E2D4.toInt()), pm) { g.skinLum = it }
                    add("Unify", g.skinUnify, 0f, 1f, null, { "${(it * 100).toInt()}" }) { g.skinUnify = it }
                } else {
                val i = mixColor; val col = Looks.MIX_COLORS[i]
                val prev = Looks.MIX_COLORS[(i + 7) % 8]; val next = Looks.MIX_COLORS[(i + 1) % 8]
                s.addView(text(Looks.MIX_NAMES[i].uppercase(), 11f, col, true).apply { letterSpacing = 0.14f; setPadding(dp(4), dp(2), 0, 0) })
                add("Hue", g.mix[i * 3], -1f, 1f, intArrayOf(prev, col, next), pm) { g.mix[i * 3] = it }
                add("Saturation", g.mix[i * 3 + 1], -1f, 1f, intArrayOf(0xFF8A8A8A.toInt(), col), pm) { g.mix[i * 3 + 1] = it }
                add("Luminance", g.mix[i * 3 + 2], -1f, 1f, intArrayOf(0xFF151515.toInt(), col, 0xFFF4F4F4.toInt()), pm) { g.mix[i * 3 + 2] = it }
                }
            }
            "split" -> {
                val rainbow = IntArray(7) { i -> val c = Looks.hueColor(i / 6f); Color.rgb((c[0] * 255).toInt(), (c[1] * 255).toInt(), (c[2] * 255).toInt()) }
                val n100 = { v: Float -> "${(v * 100).toInt()}" }
                s.addView(text("SHADOWS", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(4), dp(2), 0, 0) })
                add("Hue", g.shHue, 0f, 1f, rainbow, { "${(it * 360).toInt()}°" }) { g.shHue = it }
                add("Amount", g.shSat, 0f, 1f, null, n100) { g.shSat = it }
                s.addView(text("HIGHLIGHTS", 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(4), dp(6), 0, 0) })
                add("Hue", g.hiHue, 0f, 1f, rainbow, { "${(it * 360).toInt()}°" }) { g.hiHue = it }
                add("Amount", g.hiSat, 0f, 1f, null, n100) { g.hiSat = it }
                add("Balance", g.balance, -1f, 1f, null, pm) { g.balance = it }
            }
            else -> {
                val n100 = { v: Float -> "${(v * 100).toInt()}" }
                add("Grain", Looks.grainOf(g), 0f, 1f, null, n100) { g.grain = it }
                add("Vignette", Looks.vignetteOf(g), 0f, 1f, null, n100) { g.vignette = it }
                add("Bloom", g.bloom, 0f, 1f, null, n100) { g.bloom = it }
                add("Halation", g.halation, 0f, 1f, null, n100) { g.halation = it }
                add("Colour fringing", g.aberration, 0f, 1f, null, n100) { g.aberration = it }
                add("Sharpen", g.sharpen, 0f, 1f, null, n100) { g.sharpen = it }
                s.addView(text("Double-tap a slider to reset it. Hold the picture to see the original.", 11.5f, C.FAINT).apply { setPadding(dp(4), dp(10), 0, 0) })
            }
        }
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(s) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(panelFooter(), LinearLayout.LayoutParams(-1, dp(46)))
        openPanel(col)
    }

    /** Overlays like InShot's: light leaks, dust, film burn, VHS, bokeh, snow, rain, a 35mm frame, date stamp, cinema bars. */
    private fun overlayPanel() {
        val p = project ?: return
        val g = p.grade
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        adjTab = "overlays"
        col.addView(adjustTabs().apply { setPadding(paddingLeft, 0, paddingRight, dp(8)) })
        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(14), 0, dp(14), 0) }
        strip.addView(overlayTile("none", "None", g.overlay == "none"))
        Overlays.ALL.forEach { k -> strip.addView(overlayTile(k.id, k.name, g.overlay == k.id)) }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) }, LinearLayout.LayoutParams(-1, dp(124)))
        if (g.overlay != "none") {
            val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(4), dp(18), 0) }
            s.addView(LrSlider(this, "Strength", g.overlayAmount, 0f, 1f, null, { "${(it * 100).toInt()}" }) { g.overlayAmount = it; applyGrade() })
            col.addView(s, LinearLayout.LayoutParams(-1, 0, 1f))
        } else col.addView(text("Overlays sit on top of your look and move with the video.", 12.5f, C.SUB).apply { setPadding(dp(20), dp(10), dp(20), 0) }, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(panelFooter(), LinearLayout.LayoutParams(-1, dp(46)))
        openPanel(col)
    }

    private fun overlayTile(id: String, name: String, on: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val img = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = pill(C.SURF, dpf(10f))
            if (on) foreground = pill(0, dpf(10f), dp(2), C.AMBER)
        }
        addView(img, LinearLayout.LayoutParams(dp(76), dp(92)))
        addView(context.text(name, 11.5f, if (on) C.AMBER else C.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(1), dp(6), 0, 0) },
            LinearLayout.LayoutParams(dp(76), -2))
        background = ripple()
        setOnClickListener { project?.grade?.let { g -> g.overlay = id; if (g.overlayAmount < 0.05f) g.overlayAmount = 0.8f }; applyGrade(); val keep = gradeBefore; panelOpen = false; overlayPanel(); gradeBefore = keep }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) }
        work {
            val p = project ?: return@work
            val s0 = sample ?: p.clips.getOrNull(p.at(timeline?.time() ?: 0).first)?.let { c -> frameAt(c, c.startMs + 500, 180) }?.also { sample = it } ?: return@work
            val base = gradePreview(s0, p.grade).copy(Bitmap.Config.ARGB_8888, true)
            if (id != "none") {
                val ov = Overlays.draw(id, base.width, base.height, 0)
                android.graphics.Canvas(base).drawBitmap(ov, 0f, 0f, android.graphics.Paint().apply { alpha = 220 })
            }
            main.post { img.setImageBitmap(base) }
        }
    }

    // ---------------------------------------------------------------- frames

    /** Take a still: the frame at the playhead, full size, with its grade, into Pictures/Roll. */
    private fun takeStill() {
        val p = project ?: return
        if (p.clips.isEmpty()) return
        player?.pause()
        val t = timeline?.time() ?: 0L
        val (i, off) = p.at(t)
        val c = p.clips[i]
        if (c.still == "gap") { toast("Nothing on V1 there"); return }
        val src = c.startMs + c.srcAt(off)
        val g = p.gradeAt(t)
        glView.animate().alpha(0.2f).setDuration(70).withEndAction { glView.animate().alpha(1f).setDuration(160).start() }.start()   // a little shutter flash
        work {
            val full = frameAt(c, src, if (c.h > 0) minOf(c.h, 2160) else 1080, exact = true)
            if (full == null) { main.post { toast("Couldn't read that frame") }; return@work }
            val pic = gradePreview(full, g)
            val f = File(cacheDir, "still.jpg"); f.outputStream().use { pic.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            val name = "Roll_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
            val uri = Render.saveToGallery(this, f, name, "image/jpeg")
            main.post { toast(if (uri != null) "Still saved to Pictures/Roll · ${pic.width}×${pic.height}" else "Couldn't save the still") }
        }
    }

    private fun frameAt(c: Clip, ms: Long, h: Int, exact: Boolean = false): Bitmap? = try {
        val mr = MediaMetadataRetriever(); mr.setDataSource(this, Uri.parse(c.uri))
        val w = if (c.w > 0 && c.h > 0) h * c.w / c.h else h
        val b = mr.getScaledFrameAtTime(ms * 1000, if (exact) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, h); mr.release(); b
    } catch (e: Exception) { null }

    /** The grade applied to a small picture on the CPU (for look thumbnails and project covers). */
    private fun gradePreview(src: Bitmap, g: Grade): Bitmap {
        if (g.neutral) return src
        val lut = Looks.lut(g, store.lutDir); val n = Looks.SIZE - 1
        val w = src.width; val h = src.height
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val c = px[i]
            px[i] = lut[((c shr 16 and 255) * n + 127) / 255][((c shr 8 and 255) * n + 127) / 255][((c and 255) * n + 127) / 255]
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    // ================================================================ export

    private var exportView: View? = null
    private var exFormat = "video"
    private var exShort = 1080; private var exFps = 24; private var exQuality = 2
    private var gifW = 480; private var gifFps = 15; private var gifSecs = 6; private var gifLoop = "forever"
    private var stSquare = true; private var stFps = 30

    private fun openExport() {
        val p = project ?: return
        if (p.clips.isEmpty()) { toast("Add a clip first"); return }
        player?.pause()
        // the last export settings you used
        prefs().let { pr -> exFormat = pr.getString("exFormat", exFormat) ?: exFormat; exShort = pr.getInt("exShort", exShort); exFps = pr.getInt("exFps", exFps); exQuality = pr.getInt("exQuality", exQuality); exHevc = pr.getBoolean("exHevc", exHevc)
            gifW = pr.getInt("gifW", gifW); gifFps = pr.getInt("gifFps", gifFps); gifSecs = pr.getInt("gifSecs", gifSecs); gifLoop = pr.getString("gifLoop", gifLoop) ?: gifLoop
            stSquare = pr.getBoolean("stSquare", stSquare); stFps = pr.getInt("stFps", stFps) }
        val v = FrameLayout(this).apply { background = grain(); isClickable = true }
        exportView = v
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        renderExport()
    }

    private fun closeExport() { exportView?.let { root.removeView(it) }; exportView = null; exPreview = null }

    private var exPreview: Bitmap? = null

    private fun renderExport(status: String? = null, progress: Int = -1, result: File? = null, resultMime: String? = null, savedUri: Uri? = null) {
        val v = exportView as? FrameLayout ?: return
        val p = project ?: return
        v.removeAllViews()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, insetTop, 0, insetBottom) }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(4), dp(16), dp(4)) }
        top.addView(bare(R.drawable.i_back, null) { onBackPressed() })
        top.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(context.text("Export", 19f, C.TEXT, true))
            addView(context.text(p.name + " · " + fmt(p.lengthMs), 11.5f, C.SUB))
        })
        col.addView(top)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(10)) }
        // format cards
        val cards = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(Triple("video", "MP4", "Video" to "up to 4K"), Triple("gif", "GIF", "Animation" to "loops anywhere"), Triple("sticker", "WEBM", "Telegram" to "512 px · 3 s")).forEachIndexed { i, (k, big, sub) ->
            val on = exFormat == k
            cards.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(10), dp(14))
                background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Themes.alpha(C.TEXT, 0x22 / 255f)),
                    pill(if (on) Themes.alpha(C.AMBER, 0.12f) else C.SURF, dpf(18f), dp(if (on) 2 else 1), if (on) C.AMBER else Themes.alpha(C.TEXT, 0x14 / 255f)), pill(Color.WHITE, dpf(18f)))
                addView(context.text(big, 20f, if (on) C.AMBER else C.TEXT, true, mono = true))
                addView(context.text(sub.first, 13f, C.TEXT, true).apply { setPadding(0, dp(10), 0, 0) })
                addView(context.text(sub.second, 11f, C.SUB))
                setOnClickListener { if (exporting == null) { exFormat = k; renderExport() } }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        body.addView(cards)
        // preview of the frame under the playhead, in the export's shape
        val shape = when (exFormat) { "sticker" -> if (stSquare) 1f else Render.ratio(p); else -> Render.ratio(p) }
        val frame = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = pill(C.SURF, dpf(14f)) }
        val fh = dp(170); val fw = minOf(resources.displayMetrics.widthPixels - dp(36), (fh * shape).toInt())
        body.addView(FrameLayout(this).apply { addView(frame, FrameLayout.LayoutParams(fw, if (fw < (fh * shape).toInt()) (fw / shape).toInt() else fh, Gravity.CENTER)) },
            LinearLayout.LayoutParams(-1, fh).apply { topMargin = dp(16) })
        exPreview?.let { frame.setImageBitmap(it) } ?: work {
            val (ci, off) = p.at(timeline?.time() ?: 0)
            val c = p.clips.getOrNull(ci)
            val bm = c?.let { frameAt(it, it.startMs + it.srcAt(off), 480, exact = true) }?.let { gradePreview(it, p.grade) }
            main.post { exPreview = bm; frame.setImageBitmap(bm) }
        }
        /** A row of choices: a big value, a small line under it, and an amber bar under the chosen one. */
        fun dial(title: String, opts: List<Pair<String, String>>, sel: Int, pick: (Int) -> Unit) {
            body.addView(text(title.uppercase(), 11f, C.SUB, true).apply { letterSpacing = 0.14f; setPadding(dp(2), dp(22), 0, dp(4)) })
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            opts.forEachIndexed { i, (big, small) ->
                val on = i == sel
                r.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(6), dp(20), dp(6)); background = ripple()
                    addView(context.text(big, 20f, if (on) C.AMBER else C.TEXT, true).apply { maxLines = 1 }, LinearLayout.LayoutParams(-2, -2))
                    if (small.isNotEmpty()) addView(context.text(small, 11f, if (on) C.AMBER else C.SUB).apply { maxLines = 1; setPadding(0, dp(2), 0, 0) }, LinearLayout.LayoutParams(-2, -2))
                    addView(View(context).apply { background = pill(if (on) C.AMBER else 0, dpf(2f)) }, LinearLayout.LayoutParams(dp(24), dp(3)).apply { topMargin = dp(7) })
                    setOnClickListener { if (exporting == null) { pick(i); renderExport() } }
                }, LinearLayout.LayoutParams(-2, -2))
            }
            body.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r, FrameLayout.LayoutParams(-2, -2)) })
        }
        val t0 = timeline?.time() ?: 0L
        val chips: List<String>
        when (exFormat) {
            "gif" -> {
                dial("Width", listOf("320 px" to "small", "480 px" to "chats", "720 px" to "sharp"), listOf(320, 480, 720).indexOf(gifW)) { gifW = listOf(320, 480, 720)[it] }
                dial("Frame rate", listOf(12, 15, 24, 25, 30).map { "$it fps" to (if (it <= 15) "lighter" else "smoother") }, listOf(12, 15, 24, 25, 30).indexOf(gifFps)) { gifFps = listOf(12, 15, 24, 25, 30)[it] }
                dial("Length", listOf("3 s" to "from ${fmt(t0)}", "6 s" to "from ${fmt(t0)}", "10 s" to "from ${fmt(t0)}", "All" to fmt(p.lengthMs)), listOf(3, 6, 10, 0).indexOf(gifSecs)) { gifSecs = listOf(3, 6, 10, 0)[it] }
                dial("Loop", listOf("Forever" to "repeats", "Once" to "plays one time", "Bounce" to "forward, back"), listOf("forever", "once", "bounce").indexOf(gifLoop)) { gifLoop = listOf("forever", "once", "bounce")[it] }
                val (w, h) = gifSize(p); val secs = gifRange(p).let { (a, b) -> (b - a) / 1000f }
                chips = listOf("$w × $h", "%.1f s".format(secs), "≈ %.1f MB".format(w * h * gifFps * secs * 0.35f / 1_000_000f * (if (gifLoop == "bounce") 2 else 1)), "Pictures/Roll")
            }
            "sticker" -> {
                dial("Shape", listOf("Square" to "512 × 512", "Keep shape" to "512 on the long side"), if (stSquare) 0 else 1) { stSquare = it == 0 }
                dial("Frame rate", listOf(24, 25, 30).map { "$it fps" to "" }, listOf(24, 25, 30).indexOf(stFps)) { stFps = listOf(24, 25, 30)[it] }
                chips = listOf("VP9 · WEBM", "3 s from ${fmt(t0)}", "no sound", "≤ 256 KB")
            }
            else -> {
                fun dims(sh: Int) = Render.size(p, sh).let { (a, b) -> "$a × $b" }
                dial("Resolution", listOf("720p" to dims(720), "1080p" to dims(1080), "4K" to dims(2160)), listOf(720, 1080, 2160).indexOf(exShort)) { exShort = listOf(720, 1080, 2160)[it] }
                val rates = listOf(24, 25, 30, 50, 60)
                dial("Frame rate", listOf("film", "PAL video", "phone video", "smooth PAL", "smooth · sport").mapIndexed { k, n -> "${rates[k]} fps" to n }, rates.indexOf(exFps)) { exFps = rates[it] }
                if (hevcOk) dial("Codec", listOf("H.264" to "plays everywhere", "HEVC" to "half the size"), if (exHevc) 1 else 0) { exHevc = it == 1 }
                val (w, h) = Render.size(p, exShort)
                val mb = { q: Int -> val keep = exQuality; exQuality = q; val br = videoBitrate(w, h); exQuality = keep; "%.0f Mb/s · ≈ %d MB".format(br / 1_000_000f, (br / 8f * p.lengthMs / 1000f / 1_000_000f).toInt()) }
                dial("Quality", listOf("Small" to mb(0), "Balanced" to mb(1), "Best" to mb(2), "Master" to mb(3)), exQuality) { exQuality = it }
                chips = listOf(if (exHevc && hevcOk) "HEVC" else "H.264", "$exFps fps", "%.1f Mb/s".format(videoBitrate(w, h) / 1_000_000f), if (p.mute) "no sound" else "with sound", "saves to Movies/Roll")
            }
        }
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(20), 0, 0) }
        chips.forEach { c -> chipRow.addView(text(c, 11.5f, C.TEXT, mono = true).apply { setPadding(dp(10), dp(5), dp(10), dp(5)); background = pill(C.SURF, dpf(8f)) },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }) }
        body.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chipRow) })
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        // progress and the big button
        val foot = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(6), dp(18), dp(20)) }
        if (status != null) {
            foot.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(context.text(status, 12.5f, C.SUB), LinearLayout.LayoutParams(0, -2, 1f))
                if (progress >= 0) addView(context.text("$progress%", 12f, C.TEXT, mono = true))
            })
            if (progress >= 0) foot.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100; this.progress = progress; progressTintList = android.content.res.ColorStateList.valueOf(C.AMBER); progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Themes.alpha(C.TEXT, 0x22 / 255f))
            }, LinearLayout.LayoutParams(-1, dp(12)).apply { topMargin = dp(6); bottomMargin = dp(10) })
        }
        when {
            exporting != null -> foot.addView(cta("Cancel", R.drawable.i_close, false) { exporting?.cancel?.invoke(); exporting = null; renderExport("Cancelled") })
            result != null && resultMime != null -> foot.addView(cta(if (exFormat == "sticker") "Send to Telegram" else "Share", R.drawable.i_share, true) { shareFile(result, resultMime, savedUri) })
            else -> foot.addView(cta(when (exFormat) { "sticker" -> "Make sticker"; "gif" -> "Make GIF"; else -> "Export video" }, R.drawable.i_export, true) { startExport() })
        }
        col.addView(foot)
        v.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    /** The one big button: amber, full width. */
    private fun cta(label: String, icon: Int, filled: Boolean, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33000000),
            pill(if (filled) C.AMBER else C.SURF, dpf(28f)), pill(Color.WHITE, dpf(28f)))
        val fg = if (filled) C.ON else C.TEXT
        addView(ImageView(context).apply { setImageResource(icon); setColorFilter(fg) }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) })
        addView(context.text(label, 16.5f, fg, true))
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(56))
    }

    /** Bits per second for the picture: by size, frame rate and quality; HEVC needs about 60 % for the same look. */
    private fun videoBitrate(w: Int, h: Int) = (w.toLong() * h * exFps * floatArrayOf(0.06f, 0.1f, 0.16f, 0.26f)[exQuality.coerceIn(0, 3)] * (if (exHevc && hevcOk) 0.6f else 1f)).toInt().coerceIn(1_000_000, 120_000_000)
    private var exHevc = false
    /** Can this phone encode HEVC? */
    private val hevcOk by lazy { android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { it.isEncoder && it.supportedTypes.any { t -> t.equals(MimeTypes.VIDEO_H265, true) } } }

    private fun gifRange(p: Project): Pair<Long, Long> {
        val t0 = (timeline?.time() ?: 0L).coerceAtMost(maxOf(0, p.lengthMs - 500))
        return if (gifSecs == 0) 0L to p.lengthMs else t0 to minOf(p.lengthMs, t0 + gifSecs * 1000L)
    }
    private fun gifSize(p: Project): Pair<Int, Int> { val r = Render.ratio(p); return gifW to ((gifW / r).toInt() / 2 * 2) }

    private fun outDir() = File(cacheDir, "export").apply { mkdirs() }

    private var exDissolve: Map<String, Bitmap>? = null
    private var exSoundtrack: File? = null
    private fun startExport() {
        val p = project ?: return
        store.save(p)
        prefs().edit().putString("exFormat", exFormat).putInt("exShort", exShort).putInt("exFps", exFps).putInt("exQuality", exQuality).putBoolean("exHevc", exHevc)
            .putInt("gifW", gifW).putInt("gifFps", gifFps).putInt("gifSecs", gifSecs).putString("gifLoop", gifLoop).putBoolean("stSquare", stSquare).putInt("stFps", stFps).apply()
        if (exporting != null && exDissolve == null) return      // one export at a time
        if (exDissolve == null && p.clips.any { it.trans == "dissolve" }) {
            var gone = false
            exporting = Render.Job { gone = true }
            renderExport("Getting ready…", 0)
            val copy = Project.from(p.json())
            work {
                val m = Render.dissolveFrames(this, copy.clips)
                main.post { if (gone) return@post; exporting = null; exDissolve = m; startExport() }
            }
            return
        }
        val diss = exDissolve ?: emptyMap(); exDissolve = null
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val safe = p.name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "Roll" }
        try {
            when (exFormat) {
                "video" -> {
                    val (w, h) = Render.size(p, exShort)
                    val out = File(outDir(), "$safe-$stamp.mp4")
                    fun finished(err: String?, note: String?) {
                        exporting = null
                        android.util.Log.i("ROLLTEST", if (err != null) "export failed: $err" else "export ok ${out.path} ${out.length()} ${note ?: ""}")
                        if (err != null) renderExport("Couldn't export: $err")
                        else { val u = Render.saveToGallery(this, out, out.name, "video/mp4"); renderExport(note ?: "Saved to Movies/Roll", 100, out, "video/mp4", u) }
                    }
                    if (!p.mute) {
                        // the picture first (no sound), then Roll mixes every sound (clips, music, voiceovers) and puts them together
                        val pic = File(outDir(), "picture-$stamp.mp4")
                        val copy = Project.from(p.json())
                        exporting = Render.export(this, { lvl -> Render.composition(this, p, p.clips, w, h, exFps, false, store.lutDir, lvl, diss) },
                            pic, if (exHevc && hevcOk) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264, videoBitrate(w, h), { pr -> renderExport("Exporting the picture…", pr * 85 / 100) }) { err, _ ->
                            if (err != null) { finished(err, null); return@export }
                            renderExport("Mixing the sound…", 86)
                            work {
                                val e2 = try {
                                    val pcm = Mux.fullMix(this, copy) { pr -> main.post { if (exporting != null) renderExport("Mixing the sound…", 86 + pr * 8 / 100) } }
                                    Mux.join(pic, pcm, out) { pr -> main.post { if (exporting != null) renderExport("Putting it together…", 94 + pr * 6 / 100) } }
                                    null
                                } catch (e: Throwable) { Render.reason(e) }
                                pic.delete()
                                main.post { finished(e2, null) }
                            }
                        }
                    } else {
                        exporting = Render.export(this, { lvl -> Render.composition(this, p, p.clips, w, h, exFps, !p.mute, store.lutDir, lvl, diss) },
                            out, MimeTypes.VIDEO_H264, videoBitrate(w, h), { pr -> renderExport("Exporting…", pr) }) { err, note -> finished(err, note) }
                    }
                    renderExport("Exporting…", 0)
                }
                "gif" -> {
                    val (a, b) = gifRange(p); val (w, h) = gifSize(p)
                    val tmp = File(outDir(), "gif-src.mp4"); val out = File(outDir(), "$safe-$stamp.gif")
                    exporting = Render.export(this, { lvl -> Render.composition(this, p, Render.range(p, a, b), w, h, gifFps, false, store.lutDir, lvl, diss, a) },
                        tmp, MimeTypes.VIDEO_H264, 6_000_000, { pr -> renderExport("Rendering frames…", pr / 2) }) { err, _ ->
                        if (err != null) { exporting = null; renderExport("Couldn't export: $err"); return@export }
                        renderExport("Making the GIF…", 50)
                        work {
                            val ok = try { Render.gif(tmp, out, gifFps, gifLoop) { pr -> main.post { if (exporting != null) renderExport("Making the GIF…", 50 + pr / 2) } }; true } catch (e: Exception) { false }
                            main.post {
                                exporting = null
                                if (!ok) renderExport("Couldn't make the GIF")
                                else { val u = Render.saveToGallery(this, out, out.name, "image/gif"); renderExport("Saved to Pictures/Roll · ${out.length() / 1024} KB", 100, out, "image/gif", u) }
                            }
                        }
                    }
                    renderExport("Rendering frames…", 0)
                }
                else -> {
                    val t0 = (timeline?.time() ?: 0L).coerceAtMost(maxOf(0, p.lengthMs - 500))
                    val r = Render.ratio(p)
                    val (w, h) = if (stSquare) 512 to 512 else if (r >= 1) 512 to ((512 / r).toInt() / 2 * 2) else ((512 * r).toInt() / 2 * 2) to 512
                    val tmp = File(outDir(), "sticker-src.mp4"); val out = File(outDir(), "$safe-$stamp.webm")
                    exporting = Render.export(this, { lvl -> Render.composition(this, p, Render.range(p, t0, minOf(p.lengthMs, t0 + 2990)), w, h, stFps, false, store.lutDir, lvl, diss, t0) },
                        tmp, MimeTypes.VIDEO_H264, 8_000_000, { pr -> renderExport("Rendering…", pr / 2) }) { err, _ ->
                        if (err != null) { exporting = null; renderExport("Couldn't export: $err"); return@export }
                        renderExport("Encoding VP9…", 60)
                        work {
                            var rate = 650_000; var ok = false; var tries = 0
                            while (tries++ < 6) {
                                ok = try { Render.webm(tmp, out, rate) } catch (e: Exception) { false }
                                if (!ok || out.length() <= 256 * 1024) break
                                rate = (rate * 0.68f).toInt()
                                main.post { if (exporting != null) renderExport("Making it smaller…", 70 + tries * 4) }
                            }
                            main.post {
                                exporting = null
                                when {
                                    !ok -> renderExport("This phone can't encode VP9 video, which Telegram needs")
                                    out.length() > 256 * 1024 -> renderExport("Couldn't get it under 256 KB · try a calmer part")
                                    else -> { val u = Render.saveToGallery(this, out, out.name, "video/webm"); renderExport("Sticker ready · ${out.length() / 1024} KB of 256 KB", 100, out, "video/webm", u) }
                                }
                            }
                        }
                    }
                    renderExport("Rendering…", 0)
                }
            }
        } catch (e: Exception) { exporting = null; renderExport("Couldn't start: ${e.message}") }
    }

    private fun shareFile(f: File, mime: String, saved: Uri?) {
        // copy into the share folder so only the chosen app can read it
        ShareProvider.clean(this, 3_600_000L)
        val dir = File(File(cacheDir, "share"), java.util.UUID.randomUUID().toString()).apply { mkdirs() }
        val copy = File(dir, f.name); f.copyTo(copy, true)
        val uri = Uri.parse("content://${ShareProvider.AUTHORITY}/${dir.name}/${Uri.encode(copy.name)}")
        val i = Intent(Intent.ACTION_SEND).apply { type = mime; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        if (exFormat == "sticker") {
            val tg = listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram").firstOrNull { pkg ->
                try { packageManager.getPackageInfo(pkg, 0); true } catch (e: Exception) { false }
            }
            if (tg != null) { try { startActivity(Intent(i).setPackage(tg)); return } catch (e: Exception) {} }
        }
        startActivity(Intent.createChooser(i, "Share"))
        @Suppress("UNUSED_VARIABLE") val unused = saved
    }
}
