package com.attendance.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupCoachTest {
    @Test fun countsDoneStepsAndFindsTheNextOne() {
        val p = SetupCoach.progress(true, true, true, true, false, false)
        assertEquals(4, p.doneCount)
        assertEquals(SetupCoach.Step.FIRST_PUNCH, p.next?.step)
        assertFalse(p.complete)
    }

    @Test fun allDoneIsComplete() {
        val p = SetupCoach.progress(true, true, true, true, true, true)
        assertTrue(p.complete)
        assertEquals(null, p.next)
        assertEquals(1f, p.fraction, 0f)
    }

    @Test fun nothingDoneStartsAtOffice() {
        val p = SetupCoach.progress(false, false, false, false, false, false)
        assertEquals(SetupCoach.Step.OFFICE, p.next?.step)
        assertEquals(0f, p.fraction, 0f)
    }
}
