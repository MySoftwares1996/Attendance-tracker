package com.attendance.tracker.core

import java.time.DayOfWeek

/** Day-level decisions that used to live inside AttendanceController. Pure, so they are covered by unit tests. */
object DayDecisions {
    /** Lunch allowance for a day: none on a half day. */
    fun lunchAllowanceSec(maxLunchMinutes: Int, halfDay: Boolean): Long = if (halfDay) 0L else maxLunchMinutes * 60L

    /** Net target for a day: halved on a half day. */
    fun netTargetSec(netMinutes: Int, halfDay: Boolean): Long = (netMinutes * 60L).let { if (halfDay) it / 2 else it }

    /** An OUT followed by an IN is GPS drift when it was brief and the readings in between never went far outside. */
    fun isFalseOut(gapMs: Long, farthestBeyondM: Double?): Boolean =
        gapMs in 0..Rules.GLITCH_MAX_GAP_MS && farthestBeyondM != null && farthestBeyondM <= Rules.GLITCH_MAX_BEYOND_M

    /** Whether a past day counts toward this week's running balance. */
    fun countsTowardWeekBalance(dow: DayOfWeek, workDays: Set<DayOfWeek>, mark: DayMark?, hasCheckIn: Boolean): Boolean =
        dow in workDays && mark?.fullDayOff != true && mark != DayMark.PRESENT && mark != DayMark.ABSENT && hasCheckIn

    /** Permission needed to cover a shortfall, rounded up to the next 30 minutes. */
    fun permissionNeededMin(shortSec: Long): Int = if (shortSec <= 0) 0 else (((shortSec + 59) / 60 + 29) / 30 * 30).toInt()

    /**
     * Seconds short of the target when you have left the office early, or null when there is nothing to ask about:
     * lunch not yet real, probably still at lunch, or the shortfall is under a minute.
     */
    fun earlyLeaveShortSec(
        lunchSec: Long, minOfDay: Int, lunchDeductAtMin: Int, minRealLunchSec: Long,
        lastOutMs: Long?, nowMs: Long, maxLunchMinutes: Int, targetSec: Long, netSec: Long,
    ): Long? {
        if (lunchSec < minRealLunchSec && minOfDay < lunchDeductAtMin) return null
        if (lastOutMs != null && minOfDay < lunchDeductAtMin && nowMs - lastOutMs < (maxLunchMinutes + 30) * 60_000L) return null
        val short = targetSec - netSec
        return if (short < 60) null else short
    }

    /** Average first-IN minute-of-day, or null with no history. */
    fun usualArrivalMin(firstInMinutes: List<Int>): Int? = if (firstInMinutes.isEmpty()) null else firstInMinutes.sum() / firstInMinutes.size

    /** Yesterday ended with an IN and no OUT: returns that IN's time. */
    fun missedOutAt(lastPunchIsIn: Boolean?, lastPunchMs: Long?): Long? = if (lastPunchIsIn == true) lastPunchMs else null

    /**
     * Seconds of lunch from a day's log of (isStart, timeMs) entries in order, plus a lunch still running.
     * An END without a START is ignored; a second START replaces the first.
     */
    fun lunchLogSec(log: List<Pair<Boolean, Long>>, activeStartMs: Long?, nowMs: Long, dayFromMs: Long, dayToMs: Long): Long {
        var total = 0L
        var open: Long? = null
        for ((isStart, t) in log) {
            if (isStart) open = t else { open?.let { total += ((t - it) / 1000).coerceAtLeast(0) }; open = null } // a clock change must never make lunch negative
        }
        if (activeStartMs != null && activeStartMs in dayFromMs until dayToMs) total += ((nowMs - activeStartMs) / 1000).coerceAtLeast(0)
        return total
    }
}
