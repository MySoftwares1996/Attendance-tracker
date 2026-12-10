package com.attendance.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceEngineTest {
    private val gate = Gate("g1", "Main Gate", 12.97160, 77.59460, 20.0)
    // Office centre; 1e-4 deg latitude ≈ 11.1 m
    private val office = OfficeConfig("HQ", 12.97160, 77.59500, 100.0, listOf(gate))
    private val cfg = AccuracyConfig(maxAccuracyM = 30f, confirmSamples = 3)

    private fun at(dLatM: Double, acc: Float, t: Long, mock: Boolean = false) =
        LocationSample(office.lat + dLatM / 111_195.0, office.lng, acc, t, mock)

    @Test fun confirmsInsideAfterRequiredSamplesAndUsesFirstSampleTime() {
        val e = PresenceEngine()
        var last: PresenceEngine.Result? = null
        for (i in 0 until 3) last = e.process(at(10.0, 10f, 1000L * i), office, cfg, 1000L * i)
        val tr = (last as PresenceEngine.Result.Accepted).transition
        assertNotNull(tr)
        assertEquals(Presence.INSIDE, tr!!.to)
        assertEquals(0L, tr.atMs)
        assertEquals(Presence.INSIDE, e.presence)
    }

    @Test fun boundaryFixesAreAmbiguousAndDoNotFlip() {
        val e = PresenceEngine(Presence.INSIDE)
        // 110 m from centre with ±20 m accuracy: circle straddles the 100 m edge.
        repeat(10) { i ->
            val r = e.process(at(110.0, 20f, 1000L * i), office, cfg, 1000L * i) as PresenceEngine.Result.Accepted
            assertEquals(PresenceEngine.Zone.AMBIGUOUS, r.zone)
        }
        assertEquals(Presence.INSIDE, e.presence)
    }

    @Test fun singleOutlierDoesNotFlip() {
        val e = PresenceEngine(Presence.INSIDE)
        e.process(at(10.0, 10f, 0), office, cfg, 0)
        e.process(at(300.0, 10f, 30_000), office, cfg, 30_000)
        e.process(at(10.0, 10f, 60_000), office, cfg, 60_000)
        assertEquals(Presence.INSIDE, e.presence)
    }

    @Test fun rejectsLowAccuracyMockAndStale() {
        val e = PresenceEngine()
        assertTrue(e.process(at(0.0, 80f, 0), office, cfg, 0) is PresenceEngine.Result.Rejected)
        assertTrue(e.process(at(0.0, 5f, 0, mock = true), office, cfg, 0) is PresenceEngine.Result.Rejected)
        assertTrue(e.process(at(0.0, 5f, 0), office, cfg, 120_000) is PresenceEngine.Result.Rejected)
    }

    @Test fun rejectsTeleportJump() {
        val e = PresenceEngine()
        e.process(at(0.0, 5f, 0), office, cfg, 0)
        val r = e.process(at(5_000.0, 5f, 1_000), office, cfg, 1_000)
        assertTrue(r is PresenceEngine.Result.Rejected)
    }

    @Test fun exitIsAttributedToGate() {
        val e = PresenceEngine(Presence.INSIDE)
        var t = 0L
        // Walk to the gate (gate sits ~43 m west of centre; use its coordinates).
        e.process(LocationSample(gate.lat, gate.lng, 8f, t), office, cfg, t)
        var tr: PresenceEngine.Transition? = null
        for (i in 1..3) {
            t += 15_000
            val r = e.process(at(200.0, 8f, t), office, cfg, t) as PresenceEngine.Result.Accepted
            tr = r.transition ?: tr
        }
        assertNotNull(tr)
        assertEquals(Presence.OUTSIDE, tr!!.to)
        assertEquals("Main Gate", tr.gate?.name)
        // Leaving is timed at the last moment seen at the gate, not when GPS confirmed it.
        assertEquals(0L, tr.atMs)
        assertTrue(tr.timedByGate)
    }

    @Test fun entryIsTimedAtFirstGateSighting() {
        val e = PresenceEngine(Presence.OUTSIDE)
        var t = 0L
        e.process(at(500.0, 8f, t), office, cfg, t)                       // on the road
        var tr: PresenceEngine.Transition? = null
        fun step(r: PresenceEngine.Result) { (r as? PresenceEngine.Result.Accepted)?.transition?.let { tr = it } }
        t += 15_000; step(e.process(LocationSample(gate.lat, gate.lng, 8f, t), office, cfg, t))  // reach gate @15s
        val gateT = t
        t += 15_000; step(e.process(LocationSample(gate.lat, gate.lng, 8f, t), office, cfg, t))  // still at gate
        for (i in 1..3) {
            t += 15_000
            val r = e.process(at(0.0, 8f, t), office, cfg, t) as PresenceEngine.Result.Accepted
            tr = r.transition ?: tr
        }
        assertEquals(Presence.INSIDE, tr!!.to)
        assertEquals(gateT, tr.atMs)
        assertEquals("Main Gate", tr.gate?.name)
    }

    @Test fun gapBeforeTransitionIsReported() {
        val e = PresenceEngine(Presence.INSIDE)
        e.process(at(0.0, 8f, 0), office, cfg, 0)
        // Phone was silent for 40 minutes, next readings are outside.
        var t = 40 * 60_000L
        var tr: PresenceEngine.Transition? = null
        for (i in 1..3) {
            val r = e.process(at(400.0, 8f, t), office, cfg, t) as PresenceEngine.Result.Accepted
            tr = r.transition ?: tr
            t += 10_000
        }
        assertEquals(Presence.OUTSIDE, tr!!.to)
        assertEquals(40 * 60L, tr.gapBeforeSec)
        assertFalse(tr.timedByGate)
    }

    @Test fun everyInAndOutIsDetected() {
        // Simulate a day: in, out for lunch, in, out → exactly 4 alternating punches.
        val e = PresenceEngine(Presence.OUTSIDE)
        val punches = mutableListOf<Presence>()
        var t = 0L
        fun walk(dist: Double, n: Int) = repeat(n) {
            t += 10_000
            (e.process(at(dist, 8f, t), office, cfg, t) as? PresenceEngine.Result.Accepted)?.transition?.let { punches += it.to }
        }
        walk(600.0, 3); walk(300.0, 2); walk(150.0, 2); walk(20.0, 5)     // arrive
        walk(20.0, 20)                                                        // work
        walk(150.0, 2); walk(400.0, 5)                                        // leave for lunch
        walk(150.0, 2); walk(20.0, 5)                                         // come back
        walk(150.0, 2); walk(900.0, 5)                                        // go home
        assertEquals(listOf(Presence.INSIDE, Presence.OUTSIDE, Presence.INSIDE, Presence.OUTSIDE), punches)
    }

    @Test fun lunchExitThroughGateIsQuick() {
        val e = PresenceEngine(Presence.INSIDE)
        var t = 0L
        // Walk through the gate and just outside (edge ~30 m).
        e.process(LocationSample(gate.lat, gate.lng, 8f, t), office, cfg, t)
        var tr: PresenceEngine.Transition? = null
        repeat(4) {
            t += 5_000
            val r = e.process(at(130.0, 8f, t), office, cfg, t) as PresenceEngine.Result.Accepted
            tr = r.transition ?: tr
        }
        assertEquals(Presence.OUTSIDE, tr?.to)   // a few seconds outside after the gate are enough
        assertEquals(0L, tr!!.atMs)              // timed at the gate
    }

    @Test fun gateIsFoundFromThePathWhenNoReadingLandsAtIt() {
        // Arriving by vehicle from the west: one reading 120 m west of the gate, the next 30 m inside it.
        val e = PresenceEngine(Presence.OUTSIDE)
        val kx = 111_195.0 * kotlin.math.cos(Math.toRadians(gate.lat))
        fun west(m: Double, t: Long) = LocationSample(gate.lat, gate.lng - m / kx, 8f, t)
        var t = 0L
        e.process(west(120.0, t), office, cfg, t)
        var tr: PresenceEngine.Transition? = null
        repeat(3) { i ->
            t += 15_000
            val r = e.process(west(-(30.0 + i), t), office, cfg, t) as PresenceEngine.Result.Accepted
            tr = r.transition ?: tr
        }
        assertEquals(Presence.INSIDE, tr?.to)
        assertEquals("Main Gate", tr!!.gate?.name)
        assertTrue(tr!!.gateFromPath)
    }

    @Test fun weakReadingsJustOutsideCannotPunchOut() {
        // Indoors after the phone wakes: ±32 m readings that look ~40 m outside. No OUT.
        val e = PresenceEngine(Presence.INSIDE)
        var t = 0L
        repeat(5) {
            t += 15_000
            val r = e.process(at(170.0, 32f, t), office, AccuracyConfig(maxAccuracyM = 35f, confirmSamples = 3), t) as PresenceEngine.Result.Accepted
            assertNull(r.transition)
        }
        assertEquals(Presence.INSIDE, e.presence)
        // A clear reading outside still punches OUT.
        var tr: PresenceEngine.Transition? = null
        repeat(3) {
            t += 15_000
            val r = e.process(at(170.0, 10f, t), office, AccuracyConfig(maxAccuracyM = 35f, confirmSamples = 3), t) as PresenceEngine.Result.Accepted
            tr = r.transition ?: tr
        }
        assertEquals(Presence.OUTSIDE, tr?.to)
    }

    @Test fun arrivalIsTimedAtTheGateEvenWhenIndoorReadingsComeLate() {
        // 10:24 a reading 100 m before the gate (outside), then nothing usable until 10:44 deep inside.
        val e = PresenceEngine(Presence.OUTSIDE)
        val kx = 111_195.0 * kotlin.math.cos(Math.toRadians(gate.lat))
        fun west(m: Double, t: Long) = LocationSample(gate.lat, gate.lng - m / kx, 8f, t)
        val t0 = 1_000_000L
        e.process(west(100.0, t0), office, cfg, t0)
        var tr: PresenceEngine.Transition? = null
        var t = t0 + 20 * 60_000L
        repeat(3) { i ->
            val r = e.process(at(0.0, 8f, t), office, cfg, t) as PresenceEngine.Result.Accepted
            tr = r.transition ?: tr
            t += 15_000
        }
        assertEquals(Presence.INSIDE, tr?.to)
        assertTrue(tr!!.timedByPath)
        // ≈ 10:24 + 100 m at walking pace (~71 s), not 10:44.
        assertTrue(tr!!.atMs - t0 in 60_000L..85_000L)
        assertEquals("Main Gate", tr!!.gate?.name)
    }

    @Test fun sustainedPositionConfirmsOutWhenNoReadingIsClear() {
        // Lunch nearby: readings ±30 m, centre ~20 m outside, every 90 s. Never "clear", but steady.
        val e = PresenceEngine(Presence.INSIDE)
        var tr: PresenceEngine.Transition? = null
        val t0 = 1_000_000L
        for (i in 0 until 6) {
            val t = t0 + i * 90_000L
            val r = e.process(at(120.0, 30f, t), office, AccuracyConfig(maxAccuracyM = 35f, confirmSamples = 3), t) as PresenceEngine.Result.Accepted
            tr = r.transition ?: tr
        }
        assertEquals(Presence.OUTSIDE, tr?.to)
        assertTrue(tr!!.bySustained)
        assertEquals(t0, tr!!.atMs)          // timed at the first reading outside
    }

    @Test fun sustainedPositionConfirmsInWithWeakIndoorReadings() {
        val e = PresenceEngine(Presence.OUTSIDE)
        var tr: PresenceEngine.Transition? = null
        val t0 = 5_000_000L
        for (i in 0 until 4) {
            val t = t0 + i * 90_000L
            val r = e.process(at(80.0, 30f, t), office, AccuracyConfig(maxAccuracyM = 35f, confirmSamples = 3), t) as PresenceEngine.Result.Accepted
            tr = r.transition ?: tr
        }
        assertEquals(Presence.INSIDE, tr?.to)
        assertEquals(t0, tr!!.atMs)
    }

    @Test fun coarseReadingsFarAwayPunchOutAtLastGoodReading() {
        // Last good reading inside at t=0, then GPS goes weak: ±318 m readings 3 km away (at home).
        val e = PresenceEngine(Presence.INSIDE)
        e.process(at(0.0, 10f, 0L), office, cfg, 0L)
        val t = 40 * 60_000L
        val r = e.process(at(3_000.0, 318f, t), office, cfg, t) as PresenceEngine.Result.Accepted
        val tr = r.transition
        assertEquals(Presence.OUTSIDE, tr?.to)
        assertTrue(tr!!.byCoarse)
        assertEquals(0L, tr.atMs)                       // timed at the last good reading inside
    }

    @Test fun coarseReadingsNearTheOfficeNeverPunch() {
        val e = PresenceEngine(Presence.INSIDE)
        var t = 0L
        repeat(6) {
            t += 60_000
            val r = e.process(at(300.0, 318f, t), office, cfg, t)
            assertNull((r as? PresenceEngine.Result.Accepted)?.transition)
        }
        assertEquals(Presence.INSIDE, e.presence)
        // And a coarse reading never punches IN.
        val o = PresenceEngine(Presence.OUTSIDE)
        assertTrue(o.process(at(0.0, 318f, t), office, cfg, t) is PresenceEngine.Result.Rejected)
    }

    @Test fun noOfficeConfiguredIsRejected() {
        assertTrue(PresenceEngine().process(at(0.0, 5f, 0), null, cfg, 0) is PresenceEngine.Result.Rejected)
    }

    @Test fun weightedMeanFavoursAccurateFix() {
        val m = GeoMath.weightedMean(listOf(
            LocationSample(10.0, 10.0, 2f, 0), LocationSample(10.001, 10.0, 20f, 0)
        ))!!
        assertTrue(m.lat < 10.00002)
        assertNull(GeoMath.weightedMean(emptyList()))
    }

    @Test fun coarseOutAfterALongSilenceIsNotBackdated() {
        // Last good reading inside at t=0, then nothing for 9 hours, then coarse readings 3 km away.
        val e = PresenceEngine(Presence.INSIDE)
        e.process(at(0.0, 10f, 0L), office, cfg, 0L)
        val t = 9 * 60 * 60_000L
        val tr = (e.process(at(3_000.0, 318f, t), office, cfg, t) as PresenceEngine.Result.Accepted).transition
        assertEquals(Presence.OUTSIDE, tr?.to)
        assertEquals(t, tr!!.atMs)                      // not 9 hours earlier
    }

    @Test fun oneGoodReadingFarOutsidePunchesOutAtOnce() {
        // The phone froze the app: last reading inside, then a single accurate fix 3 km away 40 minutes later.
        val e = PresenceEngine(Presence.INSIDE)
        e.process(at(0.0, 10f, 0L), office, cfg, 0L)
        val t = 40 * 60_000L
        val tr = (e.process(at(3_000.0, 10f, t), office, cfg, t) as PresenceEngine.Result.Accepted).transition
        assertEquals(Presence.OUTSIDE, tr?.to)
        assertEquals(Presence.OUTSIDE, e.presence)
        // Timed from the travel time to get that far (about 8 min at 22 km/h), not 40 minutes back and not "now".
        assertTrue(tr!!.atMs in (t - 520_000)..(t - 450_000))
    }

    @Test fun oneReadingJustOutsideStillNeedsConfirmation() {
        val e = PresenceEngine(Presence.INSIDE)
        e.process(at(0.0, 10f, 0L), office, cfg, 0L)
        val r = e.process(at(260.0, 8f, 10_000L), office, cfg, 10_000L) as PresenceEngine.Result.Accepted
        assertNull(r.transition)                      // 160 m beyond the edge: not "far", jitter can't be ruled out
        assertEquals(Presence.INSIDE, e.presence)
    }

    @Test fun aFarReadingThatIsAnImpossibleJumpIsStillRejected() {
        val e = PresenceEngine(Presence.INSIDE)
        e.process(at(0.0, 5f, 0L), office, cfg, 0L)
        // 5 km away one second later with good accuracy: a GPS glitch, not an exit.
        val r = e.process(at(5_000.0, 5f, 1_000L), office, cfg, 1_000L)
        assertTrue(r is PresenceEngine.Result.Rejected)
        assertEquals(Presence.INSIDE, e.presence)
    }

    @Test fun exitIsTimedAtTheGateItselfNotWhereGpsErrorStillTouchesIt() {
        // Gate on the boundary (north), radius 20 m, readings with ±25 m error walking away at ~1.2 m/s.
        val g = Gate("n", "North Gate", office.lat + 100.0 / 111_195.0, office.lng, 20.0)
        val o = OfficeConfig("HQ", office.lat, office.lng, 100.0, listOf(g))
        fun north(m: Double, t: Long) = LocationSample(g.lat + m / 111_195.0, g.lng, 25f, t)
        val e = PresenceEngine(Presence.INSIDE)
        var tr: PresenceEngine.Transition? = null
        listOf(0.0 to 0L, 12.0 to 10_000L, 24.0 to 20_000L, 36.0 to 30_000L, 48.0 to 40_000L, 60.0 to 50_000L).forEach { (m, t) ->
            (e.process(north(m, t), o, cfg.copy(maxAccuracyM = 30f), t) as? PresenceEngine.Result.Accepted)?.transition?.let { tr = it }
        }
        assertEquals(Presence.OUTSIDE, tr?.to)
        // Last reading whose centre was inside the gate's own 20 m radius: 12 m at 10 s (not 36 m at 30 s, which only
        // "touched" the gate through the ±25 m error circle).
        assertEquals(10_000L, tr!!.atMs)
    }

    @Test fun driftJustOutsideTheGateForSecondsDoesNotPunchOut() {
        // Gate on the boundary. GPS says ±6 m but really wanders: readings 8-20 m "outside" for ~10 s, then back inside.
        val g = Gate("n", "Main Gate", office.lat + 100.0 / 111_195.0, office.lng, 20.0)
        val o = OfficeConfig("HQ", office.lat, office.lng, 100.0, listOf(g))
        fun north(m: Double, t: Long) = LocationSample(g.lat + m / 111_195.0, g.lng, 6f, t)
        val e = PresenceEngine(Presence.INSIDE)
        val punches = mutableListOf<Presence>()
        listOf(-10.0 to 0L, 8.0 to 5_000L, 14.0 to 10_000L, 20.0 to 15_000L, -5.0 to 20_000L, -12.0 to 25_000L, -30.0 to 30_000L).forEach { (m, t) ->
            (e.process(north(m, t), o, cfg, t) as? PresenceEngine.Result.Accepted)?.transition?.let { punches += it.to }
        }
        assertEquals(emptyList<Presence>(), punches)
        assertEquals(Presence.INSIDE, e.presence)
    }

    @Test fun aRealExitStillPunchesOut() {
        val g = Gate("n", "Main Gate", office.lat + 100.0 / 111_195.0, office.lng, 20.0)
        val o = OfficeConfig("HQ", office.lat, office.lng, 100.0, listOf(g))
        fun north(m: Double, t: Long) = LocationSample(g.lat + m / 111_195.0, g.lng, 6f, t)
        val e = PresenceEngine(Presence.INSIDE)
        val punches = mutableListOf<Presence>()
        // walking away from the gate at ~1.4 m/s, a reading every 5 s
        (0..8).forEach { i ->
            val t = i * 5_000L
            (e.process(north(i * 7.0, t), o, cfg, t) as? PresenceEngine.Result.Accepted)?.transition?.let { punches += it.to }
        }
        assertEquals(listOf(Presence.OUTSIDE), punches)
    }

    @Test fun resetForgetsAHalfCountedWeakReading() {
        val e = PresenceEngine(Presence.INSIDE)
        // 13:00: one weak reading ~600 m out (circle 400 m clear of the boundary): counted, not yet an OUT.
        val r1 = e.process(at(1_000.0, 500f, 0L), office, cfg, 0L) as PresenceEngine.Result.Accepted
        assertNull(r1.transition)
        // A manual punch resets the engine (still inside).
        e.reset(Presence.INSIDE)
        // 18:00: another weak reading. It is only the first one now, so no OUT, and certainly none dated 13:00.
        val t = 5 * 3_600_000L
        val r2 = e.process(at(1_000.0, 500f, t), office, cfg, t) as PresenceEngine.Result.Accepted
        assertNull(r2.transition)
        assertEquals(Presence.INSIDE, e.presence)
        // A minute later the second weak reading confirms the OUT, timed at 18:00.
        val r3 = e.process(at(1_000.0, 500f, t + 61_000L), office, cfg, t + 61_000L) as PresenceEngine.Result.Accepted
        assertEquals(t, r3.transition!!.atMs)
    }
}
