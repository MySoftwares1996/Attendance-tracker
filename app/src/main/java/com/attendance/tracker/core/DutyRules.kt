package com.attendance.tracker.core

object DutyRules {
    /**
     * When an open on-duty stretch should be closed automatically, or null to leave it open.
     * Once the working day is over ([nowMs] >= [cutoffMs]) duty ends at the logout time
     * ([expectedEndMs]) if that falls inside the stretch, otherwise at [nowMs].
     */
    fun autoEndMs(dutyStartMs: Long, expectedEndMs: Long?, cutoffMs: Long, nowMs: Long): Long? {
        if (nowMs < cutoffMs) return null
        return expectedEndMs?.takeIf { it > dutyStartMs && it <= nowMs } ?: nowMs
    }
}
