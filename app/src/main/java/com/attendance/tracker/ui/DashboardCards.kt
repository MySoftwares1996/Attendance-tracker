package com.attendance.tracker.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.leaveBySuggestion
import com.attendance.tracker.reviewItems
import com.attendance.tracker.R
import com.attendance.tracker.core.DayPlan
import com.attendance.tracker.core.DayTimeline
import com.attendance.tracker.core.Presence
import com.attendance.tracker.core.WorkStatus
import com.attendance.tracker.core.WorkedTime
import com.attendance.tracker.data.AttendanceEvent
import com.attendance.tracker.data.EventType
import com.attendance.tracker.health.HealthCheck
import com.attendance.tracker.health.HealthReport
import com.attendance.tracker.permissions.PermissionsManager
import com.attendance.tracker.security.TrustChecks
import com.attendance.tracker.service.TrackingService
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Cards shown on Today (review, leave-by, setup coach, week strip, backup nudge), split out of DashboardScreen.kt.

@Composable
internal fun ReviewCard(items: List<com.attendance.tracker.ReviewItem>, onAct: (com.attendance.tracker.ReviewItem) -> Unit, onDismiss: (com.attendance.tracker.ReviewItem) -> Unit) {
    val c = Soft.colors
    var open by rememberSaveable { mutableStateOf(false) }
    if (!open) {
        // One slim line under the hero; tap to see and handle each item.
        SoftCard(onClick = { open = true }, padding = 12.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("${items.size}", c.danger, c.dangerSoft)
                Spacer(Modifier.width(10.dp))
                Text(if (items.size == 1) items[0].title else "${items.size} days need a look", Modifier.weight(1f), maxLines = 1,
                    style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                Text("Review \u203A", style = MaterialTheme.typography.labelLarge, color = c.accent)
            }
        }
        return
    }
    SoftCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Review", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            Pill("${items.size}", c.danger, c.dangerSoft)
            Text("Hide", Modifier.padding(start = 6.dp).clip(Soft.pillShape).pressScale { open = false }.padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
        }
        items.forEachIndexed { i, it ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
            val (icon, tint, action) = when (it.kind) {
                com.attendance.tracker.ReviewKind.MISSED_OUT -> Triple("\u23F1", c.danger, "Add OUT")
                com.attendance.tracker.ReviewKind.SHORT -> Triple("\u25BC", c.warning, "Use permission")
                com.attendance.tracker.ReviewKind.ABSENT -> Triple("\u2715", c.danger, "Mark")
                com.attendance.tracker.ReviewKind.GLITCH -> Triple("\u2713", Hue.Duty, "Got it")
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(tint), contentAlignment = Alignment.Center) {
                    Text(icon, color = Color.White, style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(it.title, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                    Text(it.detail, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 2)
                }
                Text(action, Modifier.clip(Soft.pillShape).background(c.accentSoft).pressScale { onAct(it) }.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge, color = c.accent)
                if (it.kind != com.attendance.tracker.ReviewKind.GLITCH) {
                    Text("\u2715", Modifier.clip(CircleShape).pressScale { onDismiss(it) }.padding(8.dp), color = c.textSecondary)
                }
            }
        }
    }
}

