package com.attendance.tracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import com.attendance.tracker.report.DayReport
import com.attendance.tracker.report.DayState
import com.attendance.tracker.report.MonthReport
import com.attendance.tracker.report.MonthReports
import com.attendance.tracker.report.ReportExporter
import java.time.YearMonth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.R
import com.attendance.tracker.core.WorkStatus
import com.attendance.tracker.data.AttendanceEvent
import com.attendance.tracker.data.EventType
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val dayFmt = DateTimeFormatter.ofPattern("EEEE")
private val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy")

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen() {
    val c = Soft.colors
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val st by AttendanceController.state.collectAsStateWithLifecycle()
    var calendarMode by rememberSaveable { mutableStateOf(true) }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selected by remember { mutableStateOf(LocalDate.now()) }
    var picking by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(setOf<LocalDate>()) }
    var markTick by remember { mutableStateOf(0) }
    val report = rememberInBackground(month, st.today, st.status, markTick) { MonthReports.build(month) }
    fun dayData(d: LocalDate): Triple<LocalDate, com.attendance.tracker.DaySummary, List<AttendanceEvent>> {
        val zone = ZoneId.systemDefault()
        val from = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return Triple(d, AttendanceController.summary(d), AttendanceController.db.events(from, to).filter { it.type != EventType.STATUS })
    }
    var filter by rememberSaveable { mutableStateOf("All") }
    val days = rememberInBackground(st.today, st.status, calendarMode, filter) {
        if (calendarMode) emptyList()
        else {
            val range = if (filter == "All") 14L else 92L
            val sched = AttendanceController.settings.settings.value.schedule
            (0L until range).map { LocalDate.now().minusDays(it) }.map { dayData(it) }.filter { (d, sum, ev) ->
                val punches = ev.filter { it.type == EventType.CHECK_IN || it.type == EventType.CHECK_OUT }
                val mark = AttendanceController.dayMark(d)
                when (filter) {
                    "Short" -> punches.isNotEmpty() && d != LocalDate.now() && d.dayOfWeek in sched.workDays &&
                        com.attendance.tracker.data.Holidays.name(d) == null && mark?.fullDayOff != true &&
                        AttendanceController.netWorkedSec(ev, ev.maxOf { it.timeMs }, d) < AttendanceController.netTargetSec(d)
                    "Permission" -> AttendanceController.permissionMin(d) > 0
                    "Manual" -> ev.any { it.detail.startsWith(AttendanceController.MANUAL_PREFIX) || it.detail.contains("Edited from") }
                    "Absent" -> d != LocalDate.now() && punches.isEmpty() && (mark == com.attendance.tracker.core.DayMark.ABSENT ||
                        (mark == null && d.dayOfWeek in sched.workDays && com.attendance.tracker.data.Holidays.name(d) == null))
                    "Leave" -> mark != null && (mark.fullDayOff || mark == com.attendance.tracker.core.DayMark.HALF_DAY)
                    else -> ev.isNotEmpty() || sum.secondsByStatus.isNotEmpty()
                }
            }
        }
    } ?: emptyList()
    LazyColumn(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(Modifier.padding(top = 6.dp, start = 2.dp)) {
                Text(if (calendarMode) "Month view & reports" else "Last 14 days \u00b7 tap a day for details", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                Text("History", style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().height(40.dp).clip(Soft.pillShape).background(c.cardMuted).padding(3.dp)) {
                listOf(true to "Calendar", false to "Days").forEach { (v, label) ->
                    val sel = v == calendarMode
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(Soft.pillShape).background(if (sel) c.card else c.cardMuted)
                            .pressScale { calendarMode = v },
                        contentAlignment = Alignment.Center,
                    ) { Text(label, color = if (sel) c.accent else c.textSecondary, style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
        if (calendarMode && report != null) item {
            PageHero(
                label = "${report.month.format(monthTitle).uppercase()} \u00b7 AVERAGE PER DAY",
                value = report.avgSec?.let { fmtDuration(it) } ?: "\u2014",
                sub = "net worked \u00b7 ${fmtDuration(report.totalSec)} in total",
                stats = listOf("Present" to "${report.presentDays}", "Absent" to "${report.absentDays}", "Overtime" to fmtDuration(report.overtimeSec)),
            )
        }
        if (calendarMode) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (picking) "Tap days to select (${picked.size})" else "Tap a day to see it",
                        Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    var yearOpen by remember { mutableStateOf(false) }
                    if (yearOpen) YearCalendarDialog(month.year) { yearOpen = false }
                    MiniAction("\uD83D\uDCC6 Year") { yearOpen = true }
                    Spacer(Modifier.width(6.dp))
                    MiniAction(if (picking) "Done" else "☑ Select days") { picking = !picking; picked = emptySet() }
                }
            }
            if (report != null) item {
                MonthCalendar(report, selected, picked, onMonth = { month = it }, onSelect = { d ->
                    if (picking) { if (!d.isAfter(LocalDate.now())) picked = if (d in picked) picked - d else picked + d }
                    else selected = d
                })
            }
            if (picking && picked.isNotEmpty()) item {
                SoftCard {
                    Text("Mark ${picked.size} day${if (picked.size == 1) "" else "s"} as", style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(com.attendance.tracker.core.DayMark.PRESENT, com.attendance.tracker.core.DayMark.ABSENT,
                            com.attendance.tracker.core.DayMark.LEAVE, com.attendance.tracker.core.DayMark.HALF_DAY,
                            com.attendance.tracker.core.DayMark.HOLIDAY, null).forEach { m ->
                            MiniAction(m?.label ?: "Clear mark") {
                                picked.forEach { AttendanceController.setDayMark(it, m) }
                                android.widget.Toast.makeText(ctx, "${picked.size} day${if (picked.size == 1) "" else "s"} " +
                                    (m?.let { "marked ${it.label}" } ?: "cleared"), android.widget.Toast.LENGTH_SHORT).show()
                                picked = emptySet(); picking = false; markTick++
                            }
                        }
                    }
                }
            }
            item {
                val (d, sum, ev) = remember(selected, st.today, st.status) { dayData(selected) }
                key(selected) { DayCard(d, sum, ev, expandedByDefault = true) }
            }
            item {
                var pastOpen by remember { mutableStateOf(false) }
                val importer = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
                ) { u ->
                    if (u != null) runOffMain({ com.attendance.tracker.backup.BackupManager.importRecords(ctx, u) }) { msg ->
                        android.widget.Toast.makeText(ctx, msg ?: "", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
                if (pastOpen) MarkPastDaysDialog(month.atDay(1).coerceAtMost(LocalDate.now().minusDays(1))) { pastOpen = false }
                SoftCard(onClick = { pastOpen = true }) {
                    Text("Mark past days", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Text("Days before you started using the app: set them Present or Absent in one go.",
                        style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    Spacer(Modifier.height(8.dp))
                    var cmpOpen by remember { mutableStateOf(false) }
                    if (cmpOpen) CompanyCompareDialog { cmpOpen = false; markTick++ }
                    MiniAction("\u21C4 Compare with company report") { cmpOpen = true }
                    Spacer(Modifier.height(6.dp))
                    MiniAction("⬇ Import records file") { importer.launch(arrayOf("application/json", "application/octet-stream", "text/*", "*/*")) }
                }
            }
            item { RegularisationCard(month, markTick to st.today.punches.size) }
            item { key(markTick) { LeavesCard() } }
            if (report != null) item { MonthSummary(report, onPdf = { ReportExporter.sharePdf(ctx, report) }, onCsv = { ReportExporter.shareCsv(ctx, report) }, onImage = { runCatching { ReportExporter.shareMonthCard(ctx, report) } }) }
        } else {
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("All", "Short", "Permission", "Manual", "Absent", "Leave").forEach { f ->
                        val sel = f == filter
                        Text(f, Modifier.clip(Soft.pillShape).background(if (sel) c.accent else c.card).pressScale { filter = f }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                            color = if (sel) c.onAccent else c.textPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (filter != "All") Text("${days.size} day${if (days.size == 1) "" else "s"} in the last 3 months",
                    Modifier.padding(start = 4.dp, top = 6.dp), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            if (days.isEmpty()) item {
                SoftCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        IconBubble(painterResource(R.drawable.ic_clock), c.accent, c.accentSoft, size = 64.dp)
                        Spacer(Modifier.height(16.dp))
                        Text("Nothing here yet", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        Text("Your attendance will appear once tracking starts.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                    }
                }
            }
            items(days, key = { it.first.toString() }) { (day, sum, events) ->
                // One short row per day; tap it for the full card (bar, breakdown, timeline, actions), tap the card to fold it back.
                var open by rememberSaveable(day.toString()) { mutableStateOf(day == LocalDate.now()) }
                if (open) DayCard(day, sum, events, expandedByDefault = true, onFold = { open = false })
                else DayRow(day, sum, events) { open = true }
            }
        }
        item { Spacer(Modifier.height(NavBarClearance)) }
    }
}

private val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy")

@Composable
private fun dayColors(state: DayState): Pair<Color, Color> {
    val c = Soft.colors
    return when (state) {
        DayState.OK -> c.successSoft to c.success
        DayState.SHORT -> c.warningSoft to c.warning
        DayState.ABSENT -> c.dangerSoft to c.danger
        DayState.LEAVE -> c.plumSoft to c.plum
        DayState.TODAY -> c.accent to c.onAccent
        DayState.OFF, DayState.FUTURE -> Color.Transparent to c.textSecondary
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MonthCalendar(r: MonthReport, selected: LocalDate, picked: Set<LocalDate>, onMonth: (YearMonth) -> Unit, onSelect: (LocalDate) -> Unit) {
    val c = Soft.colors
    val companyTotals = remember(r) { AttendanceController.settings.companyTotals }
    SoftCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("\u2039", Modifier.clip(CircleShape).pressScale { onMonth(r.month.minusMonths(1)) }.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.headlineSmall, color = c.accent)
            Text(r.month.format(monthTitle), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary, textAlign = TextAlign.Center)
            val canNext = r.month < YearMonth.now()
            Text("\u203A", Modifier.clip(CircleShape).then(if (canNext) Modifier.pressScale { onMonth(r.month.plusMonths(1)) } else Modifier)
                .padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.headlineSmall, color = if (canNext) c.accent else c.hairline)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth()) {
            java.time.DayOfWeek.entries.forEach {
                Text(it.getDisplayName(java.time.format.TextStyle.NARROW, java.util.Locale.getDefault()), Modifier.weight(1f),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
            }
            Text("Wk", Modifier.width(46.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
        }
        Spacer(Modifier.height(6.dp))
        val lead = r.month.atDay(1).dayOfWeek.value - 1
        val cells: List<DayReport?> = List(lead) { null } + r.days
        val sched = remember { AttendanceController.settings.settings.value.schedule }
        // Balance of a week: for each finished working day with time worked, net minus the day's target.
        fun weekBalance(week: List<DayReport?>): Long? {
            var sum = 0L; var any = false
            week.filterNotNull().forEach { d ->
                val working = d.date.dayOfWeek in sched.workDays && d.holiday == null && d.mark?.fullDayOff != true
                if (working && d.workedSec > 0 && d.date.isBefore(LocalDate.now())) {
                    sum += d.workedSec - (if (d.mark == com.attendance.tracker.core.DayMark.HALF_DAY) r.targetSec / 2 else r.targetSec); any = true
                }
            }
            return if (any) sum else null
        }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                (0 until 7).forEach { i ->
                    val d = week.getOrNull(i)
                    // Tall enough for the date and the hours under it (a square cell cut the hours off).
                    Box(Modifier.weight(1f).height(54.dp), contentAlignment = Alignment.Center) {
                        if (d != null) {
                            val (bg, fg) = dayColors(d.state)
                            val isPicked = d.date in picked
                            val isSel = d.date == selected && picked.isEmpty()
                            Box(
                                Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(if (isPicked) c.accent else bg)
                                    .then(if (isSel) Modifier.border(2.dp, c.accent, RoundedCornerShape(12.dp)) else Modifier)
                                    .pressScale { onSelect(d.date) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(if (isPicked) "✓${d.date.dayOfMonth}" else "${d.date.dayOfMonth}",
                                        style = MaterialTheme.typography.labelLarge, color = if (isPicked) c.onAccent else fg)
                                    // hours under the date (or what the day was)
                                    val sub = when {
                                        d.workedSec > 0 -> "${d.workedSec / 3600}:${"%02d".format(d.workedSec % 3600 / 60)}"
                                        d.state == DayState.LEAVE && d.date.dayOfWeek in sched.workDays -> "leave"
                                        d.state == DayState.ABSENT -> "\u2014"
                                        else -> ""
                                    }
                                    if (sub.isNotEmpty()) Text(sub, fontSize = 9.sp, color = if (isPicked) c.onAccent else fg.copy(alpha = 0.85f), maxLines = 1)
                                }
                                // Matches the company report? (saved when you last compared)
                                companyTotals[d.date.toString()]?.let { co ->
                                    val ok = d.presenceSec > 0 && kotlin.math.abs(d.presenceSec / 60 - co) <= 10
                                    Text(if (ok) "\u2713" else "!", Modifier.align(Alignment.TopEnd).padding(end = 3.dp),
                                        fontSize = 9.sp, color = if (ok) c.success else c.danger)
                                }
                            }
                        }
                    }
                }
                val wb = weekBalance(week)
                Box(Modifier.width(46.dp).height(54.dp), contentAlignment = Alignment.Center) {
                    if (wb != null) Text((if (wb >= 0) "+" else "\u2212") + fmtDuration(kotlin.math.abs(wb)), fontSize = 10.sp,
                        color = if (wb >= 0) c.success else c.warning, textAlign = TextAlign.Center, maxLines = 2)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Legend(c.success, "Full"); Legend(c.warning, "Short"); Legend(c.danger, "Absent"); Legend(c.plum, "Leave / holiday")
        }
    }
}

@Composable
private fun MonthSummary(r: MonthReport, onPdf: () -> Unit, onCsv: () -> Unit, onImage: () -> Unit) {
    val c = Soft.colors
    SoftCard {
        CardHeader(painterResource(R.drawable.ic_clock), "${r.month.format(monthTitle)} summary")
        Spacer(Modifier.height(10.dp))
        InfoLine("Days present", "${r.presentDays}")
        InfoLine("Average per day", r.avgSec?.let { fmtDuration(it) } ?: "\u2014")
        InfoLine("Total worked", fmtDuration(r.totalSec))
        InfoLine("Overtime", fmtDuration(r.overtimeSec))
        InfoLine("Leave days", "${r.leaveDays}")
        if (r.holidayDays > 0) InfoLine("Holidays", "${r.holidayDays}")
        if (r.absentDays > 0) InfoLine("Absent days", "${r.absentDays}", c.danger)
        if (r.permissionMin > 0) InfoLine("Permission used", fmtDuration(r.permissionMin * 60L))
        r.payslip()?.let { p -> InfoLine("Take-home (estimate)", "\u20B9 %,.0f".format(p.net), c.success) }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton("HR report (PDF)", onPdf, Modifier.weight(1f))
            SoftGhostButton("Excel (CSV)", onCsv, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        SoftGhostButton("Share as picture", onImage, Modifier.fillMaxWidth())
    }
}

/** One line per day in the Days list: status dot, day and date, IN → OUT, and net worked against the target. */
@Composable
private fun DayRow(day: LocalDate, sum: com.attendance.tracker.DaySummary, events: List<AttendanceEvent>, onOpen: () -> Unit) {
    val c = Soft.colors
    val today = LocalDate.now()
    val mark = remember(day, events.size) { AttendanceController.dayMark(day) }
    val hasPunch = events.any { it.type == EventType.CHECK_IN }
    val close = if (day == today) System.currentTimeMillis() else events.maxOfOrNull { it.timeMs } ?: 0L
    val net = if (hasPunch) AttendanceController.netWorkedSec(events, close, day) else 0L
    val target = AttendanceController.netTargetSec(day)
    val dot = when {
        day == today -> c.accent
        mark != null && (mark.fullDayOff || mark == com.attendance.tracker.core.DayMark.HALF_DAY) -> c.plum
        !hasPunch -> c.danger
        net >= target -> c.success
        else -> c.warning
    }
    SoftCard(padding = 14.dp, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (day == today) "Today" else day.format(rowDayFmt), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                Text(when {
                    mark != null && !hasPunch -> mark.label
                    hasPunch -> "${fmtTime(sum.firstInMs)} \u2192 ${fmtTime(sum.lastOutMs)}"
                    else -> "No punches"
                }, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (hasPunch) Column(horizontalAlignment = Alignment.End) {
                Text(fmtDuration(net), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                if (target > 0) Text("of ${fmtDuration(target)}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            Text("\u25BE", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
        }
    }
}

private val rowDayFmt = DateTimeFormatter.ofPattern("EEE, d MMM")

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DayCard(day: LocalDate, sum: com.attendance.tracker.DaySummary, events: List<AttendanceEvent>, expandedByDefault: Boolean, onFold: (() -> Unit)? = null) {
    val c = Soft.colors
    var expanded by remember { mutableStateOf(expandedByDefault) }
    var markOpen by remember { mutableStateOf(false) }
    var addOpen by remember { mutableStateOf(false) }
    var permOpen by remember { mutableStateOf(false) }
    val mark = remember(day, markOpen) { AttendanceController.dayMark(day) }
    val perm = remember(day, permOpen) { AttendanceController.permissionMin(day) }
    if (permOpen) PermissionDialog(day) { permOpen = false }
    if (markOpen) DayMarkDialog(day) { markOpen = false }
    if (addOpen) ManualPunchDialog(day) { addOpen = false }
    // Everything from the punches themselves (same calculation as Today, Salary and reports).
    val hasPunch = events.any { it.type == EventType.CHECK_IN }
    val close = if (day == LocalDate.now()) System.currentTimeMillis() else events.maxOfOrNull { it.timeMs } ?: 0L
    val (officeSec, dutySec, breakSec) = if (hasPunch) AttendanceController.presenceSec(events, close) else Triple(0L, 0L, 0L)
    val office = officeSec + dutySec
    val lunch = breakSec   // declared lunch + outings you came back from
    val away = 0L
    val net = if (hasPunch) AttendanceController.netWorkedSec(events, close, day) else 0L
    val overtime = com.attendance.tracker.core.WorkedTime.overtimeSec(net, AttendanceController.netTargetSec(day)).takeIf { hasPunch } ?: 0L
    SoftCard(onClick = { if (onFold != null) onFold() else { expanded = !expanded } }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (day == LocalDate.now()) "Today" else day.format(dayFmt), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Text(day.format(dateFmt), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            if (mark != null) Pill(mark.label, c.plum, c.plumSoft)
            else Pill("${fmtTime(sum.firstInMs)} → ${fmtTime(sum.lastOutMs)}", c.accent, c.accentSoft)
        }
        Spacer(Modifier.height(14.dp))
        // Day bar: time in office vs break (lunch + outings)
        val total = (office + lunch).coerceAtLeast(1)
        Row(Modifier.fillMaxWidth().height(10.dp).clip(Soft.pillShape).background(c.cardMuted)) {
            if (office > 0) Box(Modifier.weight(office.toFloat() / total).fillMaxHeight().background(c.success))
            if (lunch > 0) Box(Modifier.weight(lunch.toFloat() / total).fillMaxHeight().background(c.warning))
            if (office + lunch == 0L) Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Legend(c.success, "In office ${fmtDuration(office)}")
            Legend(c.warning, "Break ${fmtDuration(lunch)}")
        }
        if (hasPunch) {
            Spacer(Modifier.height(6.dp))
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Legend(c.accent, "Net ${fmtDuration(net)} / ${fmtDuration(AttendanceController.netTargetSec(day))}")
                if (overtime > 0) Legend(c.violet, "Overtime ${fmtDuration(overtime)}")
            }
        }
        if (perm > 0) {
            Spacer(Modifier.height(6.dp))
            Legend(c.teal, "Permission ${fmtDuration(perm * 60L)} (counted as worked)")
        }
        AnimatedVisibility(expanded && !day.isAfter(LocalDate.now()), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(Modifier.padding(top = 16.dp)) {
                if (hasPunch) {
                    HowCounted(com.attendance.tracker.core.DayBreakdown(
                        officeSec = officeSec, dutySec = dutySec, permissionSec = perm * 60L, lunchTakenSec = lunch,
                        allowanceSec = AttendanceController.lunchAllowanceSec(day), netSec = net,
                        targetSec = AttendanceController.netTargetSec(day)), isToday = day == LocalDate.now())
                    Spacer(Modifier.height(14.dp))
                }
                events.forEachIndexed { i, e -> TimelineRow(e, last = i == events.lastIndex) }
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MiniAction("+ Missed punch") { addOpen = true }
                    MiniAction(if (mark == null) "Mark day" else "Change mark") { markOpen = true }
                    MiniAction(if (perm > 0) "Permission ${fmtDuration(perm * 60L)}" else "+ Permission") { permOpen = true }
                }
            }
        }
    }
}

@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = Soft.colors.textSecondary)
    }
}

@Composable
private fun TimelineRow(e: AttendanceEvent, last: Boolean) {
    val c = Soft.colors
    var trailOpen by remember { mutableStateOf(false) }
    var editOpen by remember { mutableStateOf(false) }
    if (trailOpen) PunchSheet(e) { trailOpen = false }
    if (editOpen) EditPunchDialog(e) { editOpen = false }
    val isPunch = e.type == EventType.CHECK_IN || e.type == EventType.CHECK_OUT
    val dot = when (e.type) {
        EventType.CHECK_IN -> c.success
        EventType.CHECK_OUT -> c.danger
        EventType.LUNCH_START, EventType.LUNCH_END -> c.warning
        else -> c.accent
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).then(if (isPunch) Modifier.pressScale { trailOpen = true } else Modifier)) {
        Text(fmtTime(e.timeMs), Modifier.width(50.dp).padding(top = 1.dp), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
        Column(Modifier.width(20.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.padding(top = 4.dp).size(10.dp).clip(CircleShape).background(dot))
            if (!last) Box(Modifier.width(2.dp).weight(1f).background(c.hairline))
        }
        Column(Modifier.weight(1f).padding(start = 8.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e.type.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                if (isPunch) Text("\u270E Change time", Modifier.clip(Soft.pillShape).pressScale { editOpen = true }.padding(horizontal = 10.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.labelMedium, color = c.accent)
            }
            val acc = e.accuracyM?.let { " · ±${it.toInt()} m" } ?: ""
            Text(e.detail + acc, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
    }
}

/** "How this was worked out": every line that makes up the day's net hours. */
@Composable
private fun HowCounted(b: com.attendance.tracker.core.DayBreakdown, isToday: Boolean) {
    val c = Soft.colors
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.cardMuted).padding(12.dp)) {
        Text("How this was worked out", style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
        Spacer(Modifier.height(6.dp))
        InfoLine("In the office", fmtDuration(b.officeSec))
        if (b.dutySec > 0) InfoLine("On duty", "+ " + fmtDuration(b.dutySec), c.success)
        if (b.permissionSec > 0) InfoLine("Permission", "+ " + fmtDuration(b.permissionSec), c.success)
        InfoLine("Lunch taken (not counted)", fmtDuration(b.lunchTakenSec))
        if (b.allowanceSec > 0) InfoLine("Lunch allowance", fmtDuration(b.allowanceSec))
        if (b.unusedAllowanceSec > 0) InfoLine("Allowance not used", "\u2212 " + fmtDuration(b.unusedAllowanceSec), c.warning)
        InfoLine("Net worked", fmtDuration(b.netSec), c.accent)
        Text(
            when {
                b.overtimeSec > 0 -> "Target ${fmtDuration(b.targetSec)} \u00b7 overtime ${fmtDuration(b.overtimeSec)}"
                b.shortSec > 0 -> "Target ${fmtDuration(b.targetSec)} \u00b7 ${fmtDuration(b.shortSec)} to go"
                else -> "Target ${fmtDuration(b.targetSec)} met"
            },
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
        )
        if (b.stillCounting && isToday) Text(
            "Today is still running: the unused lunch allowance comes off later, so the net counts up from arrival.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
        )
    }
}
