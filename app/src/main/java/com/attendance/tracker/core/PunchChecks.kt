package com.attendance.tracker.core

import kotlin.math.abs

/** Small decisions about punches that need a human look. */
object PunchChecks {
    /**
     * Ask "did you really arrive then?" when an IN is far from your usual arrival AND its time was not
     * measured precisely (weak GPS, held position, found after a gap). A precise gate or path time is trusted.
     */
    fun shouldAskArrival(inMin: Int, usualMin: Int?, quality: PunchMethod.Quality, thresholdMin: Int = 30): Boolean =
        usualMin != null && quality != PunchMethod.Quality.GOOD && quality != PunchMethod.Quality.MANUAL &&
            abs(inMin - usualMin) >= thresholdMin

    /** One line about how automatic a set of punches was, e.g. "9 of 10 punches automatic \u00b7 1 from weak GPS". */
    fun accuracyLine(infos: List<PunchMethod.Info>): String {
        if (infos.isEmpty()) return "no punches"
        val manual = infos.count { it.quality == PunchMethod.Quality.MANUAL }
        val weak = infos.count { it.quality == PunchMethod.Quality.WEAK }
        val s = StringBuilder("${infos.size - manual} of ${infos.size} punches automatic")
        if (weak > 0) s.append(" \u00b7 $weak from weak GPS")
        if (manual > 0) s.append(" \u00b7 $manual by hand")
        return s.toString()
    }

    /** A tracking gap long enough, during working time, to be worth asking "were you in the office?". */
    fun gapNeedsAsking(gapMin: Long, workingTime: Boolean, locationOffByUser: Boolean): Boolean =
        workingTime && !locationOffByUser && gapMin >= 20

    /** Net time if you left at the moment: what you have, what is missing and the permission that would cover it. */
    data class LeaveNow(val netSec: Long, val shortSec: Long) {
        val permissionMin: Int get() = ((shortSec + 59) / 60).toInt()
    }

    fun leaveNow(netNowSec: Long, targetSec: Long) = LeaveNow(netNowSec, (targetSec - netNowSec).coerceAtLeast(0))
}
