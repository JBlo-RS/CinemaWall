package com.cinemawall.launcher.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.cinemawall.launcher.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class UpdateState(
    val available: Boolean = false,
    val versionName: String = "",
    val versionCode: Int = 0,
    val sizeBytes: Long = 0L,
    val checkingNow: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val readyFile: File? = null,
    val dismissed: Boolean = false,
    val statusNote: String? = null,
    val error: String? = null,
)

/**
 * Checks GitHub Releases (`JBlo-RS/CinemaWall` `latest` release) for a newer
 * signed CinemaWall APK, auto-downloads it cleanly into `cacheDir/updates/`,
 * and launches Android's in-place package installer when the user taps Install.
 */
class AppUpdater(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state

    @Volatile private var checking = false
    @Volatile private var lastCheckedAt = 0L

    fun dismiss() {
        _state.value = _state.value.copy(dismissed = true)
    }

    /** Background check on activity resume (throttled to once every 30 minutes). */
    fun checkIfDue() {
        if (System.currentTimeMillis() - lastCheckedAt < 30 * 60_000L) return
        checkForUpdates(manual = false)
    }

    fun checkForUpdates(manual: Boolean = false) {
        if (checking) return
        checking = true
        lastCheckedAt = System.currentTimeMillis()
        if (manual) {
            _state.value = _state.value.copy(checkingNow = true, dismissed = false, error = null, statusNote = "Checking GitHub…")
        }
        scope.launch(Dispatchers.IO) {
            try {
                // Clean up any old APKs matching our already-installed version
                updatesDir.listFiles()?.forEach { f ->
                    if (f.name.endsWith(".part")) f.delete()
                }

                val req = Request.Builder()
                    .url(RELEASE_API)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "CinemaWall/${BuildConfig.VERSION_NAME}")
                    .build()

                val relJson = http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@launch
                    resp.body?.string().orEmpty()
                }
                val root = JSONObject(relJson)
                val body = root.optString("body")
                val name = root.optString("name")
                var remoteCode = Regex("""versionCode\s*=\s*(\d+)""").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                var remoteName = Regex("""versionName\s*=\s*([^\s]+)""").find(body)?.groupValues?.get(1)?.trim()
                    ?: Regex("""(\d+\.\d+\.\d+)""").find(name)?.groupValues?.get(1)
                    ?: ""

                // Fallback when the `latest` release title/body doesn't embed version tags:
                // read versionCode / versionName from main's app/build.gradle.kts.
                if (remoteCode == 0) {
                    try {
                        val gradleReq = Request.Builder()
                            .url(GRADLE_VERSION_URL)
                            .header("User-Agent", "CinemaWall/${BuildConfig.VERSION_NAME}")
                            .build()
                        val gradleText = http.newCall(gradleReq).execute().use { r ->
                            if (r.isSuccessful) r.body?.string().orEmpty() else ""
                        }
                        remoteCode = Regex("""versionCode\s*=\s*(\d+)""").find(gradleText)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                        if (remoteName.isBlank()) {
                            remoteName = Regex("""versionName\s*=\s*"([^"]+)"""").find(gradleText)?.groupValues?.get(1).orEmpty()
                        }
                    } catch (_: Exception) {
                    }
                }

                val isNewer = when {
                    remoteCode > 0 -> remoteCode > BuildConfig.VERSION_CODE
                    remoteName.isNotEmpty() -> compareVersions(remoteName, BuildConfig.VERSION_NAME) > 0
                    else -> false
                }
                if (!isNewer) {
                    updatesDir.listFiles()?.forEach { it.delete() }
                    _state.value = UpdateState(
                        statusNote = if (manual) "You're on the latest version (${BuildConfig.VERSION_NAME})." else null,
                    )
                    return@launch
                }

                val assets = root.optJSONArray("assets") ?: return@launch
                var apkUrl = ""
                var apkSize = 0L
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    if (a.optString("name").equals("CinemaWall.apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url")
                        apkSize = a.optLong("size", 0L)
                        break
                    }
                }
                if (apkUrl.isBlank()) return@launch

                val label = remoteName.ifBlank { "build $remoteCode" }
                val targetFile = File(updatesDir, "CinemaWall-$label-$remoteCode.apk")
                if (targetFile.exists() && (apkSize <= 0L || targetFile.length() == apkSize)) {
                    _state.value = UpdateState(
                        available = true,
                        versionName = label,
                        versionCode = remoteCode,
                        sizeBytes = targetFile.length(),
                        downloading = false,
                        progress = 1f,
                        readyFile = targetFile,
                        dismissed = false,
                    )
                    return@launch
                }

                _state.value = UpdateState(
                    available = true,
                    versionName = label,
                    versionCode = remoteCode,
                    sizeBytes = apkSize,
                    downloading = true,
                    progress = 0f,
                    dismissed = false,
                )

                val part = File(updatesDir, "${targetFile.name}.part")
                val dlReq = Request.Builder()
                    .url(apkUrl)
                    .header("User-Agent", "CinemaWall/${BuildConfig.VERSION_NAME}")
                    .build()
                http.newCall(dlReq).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("Download HTTP ${resp.code}")
                    val bodyStream = resp.body?.byteStream() ?: throw IllegalStateException("Empty download")
                    val total = resp.body?.contentLength()?.takeIf { it > 0 } ?: apkSize
                    var readTotal = 0L
                    var lastEmit = 0L
                    FileOutputStream(part).use { out ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = bodyStream.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            readTotal += n
                            val now = System.currentTimeMillis()
                            if (total > 0 && now - lastEmit > 250) {
                                lastEmit = now
                                _state.value = _state.value.copy(
                                    progress = (readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                    sizeBytes = total,
                                )
                            }
                        }
                    }
                    if (apkSize > 0 && readTotal != apkSize) {
                        part.delete()
                        throw IllegalStateException("Incomplete download")
                    }
                }
                updatesDir.listFiles()?.forEach { f ->
                    if (f != part && f.name.endsWith(".apk")) f.delete()
                }
                if (targetFile.exists()) targetFile.delete()
                part.renameTo(targetFile)

                // Verify the downloaded APK really is newer (prevents prompting while CI is still building).
                @Suppress("DEPRECATION")
                val pkgInfo = context.packageManager.getPackageArchiveInfo(targetFile.absolutePath, 0)
                val apkCode = if (pkgInfo != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode.toInt()
                    else @Suppress("DEPRECATION") pkgInfo.versionCode
                } else remoteCode
                val apkName = pkgInfo?.versionName?.takeIf { it.isNotBlank() } ?: label
                if (apkCode <= BuildConfig.VERSION_CODE) {
                    targetFile.delete()
                    _state.value = UpdateState(
                        statusNote = if (manual) "Update is still building on GitHub — try again in a minute." else null,
                    )
                    return@launch
                }

                _state.value = UpdateState(
                    available = true,
                    versionName = apkName,
                    versionCode = apkCode,
                    sizeBytes = targetFile.length(),
                    downloading = false,
                    progress = 1f,
                    readyFile = targetFile,
                    dismissed = false,
                )
            } catch (e: Exception) {
                if (_state.value.available || manual) {
                    _state.value = _state.value.copy(checkingNow = false, downloading = false, error = "Update check failed")
                }
            } finally {
                checking = false
                if (_state.value.checkingNow) _state.value = _state.value.copy(checkingNow = false)
            }
        }
    }

    /** Launches Android's system package installer in place (keeps saved IPTV login intact). */
    fun installReadyApk(activityContext: Context): Boolean {
        val apk = _state.value.readyFile?.takeIf { it.exists() } ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !activityContext.packageManager.canRequestPackageInstalls()
            ) {
                val settings = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activityContext.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                activityContext.startActivity(settings)
                return false
            }
            val uri = FileProvider.getUriForFile(
                activityContext,
                "${activityContext.packageName}.fileprovider",
                apk,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val RELEASE_API = "https://api.github.com/repos/JBlo-RS/CinemaWall/releases/tags/latest"
        private const val GRADLE_VERSION_URL = "https://raw.githubusercontent.com/JBlo-RS/CinemaWall/main/app/build.gradle.kts"

        fun compareVersions(a: String, b: String): Int {
            val pa = a.trim().removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
            val pb = b.trim().removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
            val max = maxOf(pa.size, pb.size)
            for (i in 0 until max) {
                val da = pa.getOrElse(i) { 0 }
                val db = pb.getOrElse(i) { 0 }
                if (da != db) return da.compareTo(db)
            }
            return 0
        }
    }
}
