package com.attendance.tracker.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.R
import com.attendance.tracker.core.Insights
import com.attendance.tracker.data.EventType
import com.attendance.tracker.data.Holidays
import com.attendance.tracker.core.WorkedTime
import com.attendance.tracker.report.DayReport
import com.attendance.tracker.report.DayState
import com.attendance.tracker.report.MonthReport
import com.attendance.tracker.report.MonthReports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** What Insights is showing: a whole calendar month, or any from–to range. */
private data class Period(val from: LocalDate, val to: LocalDate, val monthWise: Boolean) {
    val month: YearMonth get() = YearMonth.from(from)
    val dayCount: Long get() = java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1
}

/** Totals for the days of one period. */
private data class Agg(
    val present: Int, val avgSec: Long?, val overtimeSec: Long, val leave: Int, val absent: Int, val short: Int, val totalSec: Long,
)

private fun agg(days: List<DayReport>) = Agg(
    present = days.count { it.workedSec > 0 },
    avgSec = WorkedTime.averageSec(days.map { it.workedSec }),
    overtimeSec = days.sumOf { it.overtimeSec },
    leave = days.count { it.mark?.fullDayOff == true },
    absent = days.count { it.state == DayState.ABSENT },
    short = days.count { it.state == DayState.SHORT },
    totalSec = days.filter { it.workedSec > 0 }.sumOf { it.workedSec },
)

private data class InsightsData(
    val period: Period,
    val cur: Agg,
    val prev: Agg,
    val prevLabel: String,
    /** The month's report (month-wise only): used for the take-home estimate. */
    val monthReport: MonthReport?,
    val days: List<DayReport>,
    val streak: Int,
    val bestStreak: Int,
    val avgArrival: Int?,
    val avgLogout: Int?,
    val topGate: Pair<String, Int>?,
    val commuteToday: Pair<Long, Long>?,
    val commuteAvg: Long?,
    val bestDeparture: Pair<Int, Long>?,
    val commuteDays: Int,
    /** Weeks inside the period: week start → (average net seconds, average arrival minutes), null when no data. */
    val weeks: List<Triple<LocalDate, Long?, Int?>> = emptyList(),
)

private fun clockMin(min: Int): String =
    "%d:%02d %s".format(if ((min / 60) % 12 == 0) 12 else (min / 60) % 12, min % 60, if (min < 720) "AM" else "PM")

/** Day reports for [from]..[to] (inclusive), building each month's report once. */
private fun daysIn(from: LocalDate, to: LocalDate, cache: MutableMap<YearMonth, MonthReport>): List<DayReport> {
    val out = mutableListOf<DayReport>()
    var ym = YearMonth.from(from)
    val last = YearMonth.from(to)
    while (!ym.isAfter(last)) {
        val r = cache.getOrPut(ym) { MonthReports.build(ym) }
        out += r.days.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }
        ym = ym.plusMonths(1)
    }
    return out
}

