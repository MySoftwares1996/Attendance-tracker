package com.attendance.tracker.core

import java.time.LocalDateTime

object StatusResolver {

    fun resolve(
        now: LocalDateTime,
        nowMs: Long,
        plan: DayPlan,
        schedule: WorkSchedule,
        presence: Presence,
        lunch: LunchState,
        /** Out of the office on official work: counts as working. */
        onDuty: Boolean = false,
    ): WorkStatus {
        if (plan.dayOff != null) return WorkStatus.DAY_OFF
        if (!plan.workDay || now >= plan.cutoff) return WorkStatus.OUTSIDE_WORKING_HOURS
        if (lunch.active) {
            val mins = (nowMs - lunch.startedAtMs) / 60_000
            // The allowance is per day, so earlier lunches today count too.
            val over = mins >= schedule.maxLunchMinutes || plan.lunchTakenSec >= schedule.maxLunchMinutes * 60L
            return if (over) WorkStatus.LUNCH_EXCEEDED else WorkStatus.ON_LUNCH
        }
        if (onDuty && presence != Presence.INSIDE) return WorkStatus.ON_DUTY
        val start = plan.start
        // Your day starts when you arrive: until then it hasn't started (there is no arrival deadline).
        if (start == null) return WorkStatus.NOT_STARTED
        if (now < start) return WorkStatus.NOT_STARTED
        val end = plan.expectedEnd
        if (end != null && now >= end) {
            return if (presence == Presence.INSIDE) WorkStatus.OVERTIME else WorkStatus.DAY_COMPLETE
        }
        return when (presence) {
            Presence.INSIDE -> WorkStatus.IN_OFFICE
            Presence.OUTSIDE -> WorkStatus.OUTSIDE_OFFICE
            Presence.UNKNOWN -> WorkStatus.UNKNOWN
        }
    }

    /** Returns an error message if lunch cannot be declared now, otherwise null. */
    fun canStartLunch(now: LocalDateTime, plan: DayPlan, schedule: WorkSchedule, lunch: LunchState): String? {
        val start = plan.start
        return when {
            lunch.active -> "Lunch break already started"
            plan.dayOff != null -> "Today is marked as ${plan.dayOff}"
            !plan.workDay || now >= plan.cutoff -> "Lunch can only be declared on a working day"
            start == null -> "Reach the office first — your day starts when you arrive"
            now < start -> "Working hours haven't started yet"
            plan.expectedEnd != null && now >= plan.expectedEnd -> "Your working day is already complete"
            else -> null
        }
    }
}
