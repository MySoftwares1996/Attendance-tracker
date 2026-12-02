package com.attendance.tracker.core

/** Fixed rules and thresholds used by reminders and detection, named in one place. */
object Rules {
    // ---- Automatic lunch detection (an OUT then IN) ----
    /** Only an OUT between these times of day is considered a possible lunch. */
    const val AUTO_LUNCH_OUT_FROM_MIN = 11 * 60
    const val AUTO_LUNCH_OUT_TO_MIN = 16 * 60 + 30
    /** Only an outing this long (minutes) is asked about. */
    const val AUTO_LUNCH_MIN_GAP_MIN = 10L
    const val AUTO_LUNCH_MAX_GAP_MIN = 150L

    // ---- Reminders ----
    const val MORNING_CHECK_FROM_MIN = 10 * 60 + 30
    const val MORNING_CHECK_TO_MIN = 13 * 60
    /** "You're at the office but no IN" only when this close to the boundary (metres). */
    const val MORNING_CHECK_NEAR_M = 150.0
    const val NO_LUNCH_REMINDER_FROM_MIN = 14 * 60
    const val BREAK_NUDGE_HOURS = 2L
    const val MONTHLY_SUMMARY_FROM_MIN = 9 * 60
    const val MISSED_OUT_CHECK_FROM_MIN = 6 * 60
    const val WEEKLY_REPORT_SATURDAY_FROM_MIN = 18 * 60
    /** Lunch this many minutes over the allowance triggers the "lunch is over" alert. */
    const val LUNCH_OVER_ALERT_SEC = 5 * 60L
    /** "Not me – undo" works for this long after a punch. */
    const val UNDO_WINDOW_MS = 5 * 60_000L

    // ---- GPS scheduling ----
    /** Precise GPS is wanted from this time of day on working days (until the overtime cut-off). */
    const val HIGH_ACCURACY_FROM_MIN = 5 * 60
    /** A gap between ticks longer than this is not counted as time (a frozen service). */
    const val MAX_TICK_GAP_SEC = 5 * 60L

    // ---- False OUT (GPS drift near the gate) ----
    /** An OUT followed by an IN within this long, never getting beyond [GLITCH_MAX_BEYOND_M], is treated as drift. */
    const val GLITCH_MAX_GAP_MS = 4 * 60_000L
    const val GLITCH_MAX_BEYOND_M = 40.0

    // ---- Home / commute ----
    const val HOME_ARRIVE_M = 120.0
    const val HOME_LEAVE_M = 250.0
    const val HOME_MAX_ACCURACY_M = 60f

    // ---- On duty ----
    const val DUTY_DISTANCE_MAX_ACCURACY_M = 30f
    /** Movement below this between two readings is GPS jitter, not travel (metres). */
    const val DUTY_JITTER_M = 25.0
    const val SITE_MAX_ACCURACY_M = 40f
    /** Consecutive readings at / away from a client site before duty starts / ends. */
    const val SITE_CONFIRM_READINGS = 3

    // ---- Leave ----
    /** Days a month is split into for the value of one earned-leave day (basic ÷ this). */
    const val ENCASHMENT_DAYS = 26
    /** Imported "outside time" is placed from this time of day (an estimate). */
    const val IMPORT_BREAK_FROM_MIN = 13 * 60 + 30
}
