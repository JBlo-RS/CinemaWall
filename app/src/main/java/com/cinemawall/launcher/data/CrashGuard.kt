package com.cinemawall.launcher.data

import android.content.Context

/**
 * Remembers recent crashes so the Home button helper can stand down if Cinema
 * Wall keeps crashing. Otherwise every return to Amazon's home screen would
 * relaunch a crashing app, and you'd never reach the Fire TV settings to fix it.
 */
object CrashGuard {
    private const val FILE = "cinemawall_crashes"
    private const val KEY = "times"

    /** This many crashes within [WINDOW_MS] counts as a crash loop. */
    const val LIMIT = 3
    const val WINDOW_MS = 2 * 60_000L

    fun isLooping(times: List<Long>, now: Long): Boolean =
        times.count { now - it in 0..WINDOW_MS } >= LIMIT

    /** Called from the crash handler, so written synchronously. */
    fun record(context: Context, now: Long = System.currentTimeMillis()) {
        val sp = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val times = read(context).filter { now - it in 0..WINDOW_MS } + now
        sp.edit().putString(KEY, times.joinToString(",")).commit()
    }

    fun recentlyLooping(context: Context, now: Long = System.currentTimeMillis()): Boolean =
        isLooping(read(context), now)

    private fun read(context: Context): List<Long> =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
            .split(',').mapNotNull { it.toLongOrNull() }

    /** Takes logins and tokens out of text such as a crash report. */
    fun redact(text: String): String =
        text.replace(Regex("""(?i)\b(password|pass|username|user|token|key)=[^&\s"']+"""), "$1=…")
            .replace(Regex("""(?i)/(live|movie|series|timeshift)/[^/\s]+/[^/\s]+/"""), "/$1/…/…/")
            .replace(Regex("""AIza[0-9A-Za-z_-]{20,}"""), "AIza…")
}
