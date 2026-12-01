package com.attendance.tracker.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import com.attendance.tracker.R

/**
 * Plays the IN / OUT chime at full volume, every time. It uses the alarm volume (so it isn't tied to the
 * media or ringer volume), turns that to maximum for the moment the chime plays and puts it back afterwards.
 */
object PunchSound {
    private val main = Handler(Looper.getMainLooper())

    fun play(ctx: Context, isIn: Boolean) {
        val app = ctx.applicationContext
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val before = runCatching { am.getStreamVolume(AudioManager.STREAM_ALARM) }.getOrDefault(-1)
        runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }
        var restored = false
        fun restore() {
            if (restored) return
            restored = true
            if (before >= 0) runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, before, 0) }
        }
        try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            app.resources.openRawResourceFd(if (isIn) R.raw.punch_in else R.raw.punch_out).use {
                mp.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            mp.setVolume(1f, 1f)
            mp.setOnCompletionListener { p -> p.release(); restore() }
            mp.setOnErrorListener { p, _, _ -> p.release(); restore(); true }
            mp.setOnPreparedListener { it.start() }
            mp.prepareAsync()
            // Safety net: never leave the alarm volume turned up if playback doesn't finish.
            main.postDelayed({ restore() }, 6_000)
        } catch (_: Throwable) {
            restore()
        }
    }
}
