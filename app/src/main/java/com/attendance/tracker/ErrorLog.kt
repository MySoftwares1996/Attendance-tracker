package com.attendance.tracker

import android.content.Context
import android.util.Log
import java.time.Instant
import java.time.ZoneId

/**
 * Remembers the last few errors the app swallowed (a service that could not start, a reminder that failed to build, …)
 * so they show up in "Share diagnostics" instead of vanishing. Small ring buffer in SharedPreferences.
 */
object ErrorLog {
    private const val PREFS = "errlog"
    private const val MAX = 40
    private var ctx: Context? = null

    fun init(app: Context) { ctx = app.applicationContext }

    fun add(tag: String, t: Throwable) {
        Log.w("AttendanceTracker", "$tag failed", t)
        val c = ctx ?: return
        runCatching {
            synchronized(this) {
                val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val line = "${Instant.ofEpochMilli(System.currentTimeMillis()).atZone(ZoneId.systemDefault()).toLocalDateTime()}  $tag: " +
                    "${t.javaClass.simpleName} ${t.message?.take(120) ?: ""}"
                val all = (p.getString("log", "") ?: "").lineSequence().filter { it.isNotBlank() }.toList()
                p.edit().putString("log", (all + line).takeLast(MAX).joinToString("\n")).apply()
            }
        }
    }

    fun lines(c: Context): List<String> =
        (c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("log", "") ?: "").lineSequence().filter { it.isNotBlank() }.toList()
}

/** Like runCatching, but a failure is written to [ErrorLog] with [tag]. */
inline fun <T> runLogged(tag: String, block: () -> T): Result<T> =
    runCatching(block).onFailure { ErrorLog.add(tag, it) }