private fun load(p: Period): InsightsData {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    val sched = AttendanceController.settings.settings.value.schedule
    val cache = mutableMapOf<YearMonth, MonthReport>()
    fun startMs(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
    fun minOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().let { it.hour * 60 + it.minute }

    val days = daysIn(p.from, p.to, cache)
    val (prevFrom, prevTo) = if (p.monthWise) p.month.minusMonths(1).let { it.atDay(1) to it.atEndOfMonth() }
        else p.from.minusDays(p.dayCount).let { it to p.from.minusDays(1) }
    val prevDays = daysIn(prevFrom, prevTo, cache)
    val prevLabel = if (p.monthWise) prevTo.format(java.time.format.DateTimeFormatter.ofPattern("MMM")) else "the ${p.dayCount} days before"

    val events = AttendanceController.db.events(startMs(p.from), startMs(p.to.plusDays(1)))
        .groupBy { Instant.ofEpochMilli(it.timeMs).atZone(zone).toLocalDate() }
    val end = if (p.to.isAfter(today)) today else p.to

    // Streak of working days that reached the net target, counted back from the end of the period (newest first).
    val streakDays = generateSequence(end) { it.minusDays(1) }.takeWhile { !it.isBefore(p.from) }.take(400).map { d ->
        val ev = events[d].orEmpty()
        val working = d.dayOfWeek in sched.workDays && Holidays.name(d) == null && AttendanceController.dayMark(d)?.fullDayOff != true
        val hasPunch = ev.any { it.type == EventType.CHECK_IN }
        val net = if (hasPunch) AttendanceController.netWorkedSec(ev, if (d == today) System.currentTimeMillis() else ev.maxOf { it.timeMs }, d) else 0L
        val met = net >= AttendanceController.netTargetSec(d)
        when {
            d == today -> if (met) true else null // today counts once it's reached
            !working -> null
            else -> met
        }
    }.toList()
    val (streak, best) = Insights.streaks(streakDays)

    // Arrival / logout times in the period
    val firstIns = events.mapNotNull { (d, ev) -> ev.firstOrNull { it.type == EventType.CHECK_IN }?.let { d to minOf(it.timeMs) } }
    val lastOuts = events.filterKeys { it != today }.mapNotNull { (_, ev) -> ev.lastOrNull { it.type == EventType.CHECK_OUT }?.let { minOf(it.timeMs) } }

    // Gates
    val gateRe = Regex("via (.+?)( \\(|$| ·)")
    val gates = events.values.flatten().filter { it.type == EventType.CHECK_IN || it.type == EventType.CHECK_OUT }
        .mapNotNull { gateRe.find(it.detail)?.groupValues?.get(1) }
    val topGate = gates.groupingBy { it }.eachCount().maxByOrNull { it.value }?.let { it.key to (it.value * 100 / gates.size) }

    // Commute (newest 120 days of the period)
    val commutes = generateSequence(end) { it.minusDays(1) }.takeWhile { !it.isBefore(p.from) }.take(120)
        .mapNotNull { d -> AttendanceController.commute(d)?.let { d to it } }.toList()
    val avg = if (commutes.isEmpty()) null else commutes.sumOf { it.second.first } / commutes.size
    val bestDep = Insights.bestDeparture(commutes.map { minOf(it.second.second) to it.second.first })

    // Weekly trend: the weeks inside the period (at most the last 26)
    val lastMonday = p.to.with(DayOfWeek.MONDAY)
    val firstMonday = maxOf(p.from.with(DayOfWeek.MONDAY), lastMonday.minusWeeks(25))
    val trendDays = daysIn(firstMonday, p.to, cache).filter { it.workedSec > 0 && it.date != today }
    val weeks = generateSequence(firstMonday) { it.plusWeeks(1) }.takeWhile { !it.isAfter(lastMonday) }.map { ws ->
        val inWeek = trendDays.filter { !it.date.isBefore(ws) && it.date.isBefore(ws.plusWeeks(1)) }
        Triple(ws, inWeek.takeIf { it.isNotEmpty() }?.let { l -> l.sumOf { it.workedSec } / l.size },
            inWeek.mapNotNull { it.firstInMs }.takeIf { it.isNotEmpty() }?.let { l -> l.sumOf { minOf(it) } / l.size })
    }.toList()

    return InsightsData(
        p, agg(days), agg(prevDays), prevLabel, if (p.monthWise) cache.getOrPut(p.month) { MonthReports.build(p.month) } else null, days,
        streak, best, Insights.avgMinutes(firstIns.map { it.second }), Insights.avgMinutes(lastOuts), topGate,
        if (!p.to.isBefore(today) && !p.from.isAfter(today)) AttendanceController.commute(today) else null,
        avg, bestDep, commutes.size, weeks,
    )
}

private val dateFmt = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")

/** Month ‹ › arrows, or From / To dates, with a switch between the two. */
@Composable
private fun PeriodPicker(period: Period, onChange: (Period) -> Unit) {
    val c = Soft.colors
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val today = LocalDate.now()
    fun pick(d: LocalDate, set: (LocalDate) -> Unit) = android.app.DatePickerDialog(ctx,
        { _, y, m, dd -> set(LocalDate.of(y, m + 1, dd)) }, d.year, d.monthValue - 1, d.dayOfMonth
    ).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
    fun month(ym: YearMonth) = Period(ym.atDay(1), ym.atEndOfMonth(), true)
    SoftCard {
        MiniChips(listOf("Month" to true, "Date range" to false), period.monthWise) { monthWise ->
            if (monthWise == period.monthWise) return@MiniChips
            onChange(if (monthWise) month(YearMonth.from(period.from)) else {
                val first = YearMonth.from(period.from).atDay(1)
                val last = YearMonth.from(period.from).atEndOfMonth()
                Period(first, if (last.isAfter(today)) today else last, false)
            })
        }
        Spacer(Modifier.height(10.dp))
        if (period.monthWise) {
            val ym = period.month
            Row(verticalAlignment = Alignment.CenterVertically) {
                ActionChip("\u2039") { onChange(month(ym.minusMonths(1))) }
                Text(ym.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy")), Modifier.weight(1f),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                if (ym.isBefore(YearMonth.from(today))) ActionChip("\u203A") { onChange(month(ym.plusMonths(1))) }
                else Spacer(Modifier.width(44.dp))
            }
            if (ym != YearMonth.from(today)) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { ActionChip("This month") { onChange(month(YearMonth.from(today))) } }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("From", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                    ActionChip(period.from.format(dateFmt)) {
                        pick(period.from) { f -> onChange(Period(f, if (f.isAfter(period.to)) f else period.to, false)) }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text("To", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                    ActionChip(period.to.format(dateFmt)) {
                        pick(period.to) { t -> onChange(Period(if (t.isBefore(period.from)) t else period.from, t, false)) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            MiniChips(listOf("7 days" to 7L, "30 days" to 30L, "90 days" to 90L), -1L) { n ->
                onChange(Period(today.minusDays(n - 1), today, false))
            }
        }
    }
}

@Composable
fun InsightsScreen(onOpenSetup: (String) -> Unit) {
    val c = Soft.colors
    // Month-wise on the current month by default.
    var period by remember { mutableStateOf(YearMonth.now().let { Period(it.atDay(1), it.atEndOfMonth(), true) }) }
    var data by remember { mutableStateOf<InsightsData?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(period) {
        loading = true
        data = withContext(Dispatchers.IO) { runCatching { load(period) }.getOrNull() } ?: data
        loading = false
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.padding(top = 6.dp, start = 2.dp)) {
            Text("Patterns from your own attendance", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            Text("Insights", style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
        }
        PeriodPicker(period) { period = it }
        val d = data
        if (d == null) {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.accent) }
        } else {
            if (loading) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.accentSoft)
            val per = d.period
            val m = d.cur; val lm = d.prev
            val shortName = if (per.monthWise) per.month.format(java.time.format.DateTimeFormatter.ofPattern(if (per.month.year == LocalDate.now().year) "MMMM" else "MMMM yyyy"))
                else "${per.from.format(dateFmt)} \u2013 ${per.to.format(dateFmt)}"
            val whenLabel = if (per.monthWise) (if (per.month == YearMonth.now()) "this month" else shortName) else "in this period"
            // Month-wise: the take-home estimate (tap → Salary). Date range: total worked in the range.
            val slip = d.monthReport?.payslip()
            if (slip != null) {
                SoftCard(onClick = { onOpenSetup("salary") }) {
                    Text("$shortName take-home (estimate)", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                    Text("\u20B9 %,.0f".format(slip.net), style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
                    Text("Salary \u20B9 %,.0f \u2212 deductions \u20B9 %,.0f \u00b7 tap for details".format(slip.gross, slip.totalDeductions),
                        style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
            } else if (!per.monthWise) {
                SoftCard {
                    Text(shortName, style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                    Text(fmtDuration(m.totalSec), style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
                    Text("net worked \u00b7 ${m.present} day${if (m.present == 1) "" else "s"} present \u00b7 ${per.dayCount} days selected",
                        style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
            }
            val tiles = buildList {
                add(Triple("\uD83D\uDD25 Streak", "${d.streak} day${if (d.streak == 1) "" else "s"}", "full hours in a row \u00b7 best ${d.bestStreak}"))
                add(Triple("\uD83D\uDCC5 Average", m.avgSec?.let { fmtDuration(it) } ?: "\u2014", "avg net \u00b7 ${m.present} day${if (m.present == 1) "" else "s"} present"))
                add(Triple("\u23F1 Overtime", fmtDuration(m.overtimeSec), whenLabel))
                val diff = if (m.avgSec != null && lm.avgSec != null) m.avgSec - lm.avgSec else null
                add(Triple("\u2194 vs ${if (per.monthWise) "last month" else "before"}", diff?.let { (if (it >= 0) "+" else "\u2212") + fmtDuration(kotlin.math.abs(it)) } ?: "\u2014",
                    lm.avgSec?.let { "${d.prevLabel} avg ${fmtDuration(it)}" } ?: "no data before"))
                add(Triple("\uD83C\uDF05 Usual arrival", d.avgArrival?.let { clockMin(it) } ?: "\u2014",
                    d.avgLogout?.let { "usually leave ${clockMin(it)}" } ?: whenLabel))
                if (d.commuteAvg != null || d.commuteToday != null) add(Triple("\uD83D\uDE97 Commute",
                    (d.commuteToday?.first ?: d.commuteAvg)?.let { "$it min" } ?: "\u2014",
                    "avg ${d.commuteAvg ?: "\u2014"} min" + (d.bestDeparture?.let { " \u00b7 best leave ${clockMin(it.first)}" } ?: "")))
                d.topGate?.let { (g, pct) -> add(Triple("\uD83D\uDEAA Top gate", g, "$pct% of punches")) }
                add(Triple("\uD83C\uDFD6 Leave & absent", "${m.leave} / ${m.absent}", "leave / absent $whenLabel"))
            }
            tiles.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (label, value, sub) ->
                        Column(Modifier.weight(1f).fillMaxHeight().clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                            .background(c.card).padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(label, style = MaterialTheme.typography.labelMedium, color = c.textSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Spacer(Modifier.height(4.dp))
                            Text(value, style = MaterialTheme.typography.titleLarge, color = c.textPrimary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (d.commuteDays == 0) MiniAction("Set home to measure commute") { onOpenSetup("home") }
            GoalsCard(d.days, shortName)
            TrendCard(d)
        }
        Spacer(Modifier.height(NavBarClearance))
    }
}

/** Net hours per week in the period against the target, and how arrival time is moving. */
@Composable
private fun TrendCard(d: InsightsData) {
    val c = Soft.colors
    val pts = d.weeks.filter { it.second != null }
    if (pts.size < 2) return
    val target = AttendanceController.netTargetSec(LocalDate.now()).toFloat()
    SoftCard {
        Text("Trend \u00b7 weekly average", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
        Text("Average net per day, each week \u00b7 dashed line = target", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(10.dp))
        val maxV = (pts.maxOf { it.second!! }.toFloat()).coerceAtLeast(target) * 1.1f
        val minV = (pts.minOf { it.second!! }.toFloat()).coerceAtMost(target) * 0.85f
        val line = c.accent; val tgt = c.success
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            fun x(i: Int) = i * size.width / (d.weeks.size - 1).coerceAtLeast(1)
            fun y(v: Float) = size.height - (v - minV) / (maxV - minV) * size.height
            drawLine(tgt, androidx.compose.ui.geometry.Offset(0f, y(target)), androidx.compose.ui.geometry.Offset(size.width, y(target)), 3f,
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
            var prev: androidx.compose.ui.geometry.Offset? = null
            d.weeks.forEachIndexed { i, w ->
                val v = w.second ?: return@forEachIndexed
                val o = androidx.compose.ui.geometry.Offset(x(i), y(v.toFloat()))
                prev?.let { drawLine(line, it, o, 5f) }
                drawCircle(line, 7f, o)
                prev = o
            }
        }
        val arr = d.weeks.mapNotNull { it.third }
        if (arr.size >= 2) {
            Spacer(Modifier.height(8.dp))
            val delta = arr.last() - arr.first()
            Text("Arrival: ${clockMin(arr.first())} \u2192 ${clockMin(arr.last())}" + when {
                delta <= -5 -> " \u00b7 ${-delta} min earlier \uD83D\uDC4D"
                delta >= 5 -> " \u00b7 $delta min later"
                else -> " \u00b7 steady"
            }, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
        }
    }
}

/** Personal goals for this month: arrive by a time, and no short days. */
@Composable
private fun GoalsCard(days: List<DayReport>, label: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val c = Soft.colors
    val s = AttendanceController.settings
    var goalMin by remember { mutableStateOf(s.goalArrivalMin) }
    val worked = days.filter { it.firstInMs != null }
    val onTime = if (goalMin < 0) 0 else worked.count { d ->
        java.time.Instant.ofEpochMilli(d.firstInMs!!).atZone(ZoneId.systemDefault()).toLocalTime().let { it.hour * 60 + it.minute } <= goalMin
    }
    val shortDays = days.count { it.state == DayState.SHORT }
    SoftCard {
        Text("Goals \u00b7 $label", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (goalMin < 0) "\uD83C\uDFAF Arrive by \u2014 (tap Set)" else "\uD83C\uDFAF Arrive by ${clockMin(goalMin)}",
                    style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
                if (goalMin >= 0) Text("$onTime of ${worked.size} days so far", style = MaterialTheme.typography.bodySmall,
                    color = if (onTime == worked.size) c.success else c.warning)
            }
            MiniAction(if (goalMin < 0) "Set" else "Change") {
                val init = if (goalMin < 0) 9 * 60 + 45 else goalMin
                android.app.TimePickerDialog(ctx, { _, h, mm -> goalMin = h * 60 + mm; s.goalArrivalMin = goalMin }, init / 60, init % 60, false).show()
            }
        }
        if (goalMin >= 0 && worked.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp)).background(c.cardMuted)) {
                Box(Modifier.fillMaxWidth(onTime.toFloat() / worked.size).height(6.dp).background(c.success))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(if (shortDays == 0) "\u2705 No short days" else "\u26A0 $shortDays short day${if (shortDays == 1) "" else "s"} \u2014 goal: none",
            style = MaterialTheme.typography.bodyLarge, color = if (shortDays == 0) c.success else c.warning)
    }
}
