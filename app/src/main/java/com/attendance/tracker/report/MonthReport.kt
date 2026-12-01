package com.attendance.tracker.report

import com.attendance.tracker.AttendanceController
import com.attendance.tracker.core.DayMark
import com.attendance.tracker.core.WorkedTime
import com.attendance.tracker.data.AttendanceEvent
import com.attendance.tracker.data.EventType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

enum class DayState { OK, SHORT, ABSENT, LEAVE, OFF, TODAY, FUTURE }

data class DayReport(
    val date: LocalDate,
    val firstInMs: Long?,
    val lastOutMs: Long?,
    val workedSec: Long,
    val lunchSec: Long,
    val overtimeSec: Long,
    val mark: DayMark?,
    val state: DayState,
    val punches: List<AttendanceEvent>,
    /** Public / company holiday name, if any. */
    val holiday: String? = null,
    /** Permission taken that day, in minutes (counted as worked). */
    val permissionMin: Int = 0,
    /** Time in office + on duty (no lunch rule): comparable with a company "total hours". */
    val presenceSec: Long = 0,
)

data class MonthReport(
    val month: YearMonth,
    val days: List<DayReport>,
    val presentDays: Int,
    val avgSec: Long?,
    val totalSec: Long,
    val overtimeSec: Long,
    val leaveDays: Int,
    val targetSec: Long,
    val holidayDays: Int = 0,
    /** Days you're expected to work this month (work days minus holidays) — basis for one day's pay. */
    val workingDays: Int = 0,
    val absentDays: Int = 0,
    val halfDays: Int = 0,
    val permissionMin: Int = 0,
) {
    /** True once the month has any attendance to pay on: worked days, leave, absence or half days. */
    val hasAttendance: Boolean get() = presentDays > 0 || leaveDays > 0 || absentDays > 0 || halfDays > 0

    /**
     * The payslip only for a month that has attendance. A month with nothing recorded yet (e.g. the 1st)
     * would otherwise show a full-pay figure that isn't based on any work.
     */
    fun payslipIfRecorded(): com.attendance.tracker.core.Payslip? = if (hasAttendance) payslip() else null

    /** This month's payslip with all earnings and deductions, or null when no salary is set. */
    fun payslip(): com.attendance.tracker.core.Payslip? {
        val r = rules()
        if (r.monthlyGross <= 0.0) return null
        return com.attendance.tracker.core.PayCalculator.payslip(r, workingDays, overtimeSec, absentDays, halfDays, month.lengthOfMonth(),
            com.attendance.tracker.core.TaxTables.financialYearOf(month))
    }

    /** Salary settings that applied in this month (a later raise doesn't change past months). */
    fun rules(): com.attendance.tracker.core.SalaryRules = AttendanceController.settings.salaryRulesFor(month)

    /** Working days still ahead this month (today included if not yet worked). */
    fun remainingWorkingDays(): Int = days.count { it.state == DayState.FUTURE || it.state == DayState.TODAY }

}

