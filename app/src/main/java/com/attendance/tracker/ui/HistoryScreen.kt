package com.attendance.tracker.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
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
    val report = rememberCachedInBackground("report-$month", month, st.today, st.status, markTick) { MonthReports.build(month) }
    fun dayData(d: LocalDate): Triple<LocalDate, com.attendance.tracker.DaySummary, List<AttendanceEvent>> {
        val zone = ZoneId.systemDefault()
        val from = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return Triple(d, AttendanceController.summary(d), AttendanceController.db.events(from, to).filter { it.type != EventType.STATUS })
    }
    var filter by rememberSaveable { mutableStateOf("All") }
    var query by rememberSaveable { mutableStateOf("") }
    // Opened from a day dot on Today: jump to that day in the calendar.
    LaunchedEffect(UiChrome.requestDay) {
        UiChrome.requestDay?.let { d -> calendarMode = true; month = YearMonth.from(d); selected = d; UiChrome.requestDay = null }
    }
    // Search runs over 3 months of days: wait for a pause in typing instead of rebuilding on every key.
    var searchTerm by remember { mutableStateOf(query) }
    LaunchedEffect(query) { kotlinx.coroutines.delay(300); searchTerm = query }
    val days = rememberInBackground(st.today, st.status, calendarMode, filter, searchTerm) {
        if (calendarMode) emptyList()
        else {
            val range = if (filter == "All" && searchTerm.isBlank()) 14L else 92L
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
            }.filter { (d, _, ev) ->
                val q = searchTerm.trim()
                q.isBlank() || ev.any { it.detail.contains(q, ignoreCase = true) || it.type.label.contains(q, ignoreCase = true) } ||
                    AttendanceController.dayMark(d)?.label?.contains(q, ignoreCase = true) == true ||
                    d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy")).contains(q, ignoreCase = true)
            }
        }
    } ?: emptyList()
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    OnTabReselected(1) { list.animateScrollToItem(0) }
    LazyColumn(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        state = list,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(Modifier.padding(top = 6.dp, start = 2.dp)) {
                Text("History", style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
            }
        }
        item {
            Segmented(listOf("Calendar" to true, "Days" to false), calendarMode) { calendarMode = it }
        }
        if (calendarMode && report != null) item {
            SoftCard {
                Text("${report.month.format(monthTitle).uppercase()} \u00b7 AVERAGE PER DAY", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                Text(report.avgSec?.let { fmtDuration(it) } ?: "\u2014", style = MaterialTheme.typography.displaySmall, color = c.textPrimary)
                Text("net worked \u00b7 ${fmtDuration(report.totalSec)} in total", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.hairline))
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth()) {
                    listOf(Triple("${report.presentDays}", "Present", c.success), Triple("${report.absentDays}", "Absent", c.danger),
                        Triple(fmtDuration(report.overtimeSec), "Overtime", c.accent)).forEachIndexed { i, (v, l, col) ->
                        if (i > 0) Box(Modifier.width(0.5.dp).height(36.dp).background(c.hairline).align(Alignment.CenterVertically))
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(v, style = MaterialTheme.typography.titleLarge, color = col, maxLines = 1)
                            Text(l, style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                        }
                    }
                }
            }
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
                val dd = rememberInBackground(selected, st.today, st.status) { dayData(selected) }
                dd?.let { (d, sum, ev) -> key(d) { DayCard(d, sum, ev, expandedByDefault = true) } }
            }
            item {
                var pastOpen by remember { mutableStateOf(false) }
                val importer = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
                ) { u ->
                    if (u != null) android.widget.Toast.makeText(ctx,
                        com.attendance.tracker.backup.BackupManager.importRecords(ctx, u), android.widget.Toast.LENGTH_LONG).show()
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
                androidx.compose.material3.OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = Color.Transparent, focusedContainerColor = c.card, unfocusedContainerColor = c.cardMuted),
                    placeholder = { Text("Search notes, reasons, days\u2026") },
                    trailingIcon = if (query.isNotEmpty()) ({
                        Text("\u2715", Modifier.clip(CircleShape).pressScale { query = "" }.padding(10.dp), color = c.textSecondary)
                    }) else null,
                )
                Spacer(Modifier.height(8.dp))
            }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("All", "Short", "Permission", "Manual", "Absent", "Leave").forEach { f ->
                        val sel = f == filter
                        Text(f, Modifier.clip(Soft.pillShape).background(if (sel) c.accent else c.card).pressScale { filter = f }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                            color = if (sel) Color.White else c.textPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (filter != "All" || query.isNotBlank()) Text("${days.size} day${if (days.size == 1) "" else "s"} in the last 3 months",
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
                Box(Modifier.animateItem(fadeInSpec = tween(220), placementSpec = Motion.glide(), fadeOutSpec = tween(120))) {
                    DayCard(day, sum, events, expandedByDefault = false, compact = true)
                }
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
        DayState.LEAVE -> Color(0x268E63E0) to Hue.Leave
        DayState.TODAY -> c.accent to Color.White
        DayState.OFF, DayState.FUTURE -> Color.Transparent to c.textSecondary
    }
}

@Composable
private fun MonthCalendar(r: MonthReport, selected: LocalDate, picked: Set<LocalDate>, onMonth: (YearMonth) -> Unit, onSelect: (LocalDate) -> Unit) {
    val c = Soft.colors
    val companyTotals = remember(r) { AttendanceController.settings.companyTotals }
    SoftCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.month.format(monthTitle), Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
            Text("\u2039", Modifier.clip(CircleShape).pressScale { onMonth(r.month.minusMonths(1)) }.padding(horizontal = 14.dp, vertical = 2.dp),
                fontSize = 30.sp, color = c.accent)
            val canNext = r.month < YearMonth.now()
            Text("\u203A", Modifier.clip(CircleShape).then(if (canNext) Modifier.pressScale { onMonth(r.month.plusMonths(1)) } else Modifier)
                .padding(horizontal = 14.dp, vertical = 2.dp),
                fontSize = 30.sp, color = if (canNext) c.accent else c.hairline)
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
                    Box(Modifier.weight(1f).height(60.dp), contentAlignment = Alignment.Center) {
                        if (d != null) {
                            val (_, fg) = dayColors(d.state)
                            val isPicked = d.date in picked
                            val isSel = d.date == selected && picked.isEmpty()
                            val isToday = d.date == LocalDate.now()
                            val dot = when (d.state) { DayState.TODAY -> c.accent; DayState.OFF, DayState.FUTURE -> Color.Transparent; else -> fg }
                            val sub = when {
                                d.workedSec > 0 -> "${d.workedSec / 3600}:${"%02d".format(d.workedSec % 3600 / 60)}"
                                d.state == DayState.LEAVE && d.date.dayOfWeek in sched.workDays -> "leave"
                                d.state == DayState.ABSENT -> "\u2014"
                                else -> ""
                            }
                            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).pressScale { onSelect(d.date) }) {
                                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(Modifier.size(34.dp).clip(CircleShape).background(if (isPicked || isSel) c.accent else Color.Transparent),
                                        contentAlignment = Alignment.Center) {
                                        Text(if (isPicked) "\u2713${d.date.dayOfMonth}" else "${d.date.dayOfMonth}",
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (isPicked || isSel || isToday) FontWeight.Bold else FontWeight.Normal,
                                            color = when { isPicked || isSel -> Color.White; isToday -> c.accent; else -> c.textPrimary })
                                    }
                                    Text(sub.ifEmpty { " " }, fontSize = 10.sp, color = c.textSecondary, maxLines = 1)
                                    Box(Modifier.size(5.dp).clip(CircleShape).background(dot))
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
                Box(Modifier.width(46.dp).height(60.dp), contentAlignment = Alignment.Center) {
                    if (wb != null) Text((if (wb >= 0) "+" else "\u2212") + fmtDuration(kotlin.math.abs(wb)), fontSize = 10.sp,
                        color = if (wb >= 0) c.success else c.warning, textAlign = TextAlign.Center, maxLines = 2)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Legend(c.success, "Full"); Legend(c.warning, "Short"); Legend(c.danger, "Absent"); Legend(Hue.Leave, "Leave / holiday")
        }
    }
}

@Composable
private fun MonthSummary(r: MonthReport, onPdf: () -> Unit, onCsv: () -> Unit, onImage: () -> Unit) {
    val c = Soft.colors
    SoftCard {
        CardTitle("${r.month.format(monthTitle)} summary")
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

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DayCard(day: LocalDate, sum: com.attendance.tracker.DaySummary, events: List<AttendanceEvent>, expandedByDefault: Boolean, compact: Boolean = false) {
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
    val row: @Composable () -> Unit = {
        val target = AttendanceController.netTargetSec(day)
        val range = when {
            mark != null -> mark.label
            hasPunch -> "${fmtTime(sum.firstInMs)} \u2192 ${fmtTime(sum.lastOutMs)}"
            else -> "\u2014"
        }
        SoftCard(padding = 0.dp, onClick = { expanded = true }) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(day.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()).uppercase(),
                        style = MaterialTheme.typography.labelSmall, color = if (day == LocalDate.now()) c.accent else c.textSecondary)
                    Text("${day.dayOfMonth}", style = MaterialTheme.typography.titleLarge, color = if (day == LocalDate.now()) c.accent else c.textPrimary)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(range, style = MaterialTheme.typography.titleSmall, color = if (mark != null) Hue.Leave else c.textPrimary, maxLines = 1)
                    if (hasPunch) {
                        Spacer(Modifier.height(6.dp))
                        val tot = (office + lunch).coerceAtLeast(1)
                        Row(Modifier.fillMaxWidth().height(5.dp).clip(Soft.pillShape).background(c.cardMuted)) {
                            if (office > 0) Box(Modifier.weight(office.toFloat() / tot).fillMaxHeight().background(c.success))
                            if (lunch > 0) Box(Modifier.weight(lunch.toFloat() / tot).fillMaxHeight().background(c.warning))
                            if (office + lunch == 0L) Spacer(Modifier.weight(1f))
                        }
                    } else Text(day.format(dateFmt), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                Spacer(Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.End) {
                    if (hasPunch) {
                        Text(fmtDuration(net), style = MaterialTheme.typography.titleMedium, color = c.textPrimary, maxLines = 1)
                        when {
                            overtime > 0 -> Text("Overtime ${fmtDuration(overtime)}", style = MaterialTheme.typography.labelMedium, color = c.accent, maxLines = 1)
                            day != LocalDate.now() && net < target -> Text("Short ${fmtDuration(target - net)}", style = MaterialTheme.typography.labelMedium, color = c.warning, maxLines = 1)
                            else -> Text("On target", style = MaterialTheme.typography.labelMedium, color = c.success, maxLines = 1)
                        }
                    }
                }
                Text("\u203A", Modifier.padding(start = 8.dp), color = c.textSecondary.copy(alpha = 0.5f), style = MaterialTheme.typography.titleLarge)
            }
        }
    }
    val full: @Composable () -> Unit = {
    SoftCard(onClick = { expanded = !expanded }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (day == LocalDate.now()) "Today" else day.format(dayFmt), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Text(day.format(dateFmt), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            if (mark != null) Pill(mark.label, Hue.Leave, Color(0x1F8E63E0))
            else Pill("${fmtTime(sum.firstInMs)} → ${fmtTime(sum.lastOutMs)}", c.accent, c.accentSoft)
        }
        if (hasPunch) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(fmtDuration(net), style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
                Text("  net of ${fmtDuration(AttendanceController.netTargetSec(day))}", Modifier.padding(bottom = 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
        Spacer(Modifier.height(12.dp))
        // Day bar: time in office vs break (lunch + outings)
        val total = (office + lunch).coerceAtLeast(1)
        Row(Modifier.fillMaxWidth().height(10.dp).clip(Soft.pillShape).background(c.cardMuted)) {
            if (office > 0) Box(Modifier.weight(office.toFloat() / total).fillMaxHeight().background(c.success))
            if (lunch > 0) Box(Modifier.weight(lunch.toFloat() / total).fillMaxHeight().background(c.warning))
            if (office + lunch == 0L) Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Legend(c.success, "In office ${fmtDuration(office)}")
            Legend(c.warning, "Break ${fmtDuration(lunch)}")
        }
        if (hasPunch) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (overtime > 0) Legend(Hue.Duty, "Overtime ${fmtDuration(overtime)}")
            }
        }
        if (perm > 0) {
            Spacer(Modifier.height(6.dp))
            Legend(Hue.Permission, "Permission ${fmtDuration(perm * 60L)} (counted as worked)")
        }
        AnimatedVisibility((compact || expanded) && !day.isAfter(LocalDate.now()), enter = Motion.open, exit = Motion.close) {
            Column(Modifier.padding(top = 16.dp)) {
                if (hasPunch) {
                    HowCounted(com.attendance.tracker.core.DayBreakdown(
                        officeSec = officeSec, dutySec = dutySec, permissionSec = perm * 60L, lunchTakenSec = lunch,
                        allowanceSec = AttendanceController.lunchAllowanceSec(day), netSec = net,
                        targetSec = AttendanceController.netTargetSec(day)), isToday = day == LocalDate.now())
                    Spacer(Modifier.height(14.dp))
                }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.cardMuted)) {
                    events.forEachIndexed { i, e ->
                        if (i > 0) Box(Modifier.padding(start = 62.dp).fillMaxWidth().height(0.5.dp).background(c.hairline))
                        TimelineRow(e, last = i == events.lastIndex)
                    }
                    if (events.isNotEmpty()) Box(Modifier.padding(start = 62.dp).fillMaxWidth().height(0.5.dp).background(c.hairline))
                    DayActionRow("+", c.accent, c.accentSoft, "Missed punch") { addOpen = true }
                    Box(Modifier.padding(start = 62.dp).fillMaxWidth().height(0.5.dp).background(c.hairline))
                    DayActionRow("\u23F1", Hue.Permission, Hue.Permission.copy(alpha = 0.14f), if (perm > 0) "Permission ${fmtDuration(perm * 60L)}" else "Permission") { permOpen = true }
                    Box(Modifier.padding(start = 62.dp).fillMaxWidth().height(0.5.dp).background(c.hairline))
                    DayActionRow("\u25A6", c.warning, c.warningSoft, if (mark == null) "Mark day" else "Change mark") { markOpen = true }
                }
            }
        }
    }
    }
    // A row in the list grows into the full card (and folds back) instead of being swapped in one frame.
    if (compact) AnimatedContent(expanded, transitionSpec = {
        (fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(100))) using SizeTransform(clip = false) { _, _ -> Motion.glide() }
    }, label = "day") { open -> if (open) full() else row() }
    else full()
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
    val glyph = when (e.type) {
        EventType.CHECK_IN -> "\u2198"; EventType.CHECK_OUT -> "\u2197"
        EventType.LUNCH_START, EventType.LUNCH_END -> "\uD83C\uDF74"
        EventType.DUTY_START, EventType.DUTY_END -> "\uD83D\uDCBC"
        else -> "\u2022"
    }
    Row(Modifier.fillMaxWidth().then(if (isPunch) Modifier.rowPress { trailOpen = true } else Modifier).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(dot.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Text(glyph, color = dot, fontSize = if (glyph.length > 1) 15.sp else 17.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.type.label, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
            val acc = e.accuracyM?.let { " \u00b7 \u00b1${it.toInt()} m" } ?: ""
            Text(e.detail + acc, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(fmtTime(e.timeMs), style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), color = c.textPrimary)
            if (isPunch) Text("Edit", Modifier.clip(Soft.pillShape).pressScale { editOpen = true }.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelMedium, color = c.accent)
        }
    }
}

/** A tappable action line under a day's punches: tinted square icon, label, chevron. */
@Composable
private fun DayActionRow(glyph: String, tint: Color, bg: Color, label: String, onClick: () -> Unit) {
    val c = Soft.colors
    Row(Modifier.fillMaxWidth().rowPress(onClick).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(bg), contentAlignment = Alignment.Center) {
            Text(glyph, color = tint, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.accent)
        Text("\u203A", color = c.textSecondary.copy(alpha = 0.5f), fontSize = 20.sp)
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