/** The earliest time you can leave today with your hours covered by the time you banked this week, plus a few options. */
@Composable
internal fun LeaveByCard(sug: com.attendance.tracker.LeaveBySuggestion, onHide: () -> Unit) {
    val c = Soft.colors
    val ctx = LocalContext.current
    fun remind(atMs: Long) {
        val delay = (atMs - 5 * 60_000L - System.currentTimeMillis()).coerceAtLeast(60_000L)
        androidx.work.WorkManager.getInstance(ctx).enqueue(
            androidx.work.OneTimeWorkRequestBuilder<com.attendance.tracker.SnoozeWorker>()
                .setInitialDelay(delay, java.util.concurrent.TimeUnit.MILLISECONDS)
                .setInputData(androidx.work.workDataOf("id" to 4210, "title" to "You can leave at ${clock12(atMs)}",
                    "text" to "Your hours are covered by the time you banked this week."))
                .build())
        Toast.makeText(ctx, "Reminder at ${clock12(atMs - 5 * 60_000L)}", Toast.LENGTH_SHORT).show()
    }
    SoftCard(color = c.successSoft) {
        Text("You can leave at", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
        Text(clock12(sug.earliestMs), style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
        Text("Net hours reached with your +${fmtDuration(sug.balanceSec)} banked this week", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Remind me", Modifier.clip(Soft.pillShape).background(c.accent).pressScale { remind(sug.earliestMs) }.padding(horizontal = 14.dp, vertical = 9.dp),
                style = MaterialTheme.typography.labelLarge, color = Color.White)
            Text("Not today", Modifier.clip(Soft.pillShape).background(c.card).pressScale(onHide).padding(horizontal = 14.dp, vertical = 9.dp),
                style = MaterialTheme.typography.labelLarge, color = c.textPrimary)
        }
        if (sug.options.size > 1) {
            Spacer(Modifier.height(10.dp))
            Text("If you stay until\u2026", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
            sug.options.forEach { o ->
                Row(Modifier.fillMaxWidth().clip(Soft.tileShape).pressScale { remind(o.atMs) }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(clock12(o.atMs), Modifier.width(86.dp), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                    Text(if (o.balanceAfterSec >= 0) "+${fmtDuration(o.balanceAfterSec)} left in your week balance" else "uses ${fmtDuration(-o.balanceAfterSec)} of it",
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    Text("Remind", style = MaterialTheme.typography.labelMedium, color = c.accent)
                }
            }
        }
    }
}

/** First-week checklist for accurate punches; hides itself when everything is done (or when dismissed). */
@Composable
internal fun SetupCoachCard(permTick: Int, onOpenSetup: () -> Unit) {
    val ctx = LocalContext.current
    val c = Soft.colors
    val prefs = remember { ctx.getSharedPreferences("perm", Context.MODE_PRIVATE) }
    var tick by remember { mutableIntStateOf(0) }
    val progress = rememberInBackground(permTick, tick, AttendanceController.state.collectAsStateWithLifecycle().value.today.punches.size) {
        val office = AttendanceController.settings.settings.value.office
        val now = System.currentTimeMillis()
        val auto = AttendanceController.db.events(now - 60L * 86_400_000L, now + 1).any {
            it.type == EventType.CHECK_IN && !it.detail.startsWith(AttendanceController.MANUAL_PREFIX)
        }
        com.attendance.tracker.core.SetupCoach.progress(
            office = office != null, gate = office?.gates?.isNotEmpty() == true,
            location = PermissionsManager.hasPrecise(ctx) && PermissionsManager.hasBackground(ctx),
            battery = PermissionsManager.batteryUnrestricted(ctx), firstPunch = auto,
            hours = prefs.getBoolean("coachHours", false),
        )
    } ?: return
    if (progress.complete || prefs.getBoolean("coachHidden", false)) return
    SoftCard {
        Text("Get punches right", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
        Text("${progress.doneCount} of ${progress.total} done", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().height(8.dp).clip(Soft.pillShape).background(c.cardMuted)) {
            if (progress.fraction > 0f) Box(Modifier.weight(progress.fraction).fillMaxHeight().background(c.success))
            if (progress.fraction < 1f) Spacer(Modifier.weight(1f - progress.fraction))
        }
        Spacer(Modifier.height(6.dp))
        progress.items.forEach { item ->
            Row(Modifier.fillMaxWidth().clip(Soft.tileShape).pressScale {
                if (item.step == com.attendance.tracker.core.SetupCoach.Step.HOURS && !item.done) { prefs.edit().putBoolean("coachHours", true).apply(); tick++ }
                if (!item.done) onOpenSetup()
            }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(if (item.done) c.success else c.cardMuted), contentAlignment = Alignment.Center) {
                    if (item.done) Text("\u2713", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.step.title, style = MaterialTheme.typography.bodyMedium, color = if (item.done) c.textSecondary else c.textPrimary)
                    if (!item.done) Text(item.step.hint, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("Hide this", Modifier.clip(Soft.pillShape).pressScale { prefs.edit().putBoolean("coachHidden", true).apply(); tick++ }.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
    }
}

/** This week at a glance: one dot per day (full, short, absent, leave); tap a day to open it in History. */
@Composable
internal fun WeekStrip(punchCount: Int, minuteKey: Long) {
    val c = Soft.colors
    val today = LocalDate.now()
    val monday = today.with(java.time.DayOfWeek.MONDAY)
    val days = rememberInBackground(punchCount, today, minuteKey / 10) {
        val reports = (listOf(monday, monday.plusDays(6)).map { java.time.YearMonth.from(it) }.distinct())
            .flatMap { com.attendance.tracker.report.MonthReports.build(it).days }
        (0L..6L).map { monday.plusDays(it) }.map { d -> reports.firstOrNull { it.date == d } }
    } ?: return
    SoftCard(padding = 12.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            days.forEachIndexed { i, r ->
                val d = monday.plusDays(i.toLong())
                val (bg, fg) = when (r?.state) {
                    com.attendance.tracker.report.DayState.OK -> c.successSoft to c.success
                    com.attendance.tracker.report.DayState.SHORT -> c.warningSoft to c.warning
                    com.attendance.tracker.report.DayState.ABSENT -> c.dangerSoft to c.danger
                    com.attendance.tracker.report.DayState.LEAVE -> Color(0x268E63E0) to Hue.Leave
                    com.attendance.tracker.report.DayState.TODAY -> c.accent to Color.White
                    else -> c.cardMuted to c.textSecondary
                }
                Column(
                    Modifier.clip(RoundedCornerShape(14.dp)).pressScale { UiChrome.requestDay = d; UiChrome.requestTab = 1 }.padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(d.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, java.util.Locale.getDefault()),
                        style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                    Box(Modifier.padding(top = 4.dp).size(38.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
                        Text(if (r != null && r.workedSec > 0) "${r.workedSec / 3600}:${"%02d".format(r.workedSec % 3600 / 60)}" else "${d.dayOfMonth}",
                            fontSize = 10.sp, color = fg, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Shown on Today when the records aren't backed up (no file chosen, or the last backup is over a week old). */
@Composable
internal fun BackupNudge(onOpenSetup: () -> Unit) {
    val ctx = LocalContext.current
    val c = Soft.colors
    val prefs = remember { ctx.getSharedPreferences("perm", Context.MODE_PRIVATE) }
    var snoozedUntil by remember { mutableLongStateOf(prefs.getLong("backupNudgeUntil", 0L)) }
    val now = System.currentTimeMillis()
    val state = rememberInBackground(snoozedUntil) {
        val events = AttendanceController.db.counts()["events"] ?: 0
        val last = com.attendance.tracker.backup.BackupManager.lastBackupMs(ctx)
        val configured = com.attendance.tracker.backup.BackupManager.backupUri(ctx) != null
        when (com.attendance.tracker.core.ReminderRules.backupNudge(events, configured, last, now)) {
            com.attendance.tracker.core.ReminderRules.BackupNudge.NEVER -> "none"
            com.attendance.tracker.core.ReminderRules.BackupNudge.STALE -> "old"
            else -> null
        }
    }
    if (state == null || now < snoozedUntil) return
    SoftCard(color = c.warningSoft, padding = 14.dp) {
        Text(if (state == "none") "Your records aren't backed up" else "Your last backup is over a week old",
            style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
        Text("If this phone is lost or reset, your history, office map and salary settings go with it. It takes a few seconds to save a copy.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Back up", Modifier.clip(Soft.pillShape).background(c.accent).pressScale { UiChrome.setupPage = "backup"; onOpenSetup() }
                .padding(horizontal = 14.dp, vertical = 9.dp), style = MaterialTheme.typography.labelLarge, color = Color.White)
            Text("Later", Modifier.clip(Soft.pillShape).background(c.card).pressScale {
                val until = System.currentTimeMillis() + 3 * 86_400_000L
                prefs.edit().putLong("backupNudgeUntil", until).apply(); snoozedUntil = until
            }.padding(horizontal = 14.dp, vertical = 9.dp), style = MaterialTheme.typography.labelLarge, color = c.textPrimary)
        }
    }
}
