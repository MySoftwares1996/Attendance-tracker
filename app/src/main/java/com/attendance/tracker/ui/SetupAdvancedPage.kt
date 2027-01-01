package com.attendance.tracker.ui

import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.wrapContentHeight
import android.app.TimePickerDialog
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.mutableStateListOf
import com.attendance.tracker.core.GeoMath
import com.attendance.tracker.core.LatLng
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.R
import com.attendance.tracker.core.Gate
import com.attendance.tracker.core.OfficeConfig
import com.attendance.tracker.core.StatusResolver
import com.attendance.tracker.data.AppSettings
import com.attendance.tracker.service.GeofenceManager
import com.attendance.tracker.service.LocationCapture
import com.attendance.tracker.service.TrackingService
import com.attendance.tracker.update.UpdateManager
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.util.Locale
import java.util.UUID

// Setup page: advanced options.

// ───────────────────────────── advanced ─────────────────────────────

@Composable
internal fun AdvancedStep(s: AppSettings) {
    val ctx = LocalContext.current
    val c = Soft.colors
    val sc = s.schedule
    val acc = s.accuracy
    fun pick(initial: Int, onPicked: (Int) -> Unit) =
        TimePickerDialog(ctx, { _, h, m -> onPicked(h * 60 + m) }, initial / 60, initial % 60, false).show()

    StepTitle("Advanced", "You normally don't need to change these.")
    SettingsSection("Reminders & automation")
    SoftCard {
        Spacer(Modifier.height(6.dp))
        val st = AttendanceController.settings
        var a1 by remember { mutableStateOf(st.autoLunch) }
        var a2 by remember { mutableStateOf(st.remindBeforeLogout) }
        var a3 by remember { mutableStateOf(st.remindHoursDone) }
        var a4 by remember { mutableStateOf(st.remindLunchOver) }
        SoftSwitchRow("Count a midday outing as lunch automatically", "Official work? Tap the OUT punch to mark it On duty", a1) { a1 = it; st.autoLunch = it }
        SoftSwitchRow("Remind 15 min before logout", null, a2) { a2 = it; st.remindBeforeLogout = it }
        SoftSwitchRow("Tell me when hours are complete", null, a3) { a3 = it; st.remindHoursDone = it }
        SoftSwitchRow("Lunch reminders", null, a4) { a4 = it; st.remindLunchOver = it }
        var a6 by remember { mutableStateOf(st.autoSummary) }
        var early by remember { mutableStateOf(st.earlyLeaveAlarm) }
        SoftSwitchRow("Alarm if I leave early", null, early) { early = it; st.earlyLeaveAlarm = it }
        SoftSwitchRow("End-of-day summary", null, a6) { a6 = it; st.autoSummary = it }
    }
    SettingsSection("Live Updates")
    SoftCard {
        Spacer(Modifier.height(6.dp))
        var live by remember { mutableStateOf(AttendanceController.settings.liveUpdates) }
        val allowed = remember { com.attendance.tracker.service.LiveNotification.liveUpdatesAllowed(ctx) }
        SoftSwitchRow(
            "Show Live Updates",
            "In the office every 20 min, the last 30 min before logout, after each punch; always while outside in working hours, on lunch and in overtime",
            live,
        ) {
            live = it; AttendanceController.settings.liveUpdates = it
            com.attendance.tracker.service.TrackingService.refreshNotification(ctx)
        }
        Text(
            when (allowed) {
                null -> "Your Android version shows this as a normal live notification. The status-bar chip needs Android 16."
                true -> "Allowed by Android \u2713"
                false -> "Android has Live Updates turned off for this app. Turn on \u201cLive updates\u201d (and \u201cShow Live Updates on Live Alerts\u201d) in the app's notification settings."
            },
            style = MaterialTheme.typography.bodySmall, color = if (allowed == false) c.warning else c.textSecondary,
        )
        Spacer(Modifier.height(8.dp))
        SoftGhostButton("Open notification settings", {
            runCatching { ctx.startActivity(com.attendance.tracker.permissions.PermissionsManager.notificationSettingsIntent(ctx).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        })
    }
    SettingsSection("Reminder times")
    SoftCard {
        Text("Switch each reminder on or off on the Settings page", style = MaterialTheme.typography.bodySmall, color = Soft.colors.textSecondary)
        Spacer(Modifier.height(8.dp))
        Spacer(Modifier.height(6.dp))
        val st2 = AttendanceController.settings
        var tMorning by remember { mutableStateOf(st2.morningCheckFromMin) }
        var tMissed by remember { mutableStateOf(st2.missedOutCheckFromMin) }
        var tWeekly by remember { mutableStateOf(st2.weeklyReportFromMin) }
        var tNoLunch by remember { mutableStateOf(st2.noLunchReminderFromMin) }
        var tDeduct by remember { mutableStateOf(st2.lunchDeductAtMin) }
        TimeRow("Morning check (no IN yet) from", tMorning) { tMorning = it; st2.morningCheckFromMin = it }
        TimeRow("Missed OUT check from", tMissed) { tMissed = it; st2.missedOutCheckFromMin = it }
        TimeRow("Weekly report (Saturday) from", tWeekly) { tWeekly = it; st2.weeklyReportFromMin = it }
        TimeRow("\"No lunch yet\" reminder from", tNoLunch) { tNoLunch = it; st2.noLunchReminderFromMin = it }
        TimeRow("Unused lunch is deducted at", tDeduct) { tDeduct = it; st2.lunchDeductAtMin = it }
        Text("Reports with pay or permission details stay hidden on the lock screen until you unlock.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
    MoreOptionsCard()
}

/** Work locations, calendar sync, fingerprint lock, break nudges and travel rate. */
@Composable
private fun MoreOptionsCard() {
    val ctx = LocalContext.current
    val c = Soft.colors
    val st = AttendanceController.settings
    var sites by remember { mutableStateOf(st.workSites) }
    var siteName by remember { mutableStateOf("") }
    var cal by remember { mutableStateOf(st.calendarSync) }
    var lock by remember { mutableStateOf(st.appLock) }
    var rate by remember { mutableStateOf(if (st.kmRate > 0) "%.0f".format(st.kmRate) else "") }
    val calPerm = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        cal = res.values.all { it }; st.calendarSync = cal
        if (cal) com.attendance.tracker.service.CalendarSync.syncSoon(ctx)
        else Toast.makeText(ctx, "Calendar permission is needed for this", Toast.LENGTH_SHORT).show()
    }
    SettingsSection("Other work locations")
    SoftCard {
        Text("Client sites or a second office: time there counts as On duty", style = MaterialTheme.typography.bodySmall, color = Soft.colors.textSecondary)
        Spacer(Modifier.height(8.dp))
        Spacer(Modifier.height(8.dp))
        sites.forEach { s ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("\uD83D\uDCCD ${s.name} \u00b7 ${s.radiusM.toInt()} m", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                Text("Remove", Modifier.clip(Soft.pillShape).pressScale { sites = sites - s; st.workSites = sites }.padding(6.dp),
                    style = MaterialTheme.typography.labelMedium, color = c.danger)
            }
        }
        SoftField("Site name (e.g. Client – Hitech City)", siteName, keyboard = KeyboardType.Text) { siteName = it }
        Spacer(Modifier.height(8.dp))
        SoftGhostButton("Add where I am now", {
            val fix = AttendanceController.state.value.lastFix
            when {
                siteName.isBlank() -> Toast.makeText(ctx, "Type a name first", Toast.LENGTH_SHORT).show()
                fix == null || System.currentTimeMillis() - fix.timeMs > 5 * 60_000 -> Toast.makeText(ctx, "Waiting for a fresh GPS fix \u2014 try again in a moment", Toast.LENGTH_SHORT).show()
                else -> {
                    sites = sites + com.attendance.tracker.data.SettingsRepository.WorkSite(siteName.trim(), fix.lat, fix.lng, 150.0)
                    st.workSites = sites; siteName = ""
                    Toast.makeText(ctx, "Site saved", Toast.LENGTH_SHORT).show()
                }
            }
        })
    }
    SettingsSection("More")
    SoftCard {
        Spacer(Modifier.height(6.dp))
        SoftSwitchRow("Add leave & holidays to my calendar", null, cal) { v ->
            if (v && !com.attendance.tracker.service.CalendarSync.permitted(ctx))
                calPerm.launch(arrayOf(android.Manifest.permission.READ_CALENDAR, android.Manifest.permission.WRITE_CALENDAR))
            else { cal = v; st.calendarSync = v; if (v) com.attendance.tracker.service.CalendarSync.syncSoon(ctx) }
        }
        SoftSwitchRow("Fingerprint lock for Salary & Backup", null, lock) { lock = it; st.appLock = it }
        Spacer(Modifier.height(6.dp))
        SoftField("Travel claim rate (\u20B9 per km, for On duty trips)", rate) { v ->
            rate = v.filter { it.isDigit() || it == '.' }; st.kmRate = rate.toFloatOrNull() ?: 0f
        }
    }
}

private fun clock12Min(m: Int) = "%d:%02d %s".format(if ((m / 60) % 12 == 0) 12 else (m / 60) % 12, m % 60, if (m < 720) "AM" else "PM")

/** A label with a time button that opens the system time picker. */
@Composable
private fun TimeRow(label: String, minutes: Int, onPicked: (Int) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 10.dp), style = MaterialTheme.typography.bodyMedium, color = Soft.colors.textPrimary)
        Text(clock12Min(minutes),
            Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).background(Soft.colors.cardMuted)
                .pressScale { android.app.TimePickerDialog(ctx, { _, h, m -> onPicked(h * 60 + m) }, minutes / 60, minutes % 60, false).show() }
                .defaultMinSize(minHeight = Soft.minTouch).wrapContentHeight(Alignment.CenterVertically)
                .padding(horizontal = 14.dp),
            style = MaterialTheme.typography.labelLarge, color = Soft.colors.accent)
    }
}
