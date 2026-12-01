package com.attendance.tracker.permissions

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.PackageManagerCompat
import androidx.core.content.UnusedAppRestrictionsConstants
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Everything the app needs to track attendance reliably, all the time. */
data class PermissionStatus(
    val preciseLocation: Boolean,
    val approximateOnly: Boolean,
    val backgroundLocation: Boolean,
    val locationServicesOn: Boolean,
    val notifications: Boolean,
    val batteryUnrestricted: Boolean,
    val keepPermissionsWhenUnused: Boolean,
    /** Only on phones whose makers block background apps (Xiaomi, Oppo, Vivo…). */
    val autostartNeeded: Boolean = false,
    /** Android can't report this setting, so we record that the user visited it. */
    val autostartConfirmed: Boolean = true,
) {
    /** Without these, attendance cannot be tracked in the background. */
    val requiredOk: Boolean get() = preciseLocation && backgroundLocation && locationServicesOn && batteryUnrestricted
    val allOk: Boolean get() = requiredOk && notifications && keepPermissionsWhenUnused && (!autostartNeeded || autostartConfirmed)
    val totalSteps: Int get() = if (autostartNeeded) 7 else 6
    val doneCount: Int get() = listOf(preciseLocation, backgroundLocation, locationServicesOn, notifications,
        batteryUnrestricted, keepPermissionsWhenUnused).count { it } + if (autostartNeeded && autostartConfirmed) 1 else 0
}

object PermissionsManager {
    private val AUTOSTART_MAKERS = setOf("xiaomi", "redmi", "poco", "oppo", "realme", "vivo", "iqoo", "huawei", "honor", "oneplus", "asus", "letv", "meizu", "tecno", "infinix", "itel")

    private val AUTOSTART_SCREENS = listOf(
        "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
        "com.oplus.safecenter" to "com.oplus.safecenter.permission.startup.StartupAppListActivity",
        "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
        "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
        "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
        "com.asus.mobilemanager" to "com.asus.mobilemanager.entry.FunctionActivity",
        "com.letv.android.letvsafe" to "com.letv.android.letvsafe.AutobootManageActivity",
        "com.transsion.phonemaster" to "com.cyin.himgr.autostart.AutoStartActivity",
    )

    /** The maker's Autostart screen on THIS phone, or null when it has none (newer ColorOS / OxygenOS don't). */
    fun autostartIntent(ctx: Context): Intent? = AUTOSTART_SCREENS.firstNotNullOfOrNull { (pkg, cls) ->
        val info = runCatching { ctx.packageManager.getActivityInfo(ComponentName(pkg, cls), 0) }.getOrNull()
        if (info != null && info.exported) Intent().setClassName(pkg, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else null
    }

    /** Autostart is only a to-do on phones whose maker has the screen AND which actually offer it. */
    fun autostartNeeded(ctx: Context): Boolean =
        (Build.MANUFACTURER.lowercase() in AUTOSTART_MAKERS || Build.BRAND.lowercase() in AUTOSTART_MAKERS) &&
            autostartIntent(ctx) != null

    fun autostartConfirmed(ctx: Context) =
        ctx.getSharedPreferences("perm", Context.MODE_PRIVATE).getBoolean("autostartConfirmed", false)

    fun setAutostartConfirmed(ctx: Context) =
        ctx.getSharedPreferences("perm", Context.MODE_PRIVATE).edit().putBoolean("autostartConfirmed", true).apply()

    /** Opens the phone maker's "Autostart" screen. False when this phone has none (nothing was opened). */
    fun openAutostartSettings(ctx: Context): Boolean {
        val i = autostartIntent(ctx) ?: return false
        return runCatching { ctx.startActivity(i) }.isSuccess
    }

    private fun granted(ctx: Context, p: String) =
        ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    fun hasPrecise(ctx: Context) = granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasBackground(ctx: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
        granted(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    fun locationServicesOn(ctx: Context): Boolean {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return LocationManagerCompat.isLocationEnabled(lm)
    }

    fun notificationsOn(ctx: Context): Boolean {
        val perm = Build.VERSION.SDK_INT < 33 || granted(ctx, Manifest.permission.POST_NOTIFICATIONS)
        return perm && NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    fun batteryUnrestricted(ctx: Context): Boolean =
        (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)

    /** Android 11+ can silently revoke permissions from apps that aren't opened for months. */
    suspend fun keepPermissionsWhenUnused(ctx: Context): Boolean = suspendCancellableCoroutine { cont ->
        try {
            val f = PackageManagerCompat.getUnusedAppRestrictionsStatus(ctx)
            f.addListener({
                val s = runCatching { f.get() }.getOrDefault(UnusedAppRestrictionsConstants.ERROR)
                if (cont.isActive) cont.resume(
                    s == UnusedAppRestrictionsConstants.FEATURE_NOT_AVAILABLE ||
                        s == UnusedAppRestrictionsConstants.DISABLED ||
                        s == UnusedAppRestrictionsConstants.ERROR
                )
            }, ContextCompat.getMainExecutor(ctx))
        } catch (e: Exception) {
            if (cont.isActive) cont.resume(true)
        }
    }

    suspend fun status(ctx: Context) = PermissionStatus(
        preciseLocation = hasPrecise(ctx),
        approximateOnly = !hasPrecise(ctx) && granted(ctx, Manifest.permission.ACCESS_COARSE_LOCATION),
        backgroundLocation = hasBackground(ctx),
        locationServicesOn = locationServicesOn(ctx),
        notifications = notificationsOn(ctx),
        batteryUnrestricted = batteryUnrestricted(ctx),
        keepPermissionsWhenUnused = keepPermissionsWhenUnused(ctx),
        autostartNeeded = autostartNeeded(ctx),
        autostartConfirmed = autostartConfirmed(ctx),
    )

    /** Quick synchronous check used by the background service. */
    fun trackingBlockers(ctx: Context): List<String> = buildList {
        if (!hasPrecise(ctx)) add("Precise location permission was removed")
        else if (!hasBackground(ctx)) add("Location is no longer allowed “all the time”")
        if (!locationServicesOn(ctx)) add("Phone location (GPS) is turned off")
    }

    fun appSettingsIntent(ctx: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    @SuppressLint("BatteryLife")
    fun batteryIntent(ctx: Context) =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))

    fun unusedAppIntent(ctx: Context): Intent =
        IntentCompat.createManageUnusedAppRestrictionsIntent(ctx, ctx.packageName)

    fun notificationSettingsIntent(ctx: Context) =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
}
