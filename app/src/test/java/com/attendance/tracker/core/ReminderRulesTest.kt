package com.attendance.tracker.core

import com.attendance.tracker.core.ReminderRules.BackupNudge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class ReminderRulesTest {
    private val day = 86_400_000L

    @Test fun monthlySummaryRunsFirstFiveDaysAfterTheStartTime() {
        assertTrue(ReminderRules.monthlySummaryDue(1, 540, 540))
        assertFalse(ReminderRules.monthlySummaryDue(1, 539, 540))
        assertTrue(ReminderRules.monthlySummaryDue(5, 900, 540))
        assertFalse(ReminderRules.monthlySummaryDue(6, 900, 540))
    }

    @Test fun payCheckWindowIsThirdToTenth() {
        assertFalse(ReminderRules.payCheckDue(2, 700, 540))
        assertTrue(ReminderRules.payCheckDue(3, 700, 540))
        assertTrue(ReminderRules.payCheckDue(10, 700, 540))
        assertFalse(ReminderRules.payCheckDue(11, 700, 540))
    }

    @Test fun weeklyReportSaturdayEveningOrAnyTimeSunday() {
        assertFalse(ReminderRules.weeklyReportDue(DayOfWeek.SATURDAY, 600, 1080))
        assertTrue(ReminderRules.weeklyReportDue(DayOfWeek.SATURDAY, 1080, 1080))
        assertTrue(ReminderRules.weeklyReportDue(DayOfWeek.SUNDAY, 0, 1080))
        assertFalse(ReminderRules.weeklyReportDue(DayOfWeek.FRIDAY, 1200, 1080))
    }

    @Test fun backupNudgeNeedsEnoughRecordsFirst() =
        assertEquals(BackupNudge.NONE, ReminderRules.backupNudge(19, false, 0, 10 * day))

    @Test fun noBackupFileIsNeverBackedUp() =
        assertEquals(BackupNudge.NEVER, ReminderRules.backupNudge(500, false, 0, 10 * day))

    @Test fun oldBackupIsStaleRecentOneIsNot() {
        assertEquals(BackupNudge.STALE, ReminderRules.backupNudge(500, true, 1 * day, 10 * day))
        assertEquals(BackupNudge.NONE, ReminderRules.backupNudge(500, true, 5 * day, 10 * day))
    }
}
