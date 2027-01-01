package com.attendance.tracker.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.attendance.tracker.AttendanceController

/** Restarts tracking and re-arms geofences after reboot / app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON" && action != "com.htc.intent.action.QUICKBOOT_POWERON"
        ) return
        // A restart or update stops the app on purpose: note it so the gap that follows isn't blamed on battery settings.
        if (action != null && AttendanceController.settings.trackingEnabled) runCatching {
            AttendanceController.db.insertEvent(System.currentTimeMillis(), com.attendance.tracker.data.EventType.TRACKING,
                if (action == Intent.ACTION_MY_PACKAGE_REPLACED) "App updated" else "Phone restarted")
        }
        WatchdogWorker.schedule(context)
        if (AttendanceController.settings.trackingEnabled && AttendanceController.hasFineLocation(context)) {
            GeofenceManager.register(context)
            com.attendance.tracker.runLogged("TrackingService.start") { TrackingService.start(context) }
            KeepAlive.schedule(context)
        }
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED) PostUpdateCheck.run(context)
    }
}
