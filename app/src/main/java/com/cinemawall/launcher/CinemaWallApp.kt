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
        prefs = Prefs(this)
        iptv = IptvRepository(this, prefs, scope)
        apps = AppRepository(this, scope)
        remote = RemoteControl(this, prefs, iptv, scope)
        iptv.start()
        apps.reload()
        remote.start()
    }

    companion object {
        lateinit var instance: CinemaWallApp
            private set
    }
}
