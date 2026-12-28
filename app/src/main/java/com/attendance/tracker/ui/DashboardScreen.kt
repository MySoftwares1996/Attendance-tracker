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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

private fun granted(ctx: Context, p: String) =
    ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

private val dateFmt = DateTimeFormatter.ofPattern("EEEE, d MMMM")
private val DUTY_REASONS = listOf("Client visit", "Bank", "Site work", "Training", "Delivery", "Other official work")

internal fun clock12(t: LocalDateTime?): String = t?.let {
    "%d:%02d %s".format(if (it.hour % 12 == 0) 12 else it.hour % 12, it.minute, if (it.hour < 12) "AM" else "PM")
} ?: "—"

internal fun clock12(ms: Long?): String = ms?.let { clock12(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault())) } ?: "—"

private fun hms(sec: Long): String = "%d:%02d:%02d".format(sec / 3600, (sec % 3600) / 60, sec % 60)

/** Everything the Today screen shows, recomputed every second from the live state. */
private data class LiveDay(
    val now: LocalDateTime,
    /** Time in office + on duty right now (lunch excluded), ticking live. */
    val workedSec: Long,
    /** Net worked = presence − lunch (at least the allowance). */
    val netSec: Long,
    val netTargetSec: Long,
    /** Lunch that is / will be deducted today and how much of it was actually taken. */
    val lunchDeductSec: Long,
    val lunchTakenSec: Long,
    val segments: List<DayTimeline.Segment>,
    val totals: Map<DayTimeline.Kind, Long>,
    val dayProgress: Float,
    val toGoSec: Long?,
    val overtimeSec: Long,
)

private fun liveDay(nowMs: Long, plan: DayPlan?, timeline: List<AttendanceEvent>, dayDone: Boolean = false): LiveDay {
    val zone = ZoneId.systemDefault()
    val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
    // Day complete and you've left: the day is closed at your last OUT, nothing keeps counting.
    val lastOut = timeline.lastOrNull { it.type == com.attendance.tracker.data.EventType.CHECK_IN || it.type == com.attendance.tracker.data.EventType.CHECK_OUT }
        ?.takeIf { it.type == com.attendance.tracker.data.EventType.CHECK_OUT }?.timeMs
    val closeMs = if (dayDone && lastOut != null) lastOut else nowMs
    val segs = DayTimeline.segments(AttendanceController.timelineEvents(timeline), closeMs)
    val tot = DayTimeline.totals(segs)
    val office = tot[DayTimeline.Kind.OFFICE] ?: 0L
    val duty = tot[DayTimeline.Kind.DUTY] ?: 0L
    val lunchDeclared = tot[DayTimeline.Kind.LUNCH] ?: 0L
    // Break against the lunch allowance: declared lunch + outings you came back from.
    val lunch = DayTimeline.breakSec(AttendanceController.timelineEvents(timeline), segs)
    val worked = office + duty
    val today = now.toLocalDate()
    val allowance = AttendanceController.lunchAllowanceSec(today)
    val target = AttendanceController.netTargetSec(today)
    val perm = AttendanceController.permissionMin(today) * 60L
    val deductNow = WorkedTime.deductLunchNow(lunch, AttendanceController.settings.lunch.active,
        now.hour * 60 + now.minute, AttendanceController.settings.lunchDeductAtMin)
    val net = if (plan?.expectedEnd?.let { now.isBefore(it) } == true)
        WorkedTime.liveNetSec(office, duty + perm, lunch, allowance, target, deductNow)
    else WorkedTime.netSec(office, duty + perm, lunch, allowance)
    val start = plan?.start
    val end = plan?.expectedEnd
    val progress = if (start != null && end != null) {
        val total = Duration.between(start, end).seconds.coerceAtLeast(1)
        (Duration.between(start, now).seconds.toFloat() / total).coerceIn(0f, 1f)
    } else 0f
    val toGo = end?.let { Duration.between(now, it).seconds }?.takeIf { it > 0 && start != null }
    val cutoff = plan?.cutoff ?: now
    // Overtime = net beyond the target (stops growing once you've left).
    val ot = if (end != null && now.isAfter(end)) WorkedTime.overtimeSec(net, target) else 0L
    return LiveDay(now, worked, net, AttendanceController.netTargetSec(today), maxOf(lunch, allowance), lunch,
        segs, tot, progress, toGo, ot)
}

