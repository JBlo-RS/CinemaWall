package com.cinemawall.launcher

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import com.cinemawall.launcher.data.AiConcierge
import com.cinemawall.launcher.data.AppRepository
import com.cinemawall.launcher.data.AppUpdater
import com.cinemawall.launcher.data.IptvRepository
import com.cinemawall.launcher.data.Prefs
import com.cinemawall.launcher.data.RemoteControl
import com.cinemawall.launcher.data.Top10Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers

class CinemaWallApp : Application(), ImageLoaderFactory {

    /**
     * Posters and logos. Before Android 8 (Fire OS 6) decoded pictures count
     * against the app's own memory limit, so the cache there is kept small and
     * pictures use 16-bit colour; newer sticks keep them outside that limit.
     */
    override fun newImageLoader(): ImageLoader {
        val old = Build.VERSION.SDK_INT < Build.VERSION_CODES.O
        return ImageLoader.Builder(this)
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(if (old) 0.08 else 0.15).build() }
            .allowRgb565(old)
            .build()
    }

    lateinit var prefs: Prefs
        private set
    lateinit var iptv: IptvRepository
        private set
    lateinit var apps: AppRepository
        private set
    lateinit var remote: RemoteControl
        private set
    lateinit var ai: AiConcierge
        private set
    lateinit var top10: Top10Store
        private set
    lateinit var updater: AppUpdater
        private set

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Keep the details of a crash so they can be read in Settings › About.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val time = java.text.SimpleDateFormat("d MMM yyyy HH:mm:ss", java.util.Locale.UK).format(java.util.Date())
                java.io.File(filesDir, CRASH_FILE).writeText(
                    "Cinema Wall ${BuildConfig.VERSION_NAME} crashed on $time\n\n" +
                        com.cinemawall.launcher.data.CrashGuard.redact(android.util.Log.getStackTraceString(error))
                )
            } catch (_: Exception) {
            }
            try { com.cinemawall.launcher.data.CrashGuard.record(this) } catch (_: Exception) {}
            previous?.uncaughtException(thread, error)
        }
        prefs = Prefs(this)
        iptv = IptvRepository(this, prefs, scope)
        apps = AppRepository(this, scope)
        remote = RemoteControl(this, prefs, iptv, scope)
        ai = AiConcierge(prefs, iptv)
        top10 = Top10Store(this, prefs, iptv, scope)
        updater = AppUpdater(this, scope)
        iptv.start()
        apps.reload()
        remote.start()
        top10.refreshIfStale()
        updater.checkForUpdates()
    }

    companion object {
        const val CRASH_FILE = "last_crash.txt"
        lateinit var instance: CinemaWallApp
            private set
    }
}
