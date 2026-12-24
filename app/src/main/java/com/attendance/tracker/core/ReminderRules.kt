package com.attendance.tracker.core

import java.time.DayOfWeek

/** When the periodic reminders are due. Pure, so the boundaries are tested instead of read off the controller. */
object ReminderRules {
    /** Last month's summary: from the 1st (after [fromMin]) up to the 5th, in case the phone was idle on the 1st. */
    fun monthlySummaryDue(dayOfMonth: Int, minOfDay: Int, fromMin: Int): Boolean = dayOfMonth in 1..5 && minOfDay >= fromMin

    /** "Did your salary arrive?" a few days into the month. */
    fun payCheckDue(dayOfMonth: Int, minOfDay: Int, fromMin: Int): Boolean = dayOfMonth in 3..10 && minOfDay >= fromMin

    /** Weekly report: Saturday after [fromMin], or any time on Sunday if Saturday was missed. */
    fun weeklyReportDue(dow: DayOfWeek, minOfDay: Int, fromMin: Int): Boolean =
        (dow == DayOfWeek.SATURDAY && minOfDay >= fromMin) || dow == DayOfWeek.SUNDAY

    enum class BackupNudge { NONE, NEVER, STALE }

    /** Nag about backups only when there is something worth losing ([minEvents]) and nothing recent is saved. */
    fun backupNudge(events: Int, configured: Boolean, lastBackupMs: Long, nowMs: Long,
                    minEvents: Int = 20, staleAfterMs: Long = 7 * 86_400_000L): BackupNudge = when {
        events < minEvents -> BackupNudge.NONE
        !configured -> BackupNudge.NEVER
        nowMs - lastBackupMs > staleAfterMs -> BackupNudge.STALE
        else -> BackupNudge.NONE
    }
}
