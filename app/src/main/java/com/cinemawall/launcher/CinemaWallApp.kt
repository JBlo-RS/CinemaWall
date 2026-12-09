package com.cinemawall.launcher

import android.app.Application
import com.cinemawall.launcher.data.AppRepository
import com.cinemawall.launcher.data.IptvRepository
import com.cinemawall.launcher.data.Prefs
import com.cinemawall.launcher.data.RemoteControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers

class CinemaWallApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var iptv: IptvRepository
        private set
    lateinit var apps: AppRepository
        private set
    lateinit var remote: RemoteControl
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
        iptv.start()
        apps.reload()
        remote.start()
    }

    companion object {
        const val CRASH_FILE = "last_crash.txt"
        lateinit var instance: CinemaWallApp
            private set
    }
}
