package com.x1npar1.yasar.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.x1npar1.yasar.BuildConfig
import com.x1npar1.yasar.core.EmergencyStop
import com.x1npar1.yasar.core.log.YasarLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Self-updater that follows GitHub Releases of the public repo. A newer release's APK is downloaded, its
 * signing certificate is checked against ours (a tampered or foreign APK is never installed), and it is
 * installed through [PackageInstaller]. Once YAŞAR is the installer of record (after the first self-update),
 * Android 12+ installs later updates without a prompt; before that Android shows one confirmation.
 */
object AppUpdater {
    sealed interface State {
        data object Idle : State

        data object Checking : State

        data object UpToDate : State

        data class Available(val version: String, val notes: String) : State

        data class Downloading(val version: String, val percent: Int) : State

        data class Installing(val version: String) : State

        /** The one-time "install unknown apps" permission is missing. */
        data class NeedsPermission(val version: String) : State

        data class Failed(val message: String) : State
    }

    private const val LATEST_URL = "https://api.github.com/repos/X1NPAR1/yasar/releases/latest"
    const val CHECK_INTERVAL_MS = 6 * 3600_000L
    private const val PERMISSION_POLL_MS = 5_000L
    private const val USER_AGENT = "YASAR-Android-Updater"
    private const val ACTION_STATUS = "com.x1npar1.yasar.update.STATUS"

    private val http =
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = mutableState.asStateFlow()

    private data class Release(val version: String, val notes: String, val apkUrl: String)

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun permissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Checks GitHub and, when [install] is true, downloads and installs a newer release. */
    suspend fun run(
        context: Context,
        install: Boolean,
    ) = mutex.withLock {
        mutableState.value = State.Checking
        val release =
            runCatching { fetchLatest() }.recoverCatching { fetchLatestViaRedirect() }.getOrElse {
                YasarLog.w("Update", "check failed: ${it.message}")
                mutableState.value = State.Failed("Güncelleme kontrol edilemedi (${it.message ?: "bağlantı hatası"}). Daha sonra tekrar denenecek.")
                return@withLock
            }
        if (release == null || compareVersions(release.version, BuildConfig.VERSION_NAME) <= 0) {
            mutableState.value = State.UpToDate
            return@withLock
        }
        mutableState.value = State.Available(release.version, release.notes)
        if (!install) return@withLock
        if (!canInstall(context)) {
            mutableState.value = State.NeedsPermission(release.version)
            return@withLock
        }
        // Never replace the app in the middle of a phone task.
        if (EmergencyStop.agentRunning.value) EmergencyStop.agentRunning.first { !it }
        runCatching {
            val apk = download(context, release)
            verifySignature(context, apk)
            mutableState.value = State.Installing(release.version)
            installApk(context, apk)
        }.onFailure {
            YasarLog.w("Update", "install failed: ${it.message}")
            mutableState.value = State.Failed(it.message ?: "Güncelleme kurulamadı")
        }
    }

    /** Periodic background loop; the voice foreground service keeps the process alive. */
    suspend fun loop(context: Context) {
        delay(30_000)
        while (true) {
            run(context, install = true)
            // Waiting for the one-time install permission: install as soon as the user grants it.
            var waited = 0L
            while (state.value is State.NeedsPermission && waited < CHECK_INTERVAL_MS) {
                delay(PERMISSION_POLL_MS)
                waited += PERMISSION_POLL_MS
                if (canInstall(context)) run(context, install = true)
            }
            if (waited < CHECK_INTERVAL_MS) delay(CHECK_INTERVAL_MS)
        }
    }

    /**
     * Fallback that does not use the GitHub API (60 requests/hour per IP, often exhausted behind mobile carrier NAT):
     * github.com/.../releases/latest redirects to .../tag/vX.Y.Z and the asset name follows our build naming.
     */
    private suspend fun fetchLatestViaRedirect(): Release? =
        withContext(Dispatchers.IO) {
            val client = http.newBuilder().followRedirects(false).build()
            val req = Request.Builder().url("https://github.com/X1NPAR1/yasar/releases/latest").header("User-Agent", USER_AGENT).build()
            client.newCall(req).execute().use { resp ->
                val location = resp.header("Location") ?: error("HTTP ${resp.code}")
                val tag = location.substringAfterLast("/tag/", "").ifEmpty { return@withContext null }
                val version = tag.removePrefix("v")
                Release(version, "", "https://github.com/X1NPAR1/yasar/releases/download/$tag/yasar-v$version-release.apk")
            }
        }

