package com.attendance.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhyNoPunchTest {
    private val ok = WhyNoPunch.Inputs(true, true, false, true, true, true, true, 1, null, Presence.INSIDE, -60.0)

    @Test fun healthyAndInside() {
        val r = WhyNoPunch.reasons(ok)
        assertEquals(1, r.size); assertTrue("already has you inside" in r[0].text)
    }

    @Test fun blockersFirst() {
        val r = WhyNoPunch.reasons(ok.copy(locationSwitchOn = false, batteryUnrestricted = false))
        assertEquals(WhyNoPunch.Fix.LOCATION_SWITCH, r[0].fix); assertEquals(WhyNoPunch.Fix.BATTERY, r[1].fix)
    }

    @Test fun permissions() {
        assertEquals(WhyNoPunch.Fix.LOCATION_PERMISSION, WhyNoPunch.reasons(ok.copy(backgroundLocation = false))[0].fix)
        assertEquals(WhyNoPunch.Fix.OFFICE_SETUP, WhyNoPunch.reasons(ok.copy(officeSet = false))[0].fix)
    }

    @Test fun atBoundaryAndStale() {
        assertTrue("right at the boundary" in WhyNoPunch.reasons(ok.copy(edgeDistanceM = 12.0, presence = Presence.INSIDE))[0].text)
        val r = WhyNoPunch.reasons(ok.copy(lastFixAgeMin = 25, lastReject = "Low GPS accuracy (±120 m)"))
        assertTrue(r.any { "ignored" in it.text } && r.any { "25 min" in it.text })
        assertTrue(WhyNoPunch.reasons(ok.copy(lastFixAgeMin = null)).any { "No GPS reading" in it.text })
    }
}