@SuppressLint("BatteryLife")
@Composable
fun DashboardScreen(onOpenSetup: () -> Unit) {
    val ctx = LocalContext.current
    val c = Soft.colors
    val st by AttendanceController.state.collectAsStateWithLifecycle()
    val settings by AttendanceController.settings.settings.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var permTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }

    // Starts from the last result, so the health notice doesn't pop in and push the page down on every visit.
    var health by remember { mutableStateOf(BgCache.values["health"] as? HealthReport) }
    LaunchedEffect(permTick, st.trackingOn) {
        while (true) { health = runCatching { HealthCheck.run(ctx) }.getOrNull()?.also { BgCache.values["health"] = it } ?: health; delay(60_000) }
    }

    val fine = remember(permTick) { granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION) }
    val fgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permTick++ }
    fun startTracking() {
        when {
            !fine -> {
                val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
                fgLauncher.launch(perms.toTypedArray())
            }
            settings.office == null -> onOpenSetup()
            else -> { AttendanceController.settings.userPaused = false; TrackingService.start(ctx) }
        }
    }

    val plan = st.plan
    val live = liveDay(now, plan, st.today.timeline, dayDone = st.status == WorkStatus.DAY_COMPLETE)
    // 30 days of punches: read off the main thread so the screen never waits on the database.
    val stats = rememberCachedInBackground("stats", st.today.punches.size, now / 60_000) { AttendanceController.workedStats(now) }
    // This month's days (worked time per day): read off the main thread, last value shown at once.
    val monthReport = rememberCachedInBackground("monthReport", st.today.punches.size, now / 60_000) { com.attendance.tracker.report.MonthReports.build(java.time.YearMonth.now()) }
    val usualArrival = rememberCachedInBackground("usualArrival", LocalDate.now()) { AttendanceController.usualArrivalMin() }
    val commute = rememberCachedInBackground("commute-${LocalDate.now()}", st.today.punches.size, LocalDate.now()) { AttendanceController.commute(LocalDate.now()) }

    var markOpen by remember { mutableStateOf(false) }
    var punchOpen by remember { mutableStateOf(false) }
    var dutyOpen by remember { mutableStateOf(false) }
    var permOpen by remember { mutableStateOf(false) }
    var planOpen by remember { mutableStateOf(false) }
    var leaveOpen by remember { mutableStateOf(false) }
    var confirmEndLunch by remember { mutableStateOf(false) }
    if (confirmEndLunch) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmEndLunch = false },
        title = { Text("End lunch already?") },
        text = { Text("Lunch started less than 2 minutes ago.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { AttendanceController.endLunch(); confirmEndLunch = false }) { Text("End lunch") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmEndLunch = false }) { Text("Keep lunch on") } },
    )
    if (leaveOpen) ApplyLeaveDialog { leaveOpen = false }
    // App-icon shortcuts and voice actions land here.
    LaunchedEffect(UiChrome.shortcut) {
        when (UiChrome.shortcut) {
            "lunch" -> if (AttendanceController.state.value.lunch.active) AttendanceController.endLunch()
                else AttendanceController.startLunch()?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
            "missed" -> punchOpen = true
            "leave" -> leaveOpen = true
            "leaveby" -> planOpen = true
        }
        UiChrome.shortcut = null
    }
    if (permOpen) PermissionDialog(LocalDate.now()) { permOpen = false }
    if (planOpen) LeaveByDialog { planOpen = false }
    if (markOpen) DayMarkDialog(LocalDate.now()) { markOpen = false }
    if (punchOpen) ManualPunchDialog(LocalDate.now()) { punchOpen = false }
    if (dutyOpen) DutyReasonDialog(onPick = { AttendanceController.confirmPendingDuty(it); dutyOpen = false }, onDismiss = { dutyOpen = false })

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberTabScroll(0)).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ── header: small caps date, large title, live time in a capsule (iOS large-title style) ──
        Column(Modifier.padding(top = 10.dp, start = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(live.now.format(dateFmt).uppercase(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = c.textSecondary,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(
                    "%d:%02d:%02d %s".format(if (live.now.hour % 12 == 0) 12 else live.now.hour % 12, live.now.minute, live.now.second, if (live.now.hour < 12) "AM" else "PM"),
                    Modifier.clip(Soft.pillShape).background(c.cardMuted).padding(horizontal = 12.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), color = c.textPrimary, maxLines = 1,
                )
            }
            Text(greeting(live.now.hour), style = MaterialTheme.typography.displaySmall, color = c.textPrimary, maxLines = 1)
        }

        // ── paused / setup problems ──
        AnimatedVisibility(!st.trackingOn, enter = Motion.open, exit = Motion.close) {
            Row(
                Modifier.fillMaxWidth().clip(Soft.tileShape).background(c.dangerSoft).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PulseDot(c.danger, true, 7.dp)
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text("Auto-punch is paused", style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                    Text("Your IN and OUT won't be recorded", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                Row(
                    Modifier.clip(Soft.pillShape).background(c.accent).pressScale { startTracking() }.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(rememberVectorPainter(Icons.Filled.PlayArrow), null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Start", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        health?.let { h ->
            AnimatedVisibility(st.trackingOn && h.score < 85, enter = Motion.open, exit = Motion.close) {
                NoticeCard(
                    rememberVectorPainter(Icons.Filled.Warning),
                    "Auto-punch health ${h.score}/100 · ${h.problems} thing${if (h.problems == 1) "" else "s"} to fix",
                    "Fix", c.warning, c.warningSoft,
                ) { UiChrome.setupPage = "check"; onOpenSetup() }
            }
        }
        // Walking detection makes gate punches faster (optional permission).
        val motionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            permTick++; if (ok) com.attendance.tracker.service.MotionWatcher.register(ctx)
            else ctx.getSharedPreferences("perm", android.content.Context.MODE_PRIVATE).edit().putBoolean("motionDeclined", true).apply()
        }
        if (AttendanceController.settings.trackingEnabled && permTick >= 0 && !com.attendance.tracker.service.MotionWatcher.permitted(ctx) &&
            android.os.Build.VERSION.SDK_INT >= 29 &&
            !ctx.getSharedPreferences("perm", android.content.Context.MODE_PRIVATE).getBoolean("motionDeclined", false)) {
            NoticeCard(painterResource(R.drawable.ic_gate), "Allow \u201cPhysical activity\u201d so the gate punch happens the moment you walk out", "Allow",
                c.accent, c.accentSoft) { motionLauncher.launch(android.Manifest.permission.ACTIVITY_RECOGNITION) }
        }
        if (PermissionsManager.autostartNeeded(ctx) && !PermissionsManager.autostartConfirmed(ctx) && permTick >= 0) {
            NoticeCard(painterResource(R.drawable.ic_system_update), "Turn on Autostart so your phone never stops auto-punch", "Open",
                c.warning, c.warningSoft) {
                if (PermissionsManager.openAutostartSettings(ctx)) PermissionsManager.setAutostartConfirmed(ctx); permTick++
            }
        }

        // ── what's new after an update ──
        var whatsNew by remember { mutableStateOf(com.attendance.tracker.update.UpdateManager.whatsNewPending(ctx)) }
        if (whatsNew > 0) {
            val notes = remember(whatsNew) { com.attendance.tracker.update.UpdateManager.notesFor(ctx, whatsNew) }
            var more by remember { mutableStateOf(false) }
            SoftCard(color = c.accentSoft) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("\u2728 What's new in v${com.attendance.tracker.update.UpdateManager.currentVersionName}", Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Text("\u2715", Modifier.clip(CircleShape).pressScale {
                        com.attendance.tracker.update.UpdateManager.setWhatsNewPending(ctx, 0); whatsNew = 0
                    }.padding(6.dp), color = c.textSecondary)
                }
                Text(notes, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = c.textPrimary,
                    maxLines = if (more) Int.MAX_VALUE else 8, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (notes.lines().size > 8 || notes.length > 500) MiniAction(if (more) "Less" else "More") { more = !more }
            }
        }

        // ── Review: everything that needs a look, in one card ──
        var reviewTick by remember { mutableIntStateOf(0) }
        val review = rememberCachedInBackground("review", st.today.punches.size, reviewTick, LocalDate.now()) { AttendanceController.reviewItems() } ?: emptyList()
        var reviewDialog by remember { mutableStateOf<com.attendance.tracker.ReviewItem?>(null) }
        reviewDialog?.let { item ->
            val done = { reviewDialog = null; reviewTick++ }
            when (item.kind) {
                com.attendance.tracker.ReviewKind.MISSED_OUT -> ManualPunchDialog(item.date, initialIn = false) { done() }
                com.attendance.tracker.ReviewKind.SHORT -> PermissionDialog(item.date) { done() }
                com.attendance.tracker.ReviewKind.ABSENT -> DayMarkDialog(item.date) { done() }
                else -> {}
            }
        }

        SetupCoachCard(permTick, onOpenSetup)
        BackupNudge(onOpenSetup)

        // ── questions waiting for you ──
        // Left early with hours still short: offer permission first (On duty is the other choice).
        val early = remember(st.status, st.today.punches.size, now / 60_000, AttendanceController.permissionMin(LocalDate.now())) {
            AttendanceController.earlyLeaveShortfall()
        }
        if (early != null) {
            val (short, need, left) = early
            val use = if (left >= need) need else left
            QuestionCard(
                title = "You left early \u00b7 ${fmtDuration(short)} short of ${fmtDuration(AttendanceController.netTargetSec(LocalDate.now()))}",
                text = if (use > 0) "Use ${fmtDuration(use * 60L)} permission to complete today (${fmtDuration(left * 60L)} left this month), or mark it On duty if it was official work."
                    else "No permission left this month. Mark it On duty if it was official work.",
                yes = if (use > 0) "Use ${fmtDuration(use * 60L)}" else "On duty",
                no = if (use > 0) "On duty" else "Personal",
                tint = Hue.Permission,
                onYes = {
                    if (use > 0) {
                        AttendanceController.usePermissionForEarlyLeave(use)
                        Toast.makeText(ctx, "${fmtDuration(use * 60L)} permission added", Toast.LENGTH_SHORT).show()
                    } else dutyOpen = true
                },
                onNo = { if (use > 0) dutyOpen = true else AttendanceController.dismissPendingDuty() },
            )
        }

        // ── live hero ──
        LiveHero(st.status, st.trackingOn, settings.office?.name, plan, live, st.today.punches.firstOrNull { it.type == EventType.CHECK_IN }?.timeMs)
        WeekStrip(st.today.punches.size, now / 60_000)
        if (review.isNotEmpty()) ReviewCard(review,
            onAct = { item ->
                if (item.kind == com.attendance.tracker.ReviewKind.GLITCH) { AttendanceController.settings.reviewAckMs = item.atMs; reviewTick++ }
                else reviewDialog = item
            },
            onDismiss = { item -> AttendanceController.settings.reviewDismissed = AttendanceController.settings.reviewDismissed + item.key; reviewTick++ })

        // ── quick actions: a grid of tiles, 4 per row, all visible at once ──
        val permToday = AttendanceController.permissionMin(LocalDate.now())
        val daily = listOf(
            if (st.lunch.active) ActionTile("\u2705", "Back from\nlunch", c.success, true) {
                if (System.currentTimeMillis() - st.lunch.startedAtMs < 2 * 60_000) confirmEndLunch = true else AttendanceController.endLunch()
            }
            else ActionTile("\uD83C\uDF74", "Lunch", c.warning) {
                AttendanceController.startLunch()?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
            },
            if (st.duty != null) ActionTile("\u2705", "End\nduty", Hue.Duty, true) { AttendanceController.endDuty() }
            else ActionTile("\uD83D\uDCBC", "On duty", Hue.Duty) { dutyOpen = true },
            ActionTile("\u270E", "Missed\npunch", c.accent) { punchOpen = true },
            ActionTile("\u21AA", "Share\ntoday", c.success) {
                runCatching { ctx.startActivity(AttendanceController.shareIntent(AttendanceController.summaryText(LocalDate.now()))) }
            },
        )
        val more = listOf(
            ActionTile("\u23F1", if (permToday > 0) "Permission\n${if (permToday % 60 == 0) "${permToday / 60}h" else "${permToday / 60}h ${permToday % 60}m"}" else "Permission",
                Hue.Permission, permToday > 0) { permOpen = true },
            ActionTile("\uD83C\uDFD6", "Apply\nleave", Hue.Leave) { leaveOpen = true },
            ActionTile("\uD83D\uDEAA", "Leave by\u2026", Color(0xFFB8860B)) { planOpen = true },
            ActionTile("\uD83D\uDCC5", plan?.dayOff ?: "Mark\nday", c.accent, plan?.dayOff != null) { markOpen = true },
        )
        var moreActions by rememberSaveable { mutableStateOf(false) }
        Text("QUICK ACTIONS", Modifier.padding(start = 6.dp, top = 4.dp), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
        SoftCard(padding = 12.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                daily.forEach { a -> ActionTileView(a, Modifier.weight(1f)) }
            }
            if (moreActions) {
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    more.forEach { a -> ActionTileView(a, Modifier.weight(1f)) }
                }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                MiniAction(if (moreActions) "Fewer actions \u25B4" else "More actions \u25BE") { moreActions = !moreActions }
            }
        }

        // ── active lunch / duty ──
        if (st.lunch.active) ActiveCard(
            "On lunch since ${clock12(st.lunch.startedAtMs)}",
            lunchLine(plan, settings.schedule.maxLunchMinutes),
            hms((now - st.lunch.startedAtMs) / 1000), c.warning, c.warningSoft, "I'm back",
        ) { if (System.currentTimeMillis() - st.lunch.startedAtMs < 2 * 60_000) confirmEndLunch = true else AttendanceController.endLunch() }
        st.duty?.let { (since, reason) ->
            ActiveCard(
                "On duty · $reason", "Since ${clock12(since)} · counts as worked time",
                hms((now - since) / 1000), Hue.Duty, Color(0x1F6A4FE8), "End duty",
            ) { AttendanceController.endDuty() }
        }

        // ── live analysis ──
        // ── smart "leave now?" (last 30 min before logout) ──
        val leaveBy = rememberInBackground(now / 60_000, st.today.punches.size, st.status) { LeaveByHolder(AttendanceController.leaveBySuggestion()) }?.s
        var leaveByHidden by rememberSaveable { mutableStateOf(false) }
        if (leaveBy != null && !leaveByHidden) LeaveByCard(leaveBy, onHide = { leaveByHidden = true })
        LeaveNowCard(st, plan, live, now)

        if (stats != null) LiveAnalysis(live, plan, st, stats, usualArrival, commute, monthReport, settings.schedule.maxLunchMinutes, settings.schedule.workDays)

        // ── punches ──
        PunchesCard(st.today.punches, st.today.timeline, now) { punchOpen = true }

        UpdateBanner()
        Spacer(Modifier.height(NavBarClearance))
    }
}

private fun greeting(hour: Int) = when (hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..21 -> "Good evening"
    else -> "Hello"
}

private fun lunchLine(plan: DayPlan?, maxMin: Int): String {
    val taken = plan?.lunchTakenSec ?: 0
    val left = maxMin * 60L - taken
    return if (left >= 0) "${fmtDuration(left)} left of $maxMin min" else "Over by ${fmtDuration(-left)} · added to your logout"
}

// ───────────────────────────── hero ─────────────────────────────

@Composable
private fun LiveHero(status: WorkStatus, tracking: Boolean, officeName: String?, plan: DayPlan?, live: LiveDay, firstInMs: Long?) {
    val (g1, g2) = statusGradient(status)
    val a = animatedColor(g1, "heroA", 700)
    val b = animatedColor(g2, "heroB", 700)
    val white = Color.White
    val soft = Color.White.copy(alpha = 0.82f)
    val shape = RoundedCornerShape(32.dp)
    Column(
        Modifier.fillMaxWidth()
            .shadow(14.dp, shape, ambientColor = b.copy(alpha = 0.32f), spotColor = b.copy(alpha = 0.32f))
            .clip(shape).background(Brush.linearGradient(listOf(a, b))).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.clip(Soft.pillShape).background(Color.White.copy(alpha = 0.2f)).padding(start = 6.dp, end = 12.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PulseDot(white, tracking, 7.dp)
                AnimatedContent(status, transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(150)) }, label = "st") { s ->
                    Text(if (s == WorkStatus.DAY_OFF && plan?.dayOff != null) plan.dayOff else s.label,
                        color = white, style = MaterialTheme.typography.titleSmall)
                }
            }
            Spacer(Modifier.weight(1f))
            Text(officeName ?: "No office set", color = soft, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(14.dp))
        // Ring = progress through the working day (arrival → expected logout)
        val p = animateFloatAsState(live.dayProgress, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 120f), label = "ring")
        Box(Modifier.size(176.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val sw = 14.dp.toPx()
                val d = size.minDimension - sw
                val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
                drawArc(Color.White.copy(alpha = 0.22f), 0f, 360f, false, tl, Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
                drawArc(Color.White, -90f, 360f * p.value, false, tl, Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(hms(live.workedSec), color = white, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
                Text("in office", color = soft, style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HeroTile("NET", fmtDuration(live.netSec), "/ ${fmtDuration(live.netTargetSec)}", Modifier.weight(1f))
            HeroTile("IN", firstInMs?.let { clock12(it) } ?: "—", null, Modifier.weight(1f))
            HeroTile("LOGOUT", clock12(plan?.expectedEnd),
                when {
                    live.overtimeSec > 0 -> "+${fmtDuration(live.overtimeSec)} OT"
                    live.toGoSec != null -> "in ${fmtDuration(live.toGoSec)}"
                    else -> null
                }, Modifier.weight(1f))
        }
        if ((plan?.extraLunchSec ?: 0L) > 0) {
            Spacer(Modifier.height(8.dp))
            Text("Extra lunch +${fmtDuration(plan!!.extraLunchSec)} added to your logout",
                Modifier.clip(Soft.pillShape).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 12.dp, vertical = 7.dp),
                color = white, style = MaterialTheme.typography.labelMedium)
        }
        val hint = when {
            plan?.dayOff != null -> "Marked as ${plan.dayOff} · enjoy your day"
            plan == null || !plan.workDay -> "No work scheduled today"
            plan.start == null -> "Your day starts when you arrive"
            else -> null
        }
        if (hint != null) {
            Spacer(Modifier.height(8.dp))
            Text(hint, Modifier.clip(Soft.pillShape).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 12.dp, vertical = 7.dp),
                color = white, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** A frosted stat tile inside the hero. */
@Composable
private fun HeroTile(label: String, value: String, sub: String?, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.17f)).padding(horizontal = 10.dp, vertical = 10.dp)) {
        Text(label, color = Color.White.copy(alpha = 0.82f), style = MaterialTheme.typography.labelSmall, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(value, color = Color.White, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"), maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(sub ?: " ", color = Color.White.copy(alpha = 0.82f), style = MaterialTheme.typography.labelSmall, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

// ───────────────────────────── live analysis ─────────────────────────────

private val KIND_ORDER = listOf(DayTimeline.Kind.OFFICE, DayTimeline.Kind.LUNCH, DayTimeline.Kind.DUTY, DayTimeline.Kind.OUTSIDE)

@Composable
private fun kindColor(k: DayTimeline.Kind): Color {
    val c = Soft.colors
    return when (k) {
        DayTimeline.Kind.OFFICE -> c.success
        DayTimeline.Kind.LUNCH -> c.warning
        DayTimeline.Kind.DUTY -> Hue.Duty
        DayTimeline.Kind.OUTSIDE -> c.danger
    }
}

private fun kindLabel(k: DayTimeline.Kind) = when (k) {
    DayTimeline.Kind.OFFICE -> "In office"
    DayTimeline.Kind.LUNCH -> "Lunch"
    DayTimeline.Kind.DUTY -> "On duty"
    DayTimeline.Kind.OUTSIDE -> "Outside"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveAnalysis(
    live: LiveDay, plan: DayPlan?, st: com.attendance.tracker.LiveState, stats: AttendanceController.WorkedStats,
    usualArrival: Int?, commute: Pair<Long, Long>?, monthReport: com.attendance.tracker.report.MonthReport?, maxLunchMin: Int, workDays: Set<java.time.DayOfWeek>,
) {
    val c = Soft.colors
    // iOS-style section heading above the card, with the live / closed badge at the right.
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("TODAY'S TIMELINE", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
        val done = st.status == WorkStatus.DAY_COMPLETE
        Row(
            Modifier.clip(Soft.pillShape).background(if (done) c.successSoft else c.dangerSoft).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!done) PulseDot(c.danger, true, 5.dp)
            Text(if (done) "\u2713 DAY CLOSED" else "LIVE", style = MaterialTheme.typography.labelSmall, color = if (done) c.success else c.danger)
        }
    }
    SoftCard {

        // Timeline bar: first IN → expected logout (or now, if later)
        val segs = live.segments
        if (segs.isEmpty()) {
            Text("Your day's timeline appears after your first IN.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        } else {
            val startMs = segs.first().startMs
            val endPlanMs = plan?.expectedEnd?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0L
            val nowMs = segs.last().endMs
            val spanEnd = maxOf(nowMs, endPlanMs)
            val span = (spanEnd - startMs).coerceAtLeast(1).toFloat()
            val track = c.cardMuted
            val colors = segs.map { kindColor(it.kind) }
            Canvas(Modifier.fillMaxWidth().height(16.dp).clip(Soft.pillShape)) {
                drawRect(track)
                segs.forEachIndexed { i, s ->
                    val x0 = (s.startMs - startMs) / span * size.width
                    val x1 = (s.endMs - startMs) / span * size.width
                    drawRect(colors[i], Offset(x0, 0f), Size((x1 - x0).coerceAtLeast(1f), size.height))
                }
                // "now" marker
                val xn = (nowMs - startMs) / span * size.width
                drawRect(Color.White, Offset((xn - 1.5f).coerceAtLeast(0f), 0f), Size(3f, size.height))
            }
            Spacer(Modifier.height(6.dp))
            Row {
                Text(clock12(startMs), style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                Spacer(Modifier.weight(1f))
                Text(if (st.status == WorkStatus.DAY_COMPLETE) "last OUT" else "now", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                Spacer(Modifier.weight(1f))
                Text(if (endPlanMs > nowMs) clock12(endPlanMs) else clock12(nowMs), style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
            }
            Spacer(Modifier.height(10.dp))
            // Legend as columns: coloured dot + name, the time in bold underneath.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                KIND_ORDER.forEach { k ->
                    val sec = live.totals[k] ?: 0L
                    if (sec > 0 || k == DayTimeline.Kind.OFFICE) Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(9.dp).clip(CircleShape).background(kindColor(k)))
                            Spacer(Modifier.width(6.dp))
                            Text(kindLabel(k), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        }
                        Text(fmtDuration(sec), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        // ── tiles: short label, big value, one line of detail; two per row ──
        data class Tile(val icon: String, val label: String, val value: String, val sub: String, val color: Color, val onClick: (() -> Unit)? = null)
        val tiles = mutableListOf<Tile>()
        val banners = mutableListOf<Triple<String, String, Color>>()
        var permDialog by remember { mutableStateOf(false) }
        if (permDialog) PermissionDialog(LocalDate.now()) { permDialog = false }
        val deductAt = AttendanceController.settings.lunchDeductAtMin.let { m -> "%d:%02d %s".format(if ((m / 60) % 12 == 0) 12 else (m / 60) % 12, m % 60, if (m < 720) "AM" else "PM") }

        if (plan?.dayOff == null && segs.isNotEmpty()) {
            val left = (live.netTargetSec - live.netSec).coerceAtLeast(0)
            val permSec = AttendanceController.permissionMin(LocalDate.now()) * 60L
            val lunchOff = (live.workedSec + permSec - live.netSec).coerceAtLeast(0)
            tiles += Tile("\u2705", "Net worked", fmtDuration(live.netSec),
                "of ${fmtDuration(live.netTargetSec)} \u00b7 " + (if (left > 0) "${fmtDuration(left)} to go" else "done \uD83C\uDF89") +
                    "\n${fmtDuration(live.workedSec)} in office" + (if (lunchOff > 0) " \u2212 ${fmtDuration(lunchOff)} lunch" else "") +
                    (if (permSec > 0) " + ${fmtDuration(permSec)} permission" else ""),
                if (left == 0L) c.success else c.accent)
        }
        when {
            plan?.dayOff != null -> {}
            live.overtimeSec > 0 && st.presence == Presence.INSIDE ->
                tiles += Tile("\u23F1", "Overtime", "+${fmtDuration(live.overtimeSec)}", "logout was ${clock12(plan?.expectedEnd)}", Hue.Duty)
            live.toGoSec != null ->
                tiles += Tile("\uD83C\uDFC1", "Logout", clock12(plan?.expectedEnd), "${fmtDuration(live.toGoSec)} to go", c.accent)
            plan?.start == null && plan?.workDay == true ->
                banners += Triple("\u23F1", "Day not started \u00b7 logout = arrival + ${fmtDuration(stats.targetSec)} net + ${AttendanceController.settings.settings.value.schedule.maxLunchMinutes}m lunch", c.textSecondary)
        }
        if (plan?.start != null && plan.dayOff == null) {
            val taken = plan.lunchTakenSec
            tiles += when {
                st.lunch.active -> Tile("\uD83C\uDF74", "Lunch", "On break", "${fmtDuration(taken)} so far", c.warning)
                taken == 0L -> Tile("\uD83C\uDF74", "Lunch", "Not taken", "${maxLunchMin}m comes off at $deductAt", c.textSecondary)
                taken <= maxLunchMin * 60L -> Tile("\uD83C\uDF74", "Lunch", fmtDuration(taken), "unused ${fmtDuration(maxLunchMin * 60L - taken)} deducted", c.warning)
                else -> Tile("\uD83C\uDF74", "Lunch", "+${fmtDuration(taken - maxLunchMin * 60L)} over", "logout moved later", c.danger)
            }
        }
        run {
            val allowance = AttendanceController.settings.permissionMonthMin
            if (allowance > 0) {
                val used = AttendanceController.settings.permissionUsedInMonth(LocalDate.now().toString())
                val left = (allowance - used).coerceAtLeast(0)
                tiles += Tile("\u23F3", "Permission", "${fmtDuration(left * 60L)} left", "of ${fmtDuration(allowance * 60L)} this month \u00b7 tap",
                    if (left == 0) c.danger else Hue.Permission) { permDialog = true }
            }
        }
        // This month so far: time worked against the net target for every working day up to today
        // (weekly offs, holidays and leave have no target; a half day has half).
        monthReport?.let { r ->
            val todayD = LocalDate.now()
            val upToToday = r.days.filter { !it.date.isAfter(todayD) }
            val monthWorked = upToToday.sumOf { it.workedSec }
            val monthTarget = upToToday.sumOf { d ->
                val working = d.date.dayOfWeek in workDays && d.holiday == null && d.mark?.fullDayOff != true
                if (!working) 0L else if (d.mark == com.attendance.tracker.core.DayMark.HALF_DAY) stats.targetSec / 2 else stats.targetSec
            }
            if (monthTarget > 0) tiles += Tile("\uD83D\uDCC8", "This month", fmtDuration(monthWorked),
                "of ${fmtDuration(monthTarget)} \u00b7 ${monthWorked * 100 / monthTarget}%", c.accent)
        }
        val balance = rememberCachedInBackground("weekBalance", LocalDate.now(), st.today.punches.size) { AttendanceController.weekBalanceSec() } ?: 0L
        if (kotlin.math.abs(balance) >= 60) {
            val end = plan?.expectedEnd
            tiles += if (balance > 0) Tile("\u2696", "Week balance", "+${fmtDuration(balance)}",
                if (end != null && plan?.dayOff == null) "could leave ${clock12(end.minusSeconds(balance))}" else "ahead this week", c.success)
            else Tile("\u2696", "Week balance", "\u2212${fmtDuration(-balance)}", "behind this week", c.warning)
        }
        stats.avgSec?.let { tiles += Tile("\uD83D\uDCCA", "30-day average", fmtDuration(it), "target ${fmtDuration(stats.targetSec)}",
            if (it >= stats.targetSec) c.success else c.warning) }
        val firstIn = st.today.punches.firstOrNull { it.type == EventType.CHECK_IN }?.timeMs
        if (firstIn != null) {
            val t = LocalDateTime.ofInstant(Instant.ofEpochMilli(firstIn), ZoneId.systemDefault())
            val diff = usualArrival?.let { (t.hour * 60 + t.minute) - it }
            tiles += Tile("\uD83C\uDF05", "Arrived", clock12(t), when {
                diff == null -> "first IN today"
                diff <= -5 -> "${-diff} min earlier than usual"
                diff >= 5 -> "$diff min later than usual"
                else -> "your usual time"
            }, if ((diff ?: 0) >= 5) c.warning else c.success)
        }
        commute?.let { (min, left) ->
            tiles += Tile("\uD83D\uDE97", "Commute", "$min min", "left home ${clock12(left)}", c.textSecondary)
        }
        if (st.status == WorkStatus.OUTSIDE_OFFICE) {
            val lastOut = st.today.punches.lastOrNull()?.takeIf { it.type == EventType.CHECK_OUT }?.timeMs
            if (lastOut != null) banners += Triple("\uD83D\uDEB6", "Outside for ${fmtDuration((System.currentTimeMillis() - lastOut) / 1000)} \u00b7 not counted as worked", c.danger)
        }

        // Only the numbers you act on show at first; the rest is one tap away.
        val keyLabels = setOf("This month", "Week balance", "Permission", "Overtime")
        val primary = tiles.filter { it.label in keyLabels }
        val extra = tiles.filter { it.label !in keyLabels }
        var showDetails by rememberSaveable { mutableStateOf(false) }
        val shown = if (showDetails) primary + extra else primary
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            banners.forEach { (icon, text, color) ->
                Row(Modifier.fillMaxWidth().clip(Soft.tileShape).background(color.copy(alpha = 0.10f)).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(icon, Modifier.width(24.dp), style = MaterialTheme.typography.titleSmall)
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                }
            }
            shown.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { t ->
                        Column(
                            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(t.color.copy(alpha = 0.09f))
                                .then(if (t.onClick != null) Modifier.pressScale(t.onClick) else Modifier)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(t.icon, style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.width(6.dp))
                                Text(t.label, style = MaterialTheme.typography.labelMedium, color = c.textSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(t.value, style = MaterialTheme.typography.titleLarge, color = c.textPrimary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(t.sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (extra.isNotEmpty()) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                MiniAction(if (showDetails) "Hide details \u25B4" else "Show details \u25BE") { showDetails = !showDetails }
            }
        }
    }
}

// ───────────────────────────── small cards ─────────────────────────────

@Composable
private fun QuestionCard(title: String, text: String, yes: String, no: String, tint: Color, onYes: () -> Unit, onNo: () -> Unit) {
    val c = Soft.colors
    val head = title.substringBefore(" \u00b7 ")
    val sub = title.substringAfter(" \u00b7 ", "")
    SoftCard(color = tint.copy(alpha = 0.10f), padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(tint), contentAlignment = Alignment.Center) {
                Text("\u23F1", fontSize = 22.sp, color = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(head, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
        Spacer(Modifier.height(14.dp))
        SoftButton(yes, onYes, colors = tint to tint)
        Spacer(Modifier.height(8.dp))
        SoftGhostButton(no, onNo, tint = tint, background = c.card)
    }
}

@Composable
private fun ActiveCard(title: String, sub: String, timer: String, tint: Color, bg: Color, action: String, onAction: () -> Unit) {
    val c = Soft.colors
    SoftCard(color = bg, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            Text(timer, style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"), color = tint)
        }
        Spacer(Modifier.height(12.dp))
        SoftButton(action, onAction, colors = tint to tint)
    }
}

@Composable
private fun DutyReasonDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val c = Soft.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("On duty — what for?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Time out on official work counts as worked hours.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                DUTY_REASONS.forEach { r ->
                    Text(r, Modifier.fillMaxWidth().clip(Soft.tileShape).background(c.cardMuted).pressScale { onPick(r) }.padding(14.dp),
                        style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        shape = RoundedCornerShape(28.dp), containerColor = c.card,
    )
}

/** Every IN / OUT of the day with gate, verified badge and time spent inside. */
@Composable
private fun PunchesCard(punches: List<AttendanceEvent>, timeline: List<AttendanceEvent>, nowMs: Long, onAdd: () -> Unit) {
    val c = Soft.colors
    // iOS grouped list: small caps heading with the count, one inset group, a note underneath.
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("PUNCHES TODAY", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
        Text("${punches.size}", style = MaterialTheme.typography.labelLarge, color = c.accent)
    }
    SoftCard(padding = 0.dp) {
        if (punches.isEmpty()) {
            Text("No punches yet. Your first IN is recorded as soon as you enter the office.",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        }
        punches.forEachIndexed { i, e ->
            val isIn = e.type == EventType.CHECK_IN
            val manual = e.detail.startsWith(AttendanceController.MANUAL_PREFIX)
            val verified = e.detail.contains(TrustChecks.VERIFIED)
            val unverified = e.detail.contains(TrustChecks.NOT_VERIFIED)
            val gate = Regex("via (.+?)( \\(|$| ·)").find(e.detail)?.groupValues?.get(1)
            val approx = e.detail.contains("approximate")
            var fixOpen by remember { mutableStateOf(false) }
            if (fixOpen) PunchSheet(e) { fixOpen = false }
            if (i > 0) Box(Modifier.padding(start = 66.dp).fillMaxWidth().height(0.5.dp).background(c.hairline))
            Row(Modifier.fillMaxWidth().rowPress { fixOpen = true }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(if (isIn) c.successSoft else c.dangerSoft), contentAlignment = Alignment.Center) {
                    Text(if (isIn) "\u2198" else "\u2197", color = if (isIn) c.success else c.danger, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text((if (approx) "~" else "") + clock12(e.timeMs) + if (isIn) "" else "  OUT", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Text(
                        when {
                            manual -> e.detail.removePrefix(AttendanceController.MANUAL_PREFIX)
                            !isIn -> {
                                // what the outing was: lunch by default, On duty if you marked it
                                val back = punches.getOrNull(i + 1)?.takeIf { it.type == EventType.CHECK_IN }
                                val mins = back?.let { (it.timeMs - e.timeMs) / 60_000 }
                                val kind = back?.let { b ->
                                    when {
                                        timeline.any { (it.type == EventType.DUTY_START || it.type == EventType.DUTY_END) && it.timeMs in e.timeMs..b.timeMs } -> "On duty"
                                        timeline.any { (it.type == EventType.LUNCH_START || it.type == EventType.LUNCH_END) && it.timeMs in e.timeMs..b.timeMs } -> "Lunch"
                                        else -> if ((mins ?: 0L) >= 10) "Lunch" else "Out"
                                    }
                                } ?: "Out now"
                                (gate ?: "Office boundary") + " \u00b7 " + kind + (mins?.let { " \u00b7 $it min" } ?: "")
                            }
                            else -> gate ?: "Office boundary"
                        },
                        style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    when {
                        manual -> Text("Manual", style = MaterialTheme.typography.labelSmall, color = c.warning)
                        verified -> Text("\u2713 Verified", style = MaterialTheme.typography.labelSmall, color = c.success)
                        unverified -> Text("\u26A0 " + e.detail.substringAfter(TrustChecks.NOT_VERIFIED),
                            style = MaterialTheme.typography.labelSmall, color = c.warning, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
                if (isIn) {
                    val outMs = punches.getOrNull(i + 1)?.timeMs
                    val dur = ((outMs ?: nowMs) - e.timeMs) / 1000
                    Text(if (outMs == null) "${hms(dur)}\ninside" else fmtDuration(dur),
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = if (outMs == null) c.success else c.textSecondary, textAlign = TextAlign.End)
                }
                if (manual) Text("\u2715", Modifier.clip(CircleShape).pressScale { AttendanceController.deleteManualPunch(e) }.padding(8.dp),
                    color = c.textSecondary, style = MaterialTheme.typography.labelMedium)
                else Text("\u203A", Modifier.padding(start = 8.dp), color = c.textSecondary.copy(alpha = 0.5f), fontSize = 20.sp)
            }
        }
        if (punches.isNotEmpty()) Box(Modifier.padding(start = 66.dp).fillMaxWidth().height(0.5.dp).background(c.hairline))
        Row(Modifier.fillMaxWidth().rowPress(onAdd).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
                Text("+", color = c.accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Text("Add missed punch", style = MaterialTheme.typography.titleMedium, color = c.accent)
        }
    }
    if (punches.isNotEmpty()) Text(
        "Tap a punch to edit it" + if (punches.any { it.type == EventType.CHECK_OUT }) ". Tap an OUT to mark that outing as On duty." else ".",
        Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.labelSmall, color = c.textSecondary,
    )
}

/** Where the phone thinks you are right now (shown under Settings \u2192 Auto-punch). */
@Composable
internal fun LocationCard(st: com.attendance.tracker.LiveState, maxAcc: Float, nowMs: Long) {
    val c = Soft.colors
    SoftCard(padding = 16.dp) {
        val acc = st.lastFix?.accuracyM?.takeIf { it < 1e6f }
        val (q, qc, qbg) = when {
            acc == null -> Triple("Waiting", c.textSecondary, c.cardMuted)
            acc <= 10f -> Triple("Excellent", c.success, c.successSoft)
            acc <= 25f -> Triple("Good", c.success, c.successSoft)
            acc <= maxAcc -> Triple("Fair", c.warning, c.warningSoft)
            else -> Triple("Weak", c.danger, c.dangerSoft)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                CardHeader(painterResource(R.drawable.ic_target), "Location", acc?.let { "GPS ±${it.toInt()} m" } ?: "No GPS reading yet")
            }
            Pill(q, qc, qbg)
        }
        Spacer(Modifier.height(8.dp))
        val edge = st.edgeDistanceM
        InfoLine("Office boundary", edge?.let { if (it <= 0) "${(-it).toInt()} m inside" else "${it.toInt()} m outside" } ?: "—",
            if (edge == null) c.textSecondary else if (edge <= 0) c.success else c.warning)
        val last = listOfNotNull(st.lastAcceptedMs, st.lastFix?.timeMs).maxOrNull()
        InfoLine("Last check", last?.let { "${((nowMs - it) / 1000).coerceAtLeast(0)}s ago" } ?: "—")
        st.lastGateUsed?.let { InfoLine("Last gate used", it) }
    }
}

/** "Leave by" planner: pick a time and see whether it works, and what permission it would need. */
@Composable
private fun LeaveByDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = Soft.colors
    val today = LocalDate.now()
    val nowT = java.time.LocalDateTime.now()
    val end = AttendanceController.state.value.plan?.expectedEnd
    var minutes by remember { mutableStateOf(((end ?: nowT.plusHours(1)).let { it.hour * 60 + it.minute }).coerceAtMost(23 * 60 + 59)) }
    val atMs = today.atStartOfDay(java.time.ZoneId.systemDefault()).plusMinutes(minutes.toLong()).toInstant().toEpochMilli()
    val net = AttendanceController.projectedNetAt(atMs)
    val target = AttendanceController.netTargetSec(today)
    val short = (target - net).coerceAtLeast(0)
    val balance = rememberCachedInBackground("weekBalance", Unit) { AttendanceController.weekBalanceSec() } ?: 0L
    val permLeft = AttendanceController.permissionLeftMin(today) - AttendanceController.permissionMin(today)
    val needMin = (((short + 59) / 60 + 29) / 30 * 30).toInt()
    fun clk(m: Int) = "%d:%02d %s".format(if ((m / 60) % 12 == 0) 12 else (m / 60) % 12, m % 60, if (m < 720) "AM" else "PM")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Leave by\u2026") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(
                    Modifier.fillMaxWidth().clip(Soft.tileShape).background(c.accentSoft)
                        .pressScale { android.app.TimePickerDialog(ctx, { _, h, m -> minutes = h * 60 + m }, minutes / 60, minutes % 60, false).show() }
                        .padding(14.dp),
                ) {
                    Text("I want to leave at", style = MaterialTheme.typography.labelMedium, color = c.accent)
                    Text(clk(minutes), style = MaterialTheme.typography.headlineSmall, color = c.textPrimary)
                }
                Text("Net by then: ${fmtDuration(net)} of ${fmtDuration(target)}", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                Text(
                    when {
                        short == 0L -> "\u2705 That works \u2014 your hours are complete by then."
                        balance >= short -> "\u2696 ${fmtDuration(short)} short, but your week balance (+${fmtDuration(balance)}) covers it."
                        permLeft >= needMin -> "\u23F1 ${fmtDuration(short)} short \u2014 use ${fmtDuration(needMin * 60L)} permission (${fmtDuration(permLeft * 60L)} left), or arrive ${fmtDuration(short)} earlier tomorrow."
                        else -> "\u26A0 ${fmtDuration(short)} short and only ${fmtDuration(permLeft.coerceAtLeast(0) * 60L)} permission left. Stay until ${end?.let { clk(it.hour * 60 + it.minute) } ?: "your logout"}."
                    },
                    style = MaterialTheme.typography.bodyMedium, color = if (short == 0L) c.success else c.textPrimary,
                )
            }
        },
        confirmButton = {
            if (short > 0 && balance < short && permLeft >= needMin) TextButton(onClick = {
                AttendanceController.setPermission(today, AttendanceController.permissionMin(today) + needMin)
                Toast.makeText(ctx, "${fmtDuration(needMin * 60L)} permission added \u00b7 logout moved earlier", Toast.LENGTH_LONG).show()
                onDismiss()
            }) { Text("Use ${fmtDuration(needMin * 60L)} permission") }
            else TextButton(onClick = onDismiss) { Text("OK") }
        },
        dismissButton = { if (short > 0 && balance < short && permLeft >= needMin) TextButton(onClick = onDismiss) { Text("Cancel") } },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp), containerColor = c.card,
    )
}

/**
 * From 30 minutes before logout: the exact time you can leave, and the earlier options that
 * still complete your day (week balance, permission), with one tap to use permission.
 */
@Composable
private fun LeaveNowCard(st: com.attendance.tracker.LiveState, plan: DayPlan?, live: LiveDay, nowMs: Long) {
    val ctx = LocalContext.current
    val c = Soft.colors
    val end = plan?.expectedEnd ?: return
    if (st.status != WorkStatus.IN_OFFICE || plan.dayOff != null) return
    val endMs = end.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val minsLeft = (endMs - nowMs) / 60_000
    if (minsLeft !in 0..30) return
    val today = LocalDate.now()
    val balance = rememberCachedInBackground("weekBalance", today, st.today.punches.size) { AttendanceController.weekBalanceSec() } ?: 0L
    val permLeft = AttendanceController.permissionLeftMin(today) - AttendanceController.permissionMin(today)
    val short = (live.netTargetSec - live.netSec).coerceAtLeast(0)
    val needMin = (((short + 59) / 60 + 29) / 30 * 30).toInt()
    SoftCard(color = c.successSoft) {
        Text("\uD83C\uDFC1 You can leave at ${clock12(end)}", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
        Text("$minsLeft min to go \u00b7 net ${fmtDuration(live.netSec)} of ${fmtDuration(live.netTargetSec)}",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        if (balance > 0) Text("\u2696 With your week balance (+${fmtDuration(balance)}) you could leave at ${clock12(end.minusSeconds(minOf(balance, short)))}",
            Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
        if (short > 0 && permLeft >= needMin) {
            Spacer(Modifier.height(8.dp))
            MiniAction("Leave now \u00b7 use ${fmtDuration(needMin * 60L)} permission") {
                AttendanceController.setPermission(today, AttendanceController.permissionMin(today) + needMin)
                Toast.makeText(ctx, "${fmtDuration(needMin * 60L)} permission added", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

private class ActionTile(val icon: String, val label: String, val color: Color, val active: Boolean = false, val onClick: () -> Unit)

/** One quick action: icon in a soft circle with a short label underneath; filled when active. */
@Composable
private fun ActionTileView(a: ActionTile, modifier: Modifier) {
    val c = Soft.colors
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).pressScale(a.onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // App-icon style rounded square; a filled square marks an action that is switched on.
        Box(Modifier.size(54.dp).clip(RoundedCornerShape(17.dp)).background(a.color.copy(alpha = if (a.active) 0.34f else 0.14f)),
            contentAlignment = Alignment.Center) {
            Text(a.icon, fontSize = 24.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(a.label, style = MaterialTheme.typography.labelMedium, color = if (a.active) a.color else c.textPrimary,
            textAlign = TextAlign.Center, maxLines = 2, lineHeight = 14.sp)
    }
}

/** Wrapper so "no suggestion" (null) is a real value that replaces an older suggestion. */
private data class LeaveByHolder(val s: com.attendance.tracker.LeaveBySuggestion?)

/** One card for everything that needs a look: missed OUT, short days, unmarked absences, removed false OUTs. */
