package com.attendance.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class DutyRulesTest {
    private val h = 3_600_000L

    @Test fun dutyStaysOpenDuringTheDay() {
        assertNull(DutyRules.autoEndMs(15 * h, 18 * h, 23 * h, 20 * h))
    }

    @Test fun dutyEndsAtLogoutOnceTheDayIsOver() {
        assertEquals(18 * h, DutyRules.autoEndMs(15 * h, 18 * h, 23 * h, 23 * h + 5))
    }

    @Test fun dutyStartedAfterLogoutEndsNow() {
        assertEquals(24 * h, DutyRules.autoEndMs(19 * h, 18 * h, 23 * h, 24 * h))
    }

    @Test fun noLogoutKnownEndsNow() {
        assertEquals(24 * h, DutyRules.autoEndMs(15 * h, null, 23 * h, 24 * h))
    }

    @Test fun staleQuestionExpiresWhenTheDayIsOver() {
        // Asked at 9 PM, logout 8 PM, cut-off 11 PM.
        assertTrue(DutyRules.pendingQuestionExpired(21 * h, 20 * h, 23 * h, 21 * h + 1))   // exit after logout
        assertTrue(DutyRules.pendingQuestionExpired(15 * h, 20 * h, 23 * h, 23 * h))       // day over
        assertFalse(DutyRules.pendingQuestionExpired(15 * h, 20 * h, 23 * h, 16 * h))      // left at 3 PM, still working day
        assertFalse(DutyRules.pendingQuestionExpired(15 * h, null, 23 * h, 16 * h))
    }
}
