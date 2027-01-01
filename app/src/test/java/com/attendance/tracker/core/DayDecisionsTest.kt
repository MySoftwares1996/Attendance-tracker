package com.attendance.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class DayDecisionsTest {
    private val weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)

    @Test fun halfDayHalvesTargetAndDropsLunchAllowance() {
        assertEquals(510 * 60L, DayDecisions.netTargetSec(510, false))
        assertEquals(255 * 60L, DayDecisions.netTargetSec(510, true))
        assertEquals(45 * 60L, DayDecisions.lunchAllowanceSec(45, false))
        assertEquals(0L, DayDecisions.lunchAllowanceSec(45, true))
    }

    @Test fun briefDriftIsFalseOutButFarOrLongIsNot() {
        assertTrue(DayDecisions.isFalseOut(60_000, 25.0))
        assertTrue(DayDecisions.isFalseOut(Rules.GLITCH_MAX_GAP_MS, Rules.GLITCH_MAX_BEYOND_M))
        assertFalse(DayDecisions.isFalseOut(Rules.GLITCH_MAX_GAP_MS + 1, 10.0))
        assertFalse(DayDecisions.isFalseOut(60_000, Rules.GLITCH_MAX_BEYOND_M + 1))
        assertFalse(DayDecisions.isFalseOut(-1, 10.0))
        assertFalse("no readings: keep the punch", DayDecisions.isFalseOut(60_000, null))
    }

    @Test fun weekBalanceSkipsOffDaysMarksAndEmptyDays() {
        assertTrue(DayDecisions.countsTowardWeekBalance(DayOfWeek.MONDAY, weekdays, null, true))
        assertFalse(DayDecisions.countsTowardWeekBalance(DayOfWeek.SATURDAY, weekdays, null, true))
        assertFalse(DayDecisions.countsTowardWeekBalance(DayOfWeek.MONDAY, weekdays, null, false))
        assertFalse(DayDecisions.countsTowardWeekBalance(DayOfWeek.MONDAY, weekdays, DayMark.PRESENT, true))
        assertFalse(DayDecisions.countsTowardWeekBalance(DayOfWeek.MONDAY, weekdays, DayMark.ABSENT, true))
        assertTrue("half day still counts", DayDecisions.countsTowardWeekBalance(DayOfWeek.MONDAY, weekdays, DayMark.HALF_DAY, true))
    }

    @Test fun permissionRoundsUpToThirtyMinutes() {
        assertEquals(30, DayDecisions.permissionNeededMin(60))
        assertEquals(30, DayDecisions.permissionNeededMin(30 * 60))
        assertEquals(60, DayDecisions.permissionNeededMin(30 * 60 + 1))
        assertEquals(60, DayDecisions.permissionNeededMin(45 * 60))
    }

    private fun short(lunch: Long = 0, min: Int = 600, lastOut: Long? = null, now: Long = 10_000_000, net: Long = 6 * 3600) =
        DayDecisions.earlyLeaveShortSec(lunch, min, 840, 600, lastOut, now, 45, 8 * 3600, net)

    @Test fun earlyLeaveReportsShortfall() = assertEquals(2 * 3600L, short(lunch = 700, min = 900))

    @Test fun earlyLeaveStaysQuietAtLunchTime() {
        assertNull("lunch not real yet, before lunch deduct time", short(lunch = 5, min = 700))
        assertNull("out for less than a lunch break", short(lunch = 700, min = 700, lastOut = 10_000_000 - 30 * 60_000L))
    }

    @Test fun earlyLeaveAsksAfterLongAbsenceOrLateInDay() {
        assertEquals(2 * 3600L, short(lunch = 700, min = 700, lastOut = 10_000_000 - 80 * 60_000L))
        assertEquals(2 * 3600L, short(lunch = 0, min = 900, lastOut = 10_000_000 - 5 * 60_000L))
    }

    @Test fun earlyLeaveIgnoresUnderAMinute() = assertNull(short(lunch = 700, min = 900, net = 8 * 3600 - 59))

    @Test fun usualArrivalAveragesOrIsNull() {
        assertNull(DayDecisions.usualArrivalMin(emptyList()))
        assertEquals(555, DayDecisions.usualArrivalMin(listOf(540, 550, 575)))
    }

    @Test fun missedOutOnlyWhenLastPunchIsIn() {
        assertEquals(123L, DayDecisions.missedOutAt(true, 123))
        assertNull(DayDecisions.missedOutAt(false, 123))
        assertNull(DayDecisions.missedOutAt(null, null))
    }

    @Test fun lunchLogSumsPairsAndRunningLunch() {
        val log = listOf(true to 0L, false to 600_000L, true to 1_000_000L, false to 1_300_000L)
        assertEquals(900L, DayDecisions.lunchLogSec(log, null, 2_000_000L, 0, 86_400_000L))
        assertEquals(900L + 100L, DayDecisions.lunchLogSec(log, 1_900_000L, 2_000_000L, 0, 86_400_000L))
    }

    @Test fun lunchLogIgnoresStrayEndAndOtherDaysActiveLunch() {
        assertEquals(0L, DayDecisions.lunchLogSec(listOf(false to 5_000L), null, 10_000L, 0, 86_400_000L))
        assertEquals(0L, DayDecisions.lunchLogSec(emptyList(), 999_999_999L, 1_000_000_000L, 0, 86_400_000L))
    }
}
