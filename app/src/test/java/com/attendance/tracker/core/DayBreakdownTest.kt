package com.attendance.tracker.core

import com.attendance.tracker.core.DayBreakdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DayBreakdownTest {
    private val h = 3600L

    @Test fun skippedLunchTakesTheWholeAllowanceOff() {
        val b = DayBreakdown(9 * h, 0, 0, 0, h, 8 * h, 8 * h + 1800)
        assertEquals(h, b.unusedAllowanceSec)
        assertEquals(8 * h, b.linesNetSec)
        assertFalse(b.stillCounting)
    }

    @Test fun longerLunchTakesNothingMoreOff() {
        val b = DayBreakdown(8 * h, 0, 0, h + 300, h, 8 * h, 8 * h)
        assertEquals(0, b.unusedAllowanceSec)
        assertEquals(8 * h, b.linesNetSec)
    }

    @Test fun dutyAndPermissionAddToTheNet() {
        val b = DayBreakdown(7 * h, 45 * 60L, 30 * 60L, h, h, 8 * h + 15 * 60L, 8 * h + 1800)
        assertEquals(8 * h + 15 * 60L, b.linesNetSec)
        assertEquals(15 * 60L + 15 * 60L, b.shortSec)
    }

    @Test fun overtimeIsNetOverTarget() {
        val b = DayBreakdown(10 * h, 0, 0, h, h, 9 * h, 8 * h + 1800)
        assertEquals(1800L, b.overtimeSec)
    }

    @Test fun liveDayIsFlaggedAsStillCounting() {
        val b = DayBreakdown(3 * h, 0, 0, 0, h, 3 * h, 8 * h)
        assertTrue(b.stillCounting)
    }
}
