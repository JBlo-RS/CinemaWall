package com.cinemawall.launcher.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.cinemawall.launcher.service.HomeButtonService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** The apps installed on the stick, with their real icons. */
class AppRepository(private val context: Context, private val scope: CoroutineScope) {

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps

    fun reload() {
        scope.launch(Dispatchers.IO) {
            _apps.value = try { query() } catch (_: Exception) { _apps.value }
        }
    }

    private fun query(): List<AppEntry> {
        val pm = context.packageManager
        val found = LinkedHashMap<String, Pair<ResolveInfo, String>>()
        val categories = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
        for (cat in categories) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(cat)
            @Suppress("DEPRECATION")
            val list = pm.queryIntentActivities(intent, 0)
            for (ri in list) {
                val pkg = ri.activityInfo.packageName
                if (pkg == context.packageName) continue
                if (!found.containsKey(pkg)) found[pkg] = ri to cat
            }
        }
        return found.values.map { (ri, cat) ->
            val ai = ri.activityInfo
            val icon = try {
                ri.loadIcon(pm)?.toBitmap(160, 160)?.asImageBitmap()
            } catch (_: Exception) { null }
            val banner = try {
                (ai.loadBanner(pm) ?: ai.applicationInfo.loadBanner(pm))?.toBitmap(320, 180)?.asImageBitmap()
            } catch (_: Exception) { null }
            AppEntry(
                packageName = ai.packageName,
                label = ri.loadLabel(pm)?.toString() ?: ai.packageName,
                icon = icon,
                banner = banner,
                launchIntent = Intent(Intent.ACTION_MAIN)
                    .addCategory(cat)
                    .setClassName(ai.packageName, ai.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            )
        }.sortedBy { it.label.lowercase() }
    }

    fun launch(app: AppEntry) {
        try {
            context.startActivity(app.launchIntent)
        } catch (_: Exception) {
            context.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try { context.startActivity(it) } catch (_: Exception) {}
            }
        }
    }

    fun openAppInfo(pkg: String) {
        HomeButtonService.inSystemSettings = true
        val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(i) } catch (_: Exception) {
            HomeButtonService.inSystemSettings = false
        }
    }

    fun openSystemSettings() {
        HomeButtonService.inSystemSettings = true
        val pm = context.packageManager
        // On Fire TV, ACTION_SETTINGS resolves to com.amazon.tv.launcher.ui.SettingsActivity,
        // which bounces CATEGORY_HOME right back to Cinema Wall when it is the default launcher.
        // Launch standalone Fire TV settings screens directly instead.
        val candidates = ArrayList<Intent>()
        candidates += Intent(Intent.ACTION_MAIN).setClassName("com.amazon.tv.settings.v2", "com.amazon.tv.settings.v2.tv.device.DeviceActivity")
        candidates += Intent(Intent.ACTION_MAIN).setClassName("com.amazon.tv.settings.v2", "com.amazon.tv.settings.v2.hud.HudActivity")
        candidates += Intent(Intent.ACTION_MAIN).setClassName("com.amazon.tv.settings.v2", "com.amazon.tv.settings.v2.tv.applications.ApplicationsActivity")
        val stdSettings = Intent(Settings.ACTION_SETTINGS)
        val resolvedPkg = try { pm.resolveActivity(stdSettings, 0)?.activityInfo?.packageName } catch (_: Exception) { null }
        if (resolvedPkg != null && resolvedPkg !in HomeButtonService.AMAZON_HOME) {
            candidates += stdSettings
        }
        candidates += Intent(Intent.ACTION_MAIN).setClassName("com.android.settings", "com.android.settings.Settings")
        candidates += Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)

        for (raw in candidates) {
            val i = Intent(raw).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(i)
                return
            } catch (_: Exception) {
            }
        }
        HomeButtonService.inSystemSettings = false
    }

    fun openFireTvAppsSettings() {
        HomeButtonService.inSystemSettings = true
        val candidates = listOf(
            Intent(Intent.ACTION_MAIN).setClassName("com.amazon.tv.settings.v2", "com.amazon.tv.settings.v2.tv.applications.ApplicationsActivity"),
            Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS),
        )
        for (raw in candidates) {
            try {
                context.startActivity(Intent(raw).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
        openSystemSettings()
    }

    fun isInstalled(pkg: String): Boolean = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}