    private suspend fun fetchLatest(): Release? =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(LATEST_URL).header("Accept", "application/vnd.github+json").header("User-Agent", USER_AGENT).build()
            http.newCall(req).execute().use { resp ->
                if (resp.code == 404) return@withContext null
                check(resp.isSuccessful) { "HTTP ${resp.code}" }
                val json = JSONObject(resp.body!!.string())
                if (json.optBoolean("draft") || json.optBoolean("prerelease")) return@withContext null
                val assets = json.getJSONArray("assets")
                val apk =
                    (0 until assets.length()).map { assets.getJSONObject(it) }
                        .filter { it.getString("name").endsWith(".apk") }
                        .sortedByDescending { it.getString("name").contains("release") }
                        .firstOrNull() ?: return@withContext null
                Release(
                    version = json.getString("tag_name").removePrefix("v"),
                    notes = json.optString("body"),
                    apkUrl = apk.getString("browser_download_url"),
                )
            }
        }

    private suspend fun download(
        context: Context,
        release: Release,
    ): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
            val out = File(dir, "yasar-${release.version}.apk")
            http.newCall(Request.Builder().url(release.apkUrl).header("User-Agent", USER_AGENT).build()).execute().use { resp ->
                check(resp.isSuccessful) { "İndirme hatası (HTTP ${resp.code})" }
                val body = resp.body!!
                val total = body.contentLength()
                body.byteStream().use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastPct = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            val pct = if (total > 0) (done * 100 / total).toInt() else 0
                            if (pct != lastPct) {
                                lastPct = pct
                                mutableState.value = State.Downloading(release.version, pct)
                            }
                        }
                    }
                }
            }
            out
        }

    private fun verifySignature(
        context: Context,
        apk: File,
    ) {
        val pm = context.packageManager
        val archive =
            checkNotNull(packageInfo(pm, apk.path, archive = true)) { "İndirilen dosya geçerli bir APK değil" }
        check(archive.packageName == context.packageName) { "APK başka bir uygulamaya ait" }
        val mine = packageInfo(pm, context.packageName, archive = false)
        val ours = mine?.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
        val theirs = archive.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
        check(ours.isNotEmpty() && ours == theirs) { "İmza eşleşmiyor, güncelleme reddedildi" }
    }

    @Suppress("DEPRECATION")
    private fun packageInfo(
        pm: PackageManager,
        target: String,
        archive: Boolean,
    ): PackageInfo? {
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        return if (Build.VERSION.SDK_INT >= 33) {
            val f = PackageManager.PackageInfoFlags.of(flags.toLong())
            if (archive) pm.getPackageArchiveInfo(target, f) else pm.getPackageInfo(target, f)
        } else {
            if (archive) pm.getPackageArchiveInfo(target, flags) else pm.getPackageInfo(target, flags)
        }
    }

    private fun installApk(
        context: Context,
        apk: File,
    ) {
        val installer = context.packageManager.packageInstaller
        val params =
            PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                if (Build.VERSION.SDK_INT >= 34) setRequestUpdateOwnership(true)
            }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val intent = Intent(ACTION_STATUS).setPackage(context.packageName)
            val pi = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(pi.intentSender)
        }
    }

    internal fun onStatus(
        context: Context,
        intent: Intent,
    ) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> mutableState.value = State.UpToDate
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                YasarLog.w("Update", "install status $status: $msg")
                mutableState.value = State.Failed("Kurulum tamamlanamadı")
            }
        }
    }

    /** Compares dotted numeric versions, e.g. "1.0.10" > "1.0.9". */
    fun compareVersions(
        a: String,
        b: String,
    ): Int {
        val pa = a.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val c = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }
}

class UpdateStatusReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) = AppUpdater.onStatus(context, intent)
}