/** Builds the month view / report from the attendance log. */
object MonthReports {
    fun build(month: YearMonth, nowMs: Long = System.currentTimeMillis()): MonthReport {
        val zone = ZoneId.systemDefault()
        val db = AttendanceController.db
        val sched = AttendanceController.settings.settings.value.schedule
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val first = month.atDay(1); val last = month.atEndOfMonth()
        val events = db.events(first.atStartOfDay(zone).toInstant().toEpochMilli(), last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            .groupBy { Instant.ofEpochMilli(it.timeMs).atZone(zone).toLocalDate() }
        val marks = db.dayMarks(first.toString(), last.toString())
        // Half days that are paid leave (CL / SL / EL / comp-off) lose no pay; only unmarked or unpaid half days do.
        val paidHalfLeave = db.marksWithNotes(first.toString(), last.toString())
            .filter { (_, m, note) -> com.attendance.tracker.core.LeaveNote.isPaidHalfDay(m, note) }
            .map { it.first }.toSet()

        val days = (1..month.lengthOfMonth()).map { d ->
            val date = month.atDay(d)
            val ev = events[date].orEmpty()
            val punches = ev.filter { it.type == EventType.CHECK_IN || it.type == EventType.CHECK_OUT }
            val close = if (date == today) nowMs else ev.maxOfOrNull { it.timeMs } ?: 0L
            val mark0 = marks[date.toString()]
            val perm = AttendanceController.permissionMin(date)
            val required0 = (if (mark0 == DayMark.HALF_DAY) sched.netMinutes / 2 else sched.netMinutes) * 60L
            val worked = when {
                mark0 == DayMark.ABSENT -> 0L
                punches.isNotEmpty() -> AttendanceController.netWorkedSec(ev, close, date)
                mark0 == DayMark.PRESENT -> required0
                else -> 0L
            }
            // Break = declared lunch + outings you came back from (same as the net calculation).
            val lunch = if (punches.isEmpty()) 0L else AttendanceController.presenceSec(ev, close).third
            val mark = marks[date.toString()]
            val holiday = if (mark == null) com.attendance.tracker.data.Holidays.name(date) else null
            val required = (if (mark == DayMark.HALF_DAY) sched.netMinutes / 2 else sched.netMinutes) * 60L
            val firstIn = punches.firstOrNull { it.type == EventType.CHECK_IN }?.timeMs
            val lastOut = punches.lastOrNull { it.type == EventType.CHECK_OUT }?.timeMs
            val workDay = date.dayOfWeek in sched.workDays && holiday == null && mark?.fullDayOff != true
            val state = when {
                date.isAfter(today) && mark?.fullDayOff == true -> DayState.LEAVE
                date.isAfter(today) -> DayState.FUTURE
                mark == DayMark.ABSENT -> DayState.ABSENT
                mark == DayMark.PRESENT && punches.isEmpty() -> DayState.OK
                mark?.fullDayOff == true || (holiday != null && worked == 0L) -> DayState.LEAVE
                // A half-day mark with no punches is already charged as a half day (or is paid leave): not also absent.
                mark == DayMark.HALF_DAY && worked == 0L && date != today -> DayState.LEAVE
                worked == 0L && date == today -> DayState.TODAY
                worked == 0L -> if (workDay) DayState.ABSENT else DayState.OFF
                date == today -> DayState.TODAY
                worked < required && workDay -> DayState.SHORT
                else -> DayState.OK
            }
            DayReport(date, firstIn, lastOut, worked, lunch, if (worked > 0) WorkedTime.overtimeSec(worked, required) else 0,
                mark, state, punches, holiday, perm,
                if (punches.isEmpty()) 0L else AttendanceController.presenceSec(ev, close).let { it.first + it.second })
        }
        val workedDays = days.filter { it.workedSec > 0 }
        return MonthReport(
            month = month, days = days,
            presentDays = workedDays.size,
            avgSec = WorkedTime.averageSec(days.map { it.workedSec }),
            totalSec = workedDays.sumOf { it.workedSec },
            overtimeSec = days.sumOf { it.overtimeSec },
            leaveDays = days.count { it.mark?.fullDayOff == true },
            targetSec = sched.netMinutes * 60L,
            holidayDays = days.count { com.attendance.tracker.data.Holidays.name(it.date) != null && it.date.dayOfWeek in sched.workDays },
            // A public holiday is never a working day, even when you also marked it (that only hides the holiday label).
            workingDays = days.count { it.date.dayOfWeek in sched.workDays && com.attendance.tracker.data.Holidays.name(it.date) == null },
            absentDays = days.count { it.state == DayState.ABSENT },
            halfDays = days.count { it.mark == DayMark.HALF_DAY && it.date.toString() !in paidHalfLeave },
            permissionMin = days.sumOf { it.permissionMin },
        )
    }
}
