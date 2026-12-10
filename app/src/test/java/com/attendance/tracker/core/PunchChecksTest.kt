package com.attendance.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PunchChecksTest {
    @Test fun arrivalAsk() {
        assertTrue(PunchChecks.shouldAskArrival(665, 625, PunchMethod.Quality.WEAK))
        assertTrue(PunchChecks.shouldAskArrival(585, 625, PunchMethod.Quality.FAIR))
        assertFalse(PunchChecks.shouldAskArrival(665, 625, PunchMethod.Quality.GOOD))
        assertFalse(PunchChecks.shouldAskArrival(640, 625, PunchMethod.Quality.WEAK))
        assertFalse(PunchChecks.shouldAskArrival(700, null, PunchMethod.Quality.WEAK))
        assertFalse(PunchChecks.shouldAskArrival(700, 625, PunchMethod.Quality.MANUAL))
    }

    @Test fun accuracyLine() {
        val i = listOf("Left HQ via Main gate (gate time)", "Entered HQ", "Left HQ \u00b7 GPS was weak: x", "Manual \u00b7 y").map { PunchMethod.of(it, 8f) }
        assertEquals("3 of 4 punches automatic \u00b7 1 from weak GPS \u00b7 1 by hand", PunchChecks.accuracyLine(i))
        assertEquals("no punches", PunchChecks.accuracyLine(emptyList()))
    }

    @Test fun gap() {
        assertTrue(PunchChecks.gapNeedsAsking(90, true, false))
        assertFalse(PunchChecks.gapNeedsAsking(10, true, false))
        assertFalse(PunchChecks.gapNeedsAsking(90, false, false))
        assertFalse(PunchChecks.gapNeedsAsking(90, true, true))
    }

    @Test fun leaveNow() {
        val l = PunchChecks.leaveNow(7 * 3600 + 34 * 60L, 8 * 3600 + 30 * 60L)
        assertEquals(56 * 60L, l.shortSec); assertEquals(56, l.permissionMin)
        assertEquals(0, PunchChecks.leaveNow(9 * 3600L, 8 * 3600L).permissionMin)
    }

    @Test fun regional() {
        assertEquals("Ambedkar Jayanti", RegionalHolidays.name(LocalDate.of(2027, 4, 14)))
        assertNull(RegionalHolidays.name(LocalDate.of(2027, 4, 15)))
        assertEquals(3, RegionalHolidays.forYear(2027).size)
    }

    @Test fun leaveStatus() {
        val pend = LeaveNote.format("CL", false, " trip ", pending = true)
        val p = LeaveNote.parse(pend)!!
        assertTrue(p.pending); assertEquals("CL", p.code); assertEquals("trip", p.reason)
        val a = LeaveNote.parse(LeaveNote.approved(pend))!!
        assertFalse(a.pending); assertEquals("trip", a.reason)
        val half = LeaveNote.parse(LeaveNote.format("SL", true, "fever", pending = true))!!
        assertTrue(half.half); assertTrue(half.pending)
        assertFalse(LeaveNote.parse("LEAVE:EL \u00b7 old")!!.pending)
        assertTrue(LeaveNote.isPaidHalfDay("HALF_DAY", LeaveNote.format("CL", true, "x", pending = true)))
    }
}
