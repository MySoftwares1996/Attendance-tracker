package com.attendance.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PunchMethodTest {
    @Test fun gateTime() {
        val i = PunchMethod.of("Entered HQ via Main gate (gate time)", 8f)
        assertEquals(PunchMethod.Kind.GATE, i.kind)
        assertEquals("Main gate", i.gate)
        assertEquals(PunchMethod.Quality.GOOD, i.quality)
        assertEquals("Main gate · ±8 m", i.detail)
    }

    @Test fun pathGate() {
        val i = PunchMethod.of("Entered HQ via Back gate (gate & time from your path) · noticed 10:31 AM (+6 min)", 12f)
        assertEquals(PunchMethod.Kind.PATH, i.kind)
        assertEquals("Back gate", i.gate)
        assertEquals(6, i.noticedLateMin)
    }

    @Test fun boundaryAndPath() {
        assertEquals(PunchMethod.Kind.BOUNDARY, PunchMethod.of("Left HQ").kind)
        assertEquals(PunchMethod.Kind.PATH, PunchMethod.of("Left HQ · time estimated from your path").kind)
    }

    @Test fun fallbacks() {
        assertEquals(PunchMethod.Kind.SUSTAINED, PunchMethod.of("Left HQ · confirmed by your position over several minutes", 22f).kind)
        val w = PunchMethod.of("Left HQ · GPS was weak: time of your last good reading in the office", 318f)
        assertEquals(PunchMethod.Kind.WEAK_GPS, w.kind)
        assertEquals(PunchMethod.Quality.WEAK, w.quality)
        assertEquals(PunchMethod.Kind.GAP, PunchMethod.of("Entered HQ · detected after 22 min without location, time approximate").kind)
        assertEquals(PunchMethod.Kind.ALREADY_INSIDE, PunchMethod.of("Entered HQ (already inside when tracking started)").kind)
    }

    @Test fun manualAndEdited() {
        val m = PunchMethod.of("Manual · phone was off", 5f)
        assertEquals(PunchMethod.Kind.MANUAL, m.kind)
        assertNull(m.accuracyM)
        val e = PunchMethod.of("Entered HQ via Main gate (gate time) · Edited from 10:44 AM (late)", 9f)
        assertEquals(PunchMethod.Kind.GATE, e.kind)
        assertTrue(e.edited)
        assertEquals(PunchMethod.Quality.MANUAL, e.quality)
    }

    @Test fun poorAccuracyIsFair() {
        assertEquals(PunchMethod.Quality.FAIR, PunchMethod.of("Left HQ", 60f).quality)
    }

    @Test fun summary() {
        val s = PunchMethod.summary(listOf(PunchMethod.of("Left HQ", 8f), PunchMethod.of("Manual · x")))
        assertEquals(1, s.auto); assertEquals(2, s.total); assertEquals("Partly by hand", s.label)
        assertEquals("Check 1", PunchMethod.summary(listOf(PunchMethod.of("Left HQ · GPS was weak: x"))).label)
    }
}
