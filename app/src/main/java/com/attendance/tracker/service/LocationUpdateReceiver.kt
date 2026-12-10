package com.attendance.tracker.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.attendance.tracker.AttendanceController
import com.google.android.gms.location.LocationResult

/**
 * Location updates delivered by Google Play services straight to the app, independent of the tracking
 * service. If the phone froze or killed the service, the next fix still arrives here, is processed (so an
 * exit is punched) and the service is started again.
 */
class LocationUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = LocationResult.extractResult(intent) ?: return
        if (!AttendanceController.settings.trackingEnabled) return
        val pending = goAsync()
        Thread {
            try {
                result.locations.forEach { l ->
                    runCatching { AttendanceController.onLocation(l.toSample()) }
                        .onFailure { com.attendance.tracker.CrashLog.recordCaught(context, "background location", it) }
                }
                if (!TrackingService.running) runCatching { TrackingService.start(context) }
            } finally {
                pending.finish()
            }
        }.start()
    }
}
