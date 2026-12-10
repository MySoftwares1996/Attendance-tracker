package com.attendance.tracker

import android.content.Context
import android.content.Intent
import java.io.File

/**
 * If the app crashes, the details are saved on the phone (never sent anywhere) so they can be
 * shared from Settings. Keeps the last few crashes, newest first.
 */
object CrashLog {
    private const val FILE = "crash_log.txt"
    private const val MAX_CHARS = 40_000

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, err ->
            runCatching { save(app, thread.name, err) }
            previous?.uncaughtException(thread, err)
        }
    }

    /** Records an error that was caught and survived (tracking carried on), so it can still be looked at later. */
    fun recordCaught(ctx: Context, where: String, err: Throwable) {
        runCatching { save(ctx.applicationContext, "caught in $where", err) }
    }

    private fun save(ctx: Context, thread: String, err: Throwable) {
        val f = File(ctx.filesDir, FILE)
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        val entry = buildString {
            append("=== ").append(java.time.LocalDateTime.now().withNano(0)).append(" · v").append(version)
            append(" · Android ").append(android.os.Build.VERSION.RELEASE).append(" · ").append(android.os.Build.MODEL)
            append(" · thread ").append(thread).append('\n')
            append(err.stackTraceToString().take(8_000)).append('\n')
        }
        val old = if (f.exists()) f.readText() else ""
        f.writeText((entry + old).take(MAX_CHARS))
    }

    fun text(ctx: Context): String? = File(ctx.filesDir, FILE).takeIf { it.exists() && it.length() > 0 }?.readText()

    fun count(ctx: Context): Int = text(ctx)?.split("\n=== ")?.size ?: 0

    fun lastTime(ctx: Context): String? = text(ctx)?.removePrefix("=== ")?.substringBefore(" ·")?.replace('T', ' ')

    fun clear(ctx: Context) { File(ctx.filesDir, FILE).delete() }

    fun share(ctx: Context) {
        val t = text(ctx) ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Attendance Tracker crash log")
            putExtra(Intent.EXTRA_TEXT, t)
        }
        ctx.startActivity(Intent.createChooser(send, "Share crash log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
