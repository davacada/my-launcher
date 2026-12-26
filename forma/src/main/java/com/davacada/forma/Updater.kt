package com.davacada.forma

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates Forma from the app's GitHub releases: finds the newest build, downloads roll.apk
 * and hands it to Android's installer (which asks you to confirm). Updates install over the
 * old version because every build is signed with the same key.
 */
class Updater(private val a: Activity, private val onState: () -> Unit) {
    enum class Step { IDLE, CHECKING, LATEST, AVAILABLE, DOWNLOADING, INSTALLING, FAILED }
    var step = Step.IDLE; private set
    var message = ""; private set
    var newBuild = 0; private set
    var progress = 0f; private set
    private var apkUrl = ""
    private val main = Handler(Looper.getMainLooper())

    val installed: Long get() = try {
        val pi = a.packageManager.getPackageInfo(a.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    } catch (e: Exception) { 0L }

    val versionName: String get() = try { a.packageManager.getPackageInfo(a.packageName, 0).versionName ?: "" } catch (e: Exception) { "" }

    private fun set(s: Step, m: String) { step = s; message = m; main.post(onState) }

    fun check() {
        if (step == Step.CHECKING || step == Step.DOWNLOADING) return
        set(Step.CHECKING, "Checking…")
        Thread {
            try {
                val c = URL(LATEST).openConnection() as HttpURLConnection
                c.setRequestProperty("Accept", "application/vnd.github+json"); c.connectTimeout = 10000; c.readTimeout = 15000
                if (c.responseCode != 200) throw Exception("GitHub answered ${c.responseCode}")
                val j = JSONObject(c.inputStream.bufferedReader().readText())
                val build = j.optString("tag_name").substringAfter("build-").toIntOrNull() ?: throw Exception("No build number")
                val assets = j.getJSONArray("assets")
                var url = ""
                for (i in 0 until assets.length()) assets.getJSONObject(i).let { if (it.optString("name") == "forma.apk") url = it.optString("browser_download_url") }
                if (url.isEmpty()) throw Exception("The newest build has no Forma")
                newBuild = build; apkUrl = url
                if (build > installed) set(Step.AVAILABLE, "Build $build is ready")
                else set(Step.LATEST, "You have the newest version")
            } catch (e: Exception) { set(Step.FAILED, "Couldn't check: ${e.message ?: "no connection"}") }
        }.start()
    }

    /** Download and install. Asks for "install unknown apps" first if Forma doesn't have it yet. */
    fun install() {
        if (step != Step.AVAILABLE && step != Step.FAILED) return
        if (apkUrl.isEmpty()) { check(); return }
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            set(Step.AVAILABLE, "Allow Forma to install updates, then tap again")
            a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
            return
        }
        progress = 0f; set(Step.DOWNLOADING, "Downloading…")
        Thread {
            try {
                val f = File(a.cacheDir, "forma-update.apk")
                var c = URL(apkUrl).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = true; c.connectTimeout = 15000; c.readTimeout = 30000
                // GitHub sends the file from another address; follow it by hand to be safe
                var hops = 0
                while (c.responseCode in 300..399 && hops++ < 5) {
                    val next = c.getHeaderField("Location"); c.disconnect()
                    c = URL(next).openConnection() as HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 30000
                }
                if (c.responseCode != 200) throw Exception("download failed (${c.responseCode})")
                val total = c.contentLengthLong
                c.inputStream.use { inp -> f.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024); var got = 0L; var last = 0L
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        out.write(buf, 0, n); got += n
                        if (total > 0 && System.currentTimeMillis() - last > 150) { last = System.currentTimeMillis(); progress = got.toFloat() / total; set(Step.DOWNLOADING, "Downloading ${(progress * 100).toInt()}%") }
                    }
                } }
                set(Step.INSTALLING, "Installing…")
                val pi = a.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(a.packageName)
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val id = pi.createSession(params)
                pi.openSession(id).use { s ->
                    s.openWrite("forma.apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; s.fsync(out) }
                    val back = Intent(a, FormaActivity::class.java).setAction(ACTION_INSTALLED).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    s.commit(PendingIntent.getActivity(a, 7, back, flags).intentSender)
                }
            } catch (e: Exception) { set(Step.FAILED, "Update failed: ${e.message ?: e.javaClass.simpleName}") }
        }.start()
    }

    /** Android tells us how the install went; if it needs you to confirm, show its screen. */
    fun onResult(i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); a.startActivity(confirm) }
                set(Step.INSTALLING, "Confirm the update…")
            }
            PackageInstaller.STATUS_SUCCESS -> set(Step.LATEST, "Updated ✓")
            else -> set(Step.FAILED, "Update cancelled" + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.let { ": $it" } ?: ""))
        }
    }

    companion object {
        const val LATEST = "https://api.github.com/repos/davacada/my-launcher/releases/latest"
        const val ACTION_INSTALLED = "com.davacada.forma.INSTALLED"
    }
}
