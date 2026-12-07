package com.attendance.tracker.core

/**
 * Plain-language lines that explain how a day's net hours were reached.
 * Mirrors [WorkedTime.netSec]: office + on duty + permission, minus the part of the lunch allowance not taken.
 */
data class DayBreakdown(
    val officeSec: Long,
    val dutySec: Long,
    val permissionSec: Long,
    val lunchTakenSec: Long,
    val allowanceSec: Long,
    val netSec: Long,
    val targetSec: Long,
) {
    /** Part of the lunch allowance that was not used and comes off the day. */
    val unusedAllowanceSec: Long get() = (allowanceSec - lunchTakenSec).coerceAtLeast(0)

    /** What the lines add up to; differs from [netSec] only while today is still running. */
    val linesNetSec: Long get() = (officeSec + dutySec + permissionSec - unusedAllowanceSec).coerceAtLeast(0)

    val overtimeSec: Long get() = WorkedTime.overtimeSec(netSec, targetSec)
    val shortSec: Long get() = (targetSec - netSec).coerceAtLeast(0)

    /** True when the shown net is a live number that the lines don't (yet) add up to. */
    val stillCounting: Boolean get() = kotlin.math.abs(linesNetSec - netSec) >= 60
}
