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
import androidx.compose.foundation.layout.heightIn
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

private fun granted(ctx: Context, p: String) =
    ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

private val dateFmt = DateTimeFormatter.ofPattern("EEEE, d MMMM")
private val DUTY_REASONS = listOf("Client visit", "Bank", "Site work", "Training", "Delivery", "Other official work")

private fun clock12(t: LocalDateTime?): String = t?.let {
    "%d:%02d %s".format(if (it.hour % 12 == 0) 12 else it.hour % 12, it.minute, if (it.hour < 12) "AM" else "PM")
} ?: "—"

private fun clock12(ms: Long?): String = ms?.let { clock12(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault())) } ?: "—"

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

    var health by remember { mutableStateOf<HealthReport?>(null) }
    LaunchedEffect(permTick, st.trackingOn) {
        while (true) { health = runCatching { HealthCheck.run(ctx) }.getOrNull(); delay(60_000) }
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
        confirmButton = { androidx.compose.material3.TextButton(onClick = { Undoable.endLunch(); confirmEndLunch = false }) { Text("End lunch") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmEndLunch = false }) { Text("Keep lunch on") } },
    )
    if (leaveOpen) ApplyLeaveDialog { leaveOpen = false }
    // App-icon shortcuts and voice actions land here.
    LaunchedEffect(UiChrome.shortcut) {
        when (UiChrome.shortcut) {
            "lunch" -> if (AttendanceController.state.value.lunch.active) Undoable.endLunch()
                else Undoable.startLunch()?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
            "missed" -> punchOpen = true
            "leave" -> leaveOpen = true
            "leaveby" -> planOpen = true
        }
        UiChrome.shortcut = null
    }
    if (permOpen) PermissionDialog(LocalDate.now()) { permOpen = false }
    if (planOpen) LeaveByDialog { planOpen = false }
    var whyOpen by remember { mutableStateOf(false) }
    if (whyOpen) WhyNoPunchDialog { whyOpen = false }
    if (markOpen) DayMarkDialog(LocalDate.now()) { markOpen = false }
    if (punchOpen) ManualPunchDialog(LocalDate.now()) { punchOpen = false }
    if (dutyOpen) DutyReasonDialog(onPick = { AttendanceController.confirmPendingDuty(it); dutyOpen = false }, onDismiss = { dutyOpen = false })

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // ── header ──
        Row(Modifier.padding(top = 6.dp, start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(live.now.format(dateFmt), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                Text(greeting(live.now.hour), style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "%d:%02d:%02d".format(if (live.now.hour % 12 == 0) 12 else live.now.hour % 12, live.now.minute, live.now.second),
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), color = c.textPrimary,
                )
                Text(if (live.now.hour < 12) "AM" else "PM", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
            }
        }

        // ── paused / setup problems ──
        AnimatedVisibility(!st.trackingOn, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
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
                    Icon(rememberVectorPainter(Icons.Filled.PlayArrow), null, tint = c.onAccent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Start", color = c.onAccent, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        health?.let { h ->
            AnimatedVisibility(st.trackingOn && h.score < 85, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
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
                    }.padding(12.dp), color = c.textSecondary)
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
                com.attendance.tracker.ReviewKind.GAP -> ManualPunchDialog(item.date, initialIn = true) { done() }
                else -> {}
            }
        }
        if (review.isNotEmpty()) ReviewCard(review,
            onAct = { item ->
                if (item.kind == com.attendance.tracker.ReviewKind.GLITCH) { AttendanceController.settings.reviewAckMs = item.atMs; reviewTick++ }
                else {
                    // A tracking gap is answered once you've looked at it: it doesn't come back after the punch is added.
                    if (item.kind == com.attendance.tracker.ReviewKind.GAP) AttendanceController.settings.reviewDismissed = AttendanceController.settings.reviewDismissed + item.key
                    reviewDialog = item
                }
            },
            onDismiss = { item -> AttendanceController.settings.reviewDismissed = AttendanceController.settings.reviewDismissed + item.key; reviewTick++ })

        SetupCoachCard(permTick, onOpenSetup)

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
                tint = c.teal,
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

        // ── quick actions: a grid of tiles, 4 per row, all visible at once ──
        val permToday = AttendanceController.permissionMin(LocalDate.now())
        val daily = listOf(
            if (st.lunch.active) ActionTile("\u2705", "Back from\nlunch", c.success, true) {
                if (System.currentTimeMillis() - st.lunch.startedAtMs < 2 * 60_000) confirmEndLunch = true else Undoable.endLunch()
            }
            else ActionTile("\uD83C\uDF74", "Lunch", c.warning) {
                Undoable.startLunch()?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
            },
            if (st.duty != null) ActionTile("\u2705", "End\nduty", c.violet, true) { AttendanceController.endDuty() }
            else ActionTile("\uD83D\uDCBC", "On duty", c.violet) { dutyOpen = true },
            ActionTile("\u270E", "Missed\npunch", c.accent) { punchOpen = true },
            ActionTile("\u21AA", "Share\ntoday", c.success) {
                runCatching { ctx.startActivity(AttendanceController.shareIntent(AttendanceController.summaryText(LocalDate.now()))) }
            },
        )
        val more = listOf(
            ActionTile("\u23F1", if (permToday > 0) "Permission\n${if (permToday % 60 == 0) "${permToday / 60}h" else "${permToday / 60}h ${permToday % 60}m"}" else "Permission",
                c.teal, permToday > 0) { permOpen = true },
            ActionTile("\uD83C\uDFD6", "Apply\nleave", c.plum) { leaveOpen = true },
            ActionTile("\uD83D\uDEAA", "Leave by\u2026", c.gold) { planOpen = true },
            ActionTile("\uD83D\uDCC5", plan?.dayOff ?: "Mark\nday", c.accent, plan?.dayOff != null) { markOpen = true },
        )
        var moreActions by rememberSaveable { mutableStateOf(false) }
        SoftCard(padding = 10.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                daily.forEach { a -> ActionTileView(a, Modifier.weight(1f)) }
            }
            if (moreActions) {
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    more.forEach { a -> ActionTileView(a, Modifier.weight(1f)) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                MiniAction(if (moreActions) "Less \u25B4" else "More \u25BE") { moreActions = !moreActions }
                MiniAction("\uD83D\uDD0D No punch?") { whyOpen = true }
            }
        }

        // ── active lunch / duty ──
        if (st.lunch.active) ActiveCard(
            "On lunch since ${clock12(st.lunch.startedAtMs)}",
            lunchLine(plan, settings.schedule.maxLunchMinutes),
            hms((now - st.lunch.startedAtMs) / 1000), c.warning, c.warningSoft, "I'm back",
        ) { if (System.currentTimeMillis() - st.lunch.startedAtMs < 2 * 60_000) confirmEndLunch = true else Undoable.endLunch() }
        st.duty?.let { (since, reason) ->
            ActiveCard(
                "On duty · $reason", "Since ${clock12(since)} · counts as worked time",
                hms((now - since) / 1000), c.violet, c.violetSoft, "End duty",
            ) { AttendanceController.endDuty() }
        }

        // ── Today: day bar, net worked, leave-by notes and the numbers you act on ──
        val leaveBy = rememberInBackground(now / 60_000, st.today.punches.size, st.status) { LeaveByHolder(AttendanceController.leaveBySuggestion()) }?.s
        var leaveByHidden by rememberSaveable { mutableStateOf(false) }
        val dayDone = st.status == WorkStatus.DAY_COMPLETE && live.netSec >= live.netTargetSec
        // One Today card: "you can leave at" and "day complete" sit at its top instead of as extra cards.
        if (stats != null) LiveAnalysis(live, plan, st, stats, usualArrival, commute, monthReport, settings.schedule.maxLunchMinutes, settings.schedule.workDays) {
            if (dayDone) DayCompleteNote(live.netSec, live.netTargetSec, (live.netSec - live.netTargetSec).coerceAtLeast(0))
            if (leaveBy != null && !leaveByHidden) LeaveByNote(leaveBy, onHide = { leaveByHidden = true })
            else LeaveNowNote(st, plan, live, now)
        }
        else SkeletonCards(listOf(150, 120))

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
    val a = animatedColor(g1, "heroA")
    val b = animatedColor(g2, "heroB")
    val white = Color.White
    val soft = Color.White.copy(alpha = 0.8f)
    Column(
        Modifier.fillMaxWidth()
            .shadow(26.dp, Soft.cardShape, ambientColor = b.copy(alpha = 0.45f), spotColor = b.copy(alpha = 0.45f))
            .clip(Soft.cardShape).background(Brush.linearGradient(listOf(a, b))).padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PulseDot(white, tracking, 7.dp)
            AnimatedContent(status, transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(150)) }, label = "st") { s ->
                Text(if (s == WorkStatus.DAY_OFF && plan?.dayOff != null) plan.dayOff else s.label,
                    color = white, style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.weight(1f))
            Text(officeName ?: "No office set", Modifier.padding(start = 8.dp), color = soft, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            // Ring = progress through the working day (arrival → expected logout)
            val p by animateFloatAsState(live.dayProgress, tween(800), label = "ring")
            Box(Modifier.size(136.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val sw = 10.dp.toPx()
                    val d = size.minDimension - sw
                    val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
                    drawArc(Color.White.copy(alpha = 0.22f), 0f, 360f, false, tl, Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
                    drawArc(Color.White, -90f, 360f * p, false, tl, Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // The clock must fit inside the ring even with the phone's largest text size.
                    val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale
                    Text(hms(live.workedSec), color = white, fontSize = (22f * minOf(fs, 1.05f) / fs).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
                    Text("in office", color = soft, style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceEvenly) {
                HeroStat("NET WORKED", fmtDuration(live.netSec), white, soft, sub = "/ ${fmtDuration(live.netTargetSec)}", inline = true)
                HeroStat("IN", firstInMs?.let { clock12(it) } ?: "—", white, soft)
                HeroStat(
                    "LOGOUT",
                    clock12(plan?.expectedEnd),
                    white, soft,
                    sub = listOfNotNull(
                        when {
                            live.overtimeSec > 0 -> "+${fmtDuration(live.overtimeSec)} overtime"
                            live.toGoSec != null -> "in ${fmtDuration(live.toGoSec)}"
                            else -> null
                        },
                        (plan?.extraLunchSec ?: 0L).takeIf { it > 0 }?.let { "+${fmtDuration(it)} lunch" },
                    ).joinToString(" \u00b7 ").ifEmpty { null },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        val hint = when {
            plan?.dayOff != null -> "Marked as ${plan.dayOff} · enjoy your day"
            plan == null || !plan.workDay -> "No work scheduled today"
            plan.start == null -> "Your day starts when you arrive"
            else -> null
        }
        if (hint != null) Text(
            hint,
            Modifier.clip(Soft.pillShape).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 12.dp, vertical = 7.dp),
            color = white, style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun HeroStat(label: String, value: String, fg: Color, soft: Color, sub: String? = null, inline: Boolean = false) {
    Column {
        Text(label, color = soft, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, color = fg, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (sub != null && inline) Text("  $sub", color = soft, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 2.dp))
        }
        if (sub != null && !inline) Text(sub, color = soft, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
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
        DayTimeline.Kind.DUTY -> c.violet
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
    notes: @Composable () -> Unit = {},
) {
    val c = Soft.colors
    SoftCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Today", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            val done = st.status == WorkStatus.DAY_COMPLETE
            Row(
                Modifier.clip(Soft.pillShape).background(if (done) c.successSoft else c.dangerSoft).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!done) PulseDot(c.danger, true, 5.dp)
                Text(if (done) "\u2713 DAY CLOSED" else "LIVE", style = MaterialTheme.typography.labelSmall, color = if (done) c.success else c.danger)
            }
        }
        Spacer(Modifier.height(14.dp))
        notes()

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
            var breakdown by remember { mutableStateOf(false) }
            if (breakdown) DayBreakdownSheet(live, st) { breakdown = false }
            Canvas(Modifier.fillMaxWidth().height(18.dp).clip(Soft.pillShape).pressScale { breakdown = true }) {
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
            Text("Tap the bar for the full breakdown and how each punch was found", Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                KIND_ORDER.forEach { k ->
                    val sec = live.totals[k] ?: 0L
                    if (sec > 0 || k == DayTimeline.Kind.OFFICE) Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(kindColor(k)))
                        Spacer(Modifier.width(6.dp))
                        Text("${kindLabel(k)} ${fmtDuration(sec)}", style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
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
                tiles += Tile("\u23F1", "Overtime", "+${fmtDuration(live.overtimeSec)}", "logout was ${clock12(plan?.expectedEnd)}", c.violet)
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
                    if (left == 0) c.danger else c.teal) { permDialog = true }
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
                    Text(icon, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleSmall)
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                }
            }
            shown.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { t ->
                        Column(
                            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(c.cardMuted)
                                .then(if (t.onClick != null) Modifier.pressScale(t.onClick) else Modifier)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(t.icon, style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.width(6.dp))
                                Text(t.label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = c.textSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                if (t.color != c.textSecondary) Box(Modifier.size(8.dp).clip(CircleShape).background(t.color))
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
                MiniAction(if (showDetails) "Hide details \u25B4" else "More details \u25BE") { showDetails = !showDetails }
            }
        }
    }
}

// ───────────────────────────── day breakdown ─────────────────────────────

/** Opened by tapping the day bar: each part of the day, the sum behind net worked, and how each punch was found. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun DayBreakdownSheet(live: LiveDay, st: com.attendance.tracker.LiveState, onDismiss: () -> Unit) {
    val c = Soft.colors
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val today = LocalDate.now()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${today.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())} ${today.dayOfMonth} " +
                    today.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()),
                    Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, color = c.textPrimary)
                val done = live.netSec >= live.netTargetSec
                Text(if (done) "Target reached" else "${fmtDuration(live.netTargetSec - live.netSec)} to go",
                    Modifier.clip(Soft.pillShape).background((if (done) c.success else c.accent).copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium, color = if (done) c.success else c.accent)
            }
            // Each part of the day, in order.
            live.segments.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(kindColor(s.kind)))
                    Spacer(Modifier.width(10.dp))
                    Text("${kindLabel(s.kind)}  ${clock12(s.startMs)} \u2013 ${clock12(s.endMs)}", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                    Text(fmtDuration((s.endMs - s.startMs) / 1000), style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = c.textPrimary)
                }
            }
            androidx.compose.material3.HorizontalDivider(color = c.cardMuted)
            // The sum behind Net worked, the same numbers the Today card uses.
            val office = live.totals[DayTimeline.Kind.OFFICE] ?: 0L
            val duty = live.totals[DayTimeline.Kind.DUTY] ?: 0L
            val perm = AttendanceController.permissionMin(today) * 60L
            val lunchOff = (office + duty + perm - live.netSec).coerceAtLeast(0)
            val allowance = AttendanceController.lunchAllowanceSec(today)
            @Composable fun line(label: String, value: String, color: Color = c.textPrimary, bold: Boolean = false) =
                Row { Text(label, Modifier.weight(1f), style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                    Text(value, style = (if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium).copy(fontFeatureSettings = "tnum"),
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = color) }
            line("In office", fmtDuration(office))
            if (duty > 0) line("On duty", "+ ${fmtDuration(duty)}")
            if (perm > 0) line("Permission", "+ ${fmtDuration(perm)}")
            line("Break taken (lunch + outings)", fmtDuration(live.lunchTakenSec), c.textSecondary)
            if (lunchOff > 0) line("Unused lunch (${fmtDuration(allowance)} \u2212 ${fmtDuration(live.lunchTakenSec.coerceAtMost(allowance))})", "\u2212 ${fmtDuration(lunchOff)}", c.danger)
            else if (live.lunchTakenSec < allowance) Text("The unused part of the ${fmtDuration(allowance)} lunch comes off after lunch or at " +
                AttendanceController.settings.lunchDeductAtMin.let { m -> "%d:%02d %s".format(if ((m / 60) % 12 == 0) 12 else (m / 60) % 12, m % 60, if (m < 720) "AM" else "PM") } + ".",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            line("Net worked", fmtDuration(live.netSec), bold = true)
            val diff = live.netSec - live.netTargetSec
            line("vs ${fmtDuration(live.netTargetSec)} target", if (diff >= 0) "+ ${fmtDuration(diff)}" else "\u2212 ${fmtDuration(-diff)}",
                if (diff >= 0) c.success else c.warning)
            androidx.compose.material3.HorizontalDivider(color = c.cardMuted)
            DetectionList(st.today.punches)
        }
    }
}

// ───────────────────────────── small cards ─────────────────────────────

@Composable
private fun QuestionCard(title: String, text: String, yes: String, no: String, tint: Color, onYes: () -> Unit, onNo: () -> Unit) {
    val c = Soft.colors
    SoftCard(color = tint.copy(alpha = 0.10f), padding = 16.dp) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton(yes, onYes, Modifier.weight(1f), colors = tint.copy(alpha = 0.85f) to tint)
            SoftGhostButton(no, onNo, Modifier.weight(1f), tint = c.textSecondary, background = c.card)
        }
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
            Text(timer, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), color = tint)
        }
        Spacer(Modifier.height(10.dp))
        SoftButton(action, onAction, colors = tint.copy(alpha = 0.85f) to tint)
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
    SoftCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { CardHeader(painterResource(R.drawable.ic_gate), "Punches today", "Recorded automatically at the gate") }
            Pill("${punches.size}", c.accent, c.accentSoft)
        }
        Spacer(Modifier.height(10.dp))
        if (punches.isEmpty()) {
            Text("No punches yet. Your first IN is recorded as soon as you enter the office.",
                style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        }
        if (punches.any { it.type == EventType.CHECK_OUT }) {
            Text("Tap an OUT to mark that outing as On duty", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Spacer(Modifier.height(4.dp))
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
            Row(Modifier.fillMaxWidth().clip(Soft.tileShape).pressScale { fixOpen = true }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (isIn) "IN" else "OUT",
                    Modifier.width(50.dp).clip(Soft.pillShape).background(if (isIn) c.successSoft else c.dangerSoft).padding(vertical = 5.dp),
                    color = if (isIn) c.success else c.danger, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text((if (approx) "~" else "") + clock12(e.timeMs), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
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
                        verified -> Text("✓ Verified", style = MaterialTheme.typography.labelSmall, color = c.success)
                        unverified -> Text("⚠ " + e.detail.substringAfter(TrustChecks.NOT_VERIFIED),
                            style = MaterialTheme.typography.labelSmall, color = c.warning, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
                if (isIn) {
                    val outMs = punches.getOrNull(i + 1)?.timeMs
                    val dur = ((outMs ?: nowMs) - e.timeMs) / 1000
                    Text(if (outMs == null) "inside\n${hms(dur)}" else fmtDuration(dur),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = if (outMs == null) c.success else c.textSecondary, textAlign = TextAlign.End)
                }
                if (manual) Text("✕", Modifier.clip(CircleShape).pressScale { Undoable.deleteManual(e) }.padding(12.dp),
                    color = c.textSecondary, style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(Modifier.height(8.dp))
        MiniAction("+ Add missed punch", onAdd)
    }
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
                MiniAction("If I leave right now") { minutes = nowT.hour * 60 + nowT.minute }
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
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LeaveNowNote(st: com.attendance.tracker.LiveState, plan: DayPlan?, live: LiveDay, nowMs: Long) {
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
    TodayNote("\uD83C\uDFC1", "You can leave at ${clock12(end)}",
        "$minsLeft min to go \u00b7 net ${fmtDuration(live.netSec)} of ${fmtDuration(live.netTargetSec)}") {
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

/** A short note at the top of the Today card: icon, one line, one line of detail, optional ✕ and extra content. */
@Composable
private fun TodayNote(icon: String, title: String, sub: String, onHide: (() -> Unit)? = null, extra: @Composable () -> Unit = {}) {
    val c = Soft.colors
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(Soft.tileShape).background(c.cardMuted).padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(icon, Modifier.padding(end = 10.dp), style = MaterialTheme.typography.titleMedium)
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            if (onHide != null) Text("\u2715", Modifier.clip(CircleShape).pressScale(onHide).padding(12.dp),
                style = MaterialTheme.typography.titleSmall, color = c.textSecondary)
        }
        Column(Modifier.padding(end = 8.dp)) { extra() }
    }
}

private class ActionTile(val icon: String, val label: String, val color: Color, val active: Boolean = false, val onClick: () -> Unit)

/** One quick action: icon in a soft circle with a short label underneath; filled when active. */
@Composable
private fun ActionTileView(a: ActionTile, modifier: Modifier) {
    val c = Soft.colors
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(if (a.active) a.color.copy(alpha = 0.12f) else Color.Transparent)
            .pressScale(a.onClick).padding(top = 8.dp, bottom = 6.dp, start = 2.dp, end = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(if (a.active) a.color.copy(alpha = 0.24f) else c.cardMuted),
            contentAlignment = Alignment.Center) {
            Text(a.icon, fontSize = 20.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(a.label, style = MaterialTheme.typography.labelMedium, color = if (a.active) a.color else c.textPrimary,
            textAlign = TextAlign.Center, maxLines = 2, minLines = 2, lineHeight = 15.sp)
    }
}

/** Wrapper so "no suggestion" (null) is a real value that replaces an older suggestion. */
private data class LeaveByHolder(val s: com.attendance.tracker.LeaveBySuggestion?)

/** One card for everything that needs a look: missed OUT, short days, unmarked absences, removed false OUTs. */
@Composable
private fun ReviewCard(items: List<com.attendance.tracker.ReviewItem>, onAct: (com.attendance.tracker.ReviewItem) -> Unit, onDismiss: (com.attendance.tracker.ReviewItem) -> Unit) {
    val c = Soft.colors
    SoftCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Review", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            Pill("${items.size}", c.danger, c.dangerSoft)
        }
        items.forEachIndexed { i, it ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
            val (icon, tint, action) = when (it.kind) {
                com.attendance.tracker.ReviewKind.MISSED_OUT -> Triple("\u23F1", c.danger, "Add OUT")
                com.attendance.tracker.ReviewKind.SHORT -> Triple("\u25BC", c.warning, "Use permission")
                com.attendance.tracker.ReviewKind.ABSENT -> Triple("\u2715", c.danger, "Mark")
                com.attendance.tracker.ReviewKind.GLITCH -> Triple("\u2713", c.violet, "Got it")
                com.attendance.tracker.ReviewKind.GAP -> Triple("\uD83D\uDCF4", c.warning, "Add punch")
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(tint), contentAlignment = Alignment.Center) {
                    Text(icon, color = c.onAccent, style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(it.title, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                    Text(it.detail, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 2)
                }
                Text(action, Modifier.clip(Soft.pillShape).background(c.accentSoft).pressScale { onAct(it) }.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge, color = c.accent)
                if (it.kind != com.attendance.tracker.ReviewKind.GLITCH) {
                    Text("\u2715", Modifier.clip(CircleShape).pressScale { onDismiss(it) }.padding(12.dp), color = c.textSecondary)
                }
            }
        }
    }
}

/** The earliest time you can leave today with your hours covered by the time you banked this week, plus a few options. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LeaveByNote(sug: com.attendance.tracker.LeaveBySuggestion, onHide: () -> Unit) {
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
    var others by remember { mutableStateOf(false) }
    TodayNote("\uD83D\uDEAA", "You can leave at ${clock12(sug.earliestMs)}", "Covered by +${fmtDuration(sug.balanceSec)} banked this week", onHide) {
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniAction("\uD83D\uDD14 Remind me") { remind(sug.earliestMs) }
            if (sug.options.size > 1) MiniAction(if (others) "Hide other times \u25B4" else "Other times \u25BE") { others = !others }
        }
        if (others) sug.options.forEach { o ->
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(clock12(o.atMs), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                    Text(if (o.balanceAfterSec >= 0) "keeps +${fmtDuration(o.balanceAfterSec)} banked" else "uses ${fmtDuration(-o.balanceAfterSec)} more",
                        style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                MiniAction("Remind") { remind(o.atMs) }
            }
        }
    }
}

/** First-week checklist for accurate punches; hides itself when everything is done (or when dismissed). */
@Composable
private fun SetupCoachCard(permTick: Int, onOpenSetup: () -> Unit) {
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
                    if (item.done) Text("\u2713", color = c.onAccent, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.step.title, style = MaterialTheme.typography.bodyMedium, color = if (item.done) c.textSecondary else c.textPrimary)
                    if (!item.done) Text(item.step.hint, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        MiniAction("Hide this") { prefs.edit().putBoolean("coachHidden", true).apply(); tick++ }
    }
}
