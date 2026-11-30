package com.attendance.tracker.core

import org.junit.Assert.assertEquals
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
}
