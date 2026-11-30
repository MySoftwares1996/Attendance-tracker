package com.attendance.tracker.core

import com.attendance.tracker.core.DayTimeline.Ev
import com.attendance.tracker.core.DayTimeline.Event
import com.attendance.tracker.core.DayTimeline.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DayTimelineTest {
    private val h = 3_600_000L
    private val m = 60_000L

    @Test fun fullDay() {
        val ev = listOf(
            Event(10 * h, Ev.IN),
            Event(13 * h, Ev.OUT), Event(13 * h, Ev.LUNCH_START), Event(13 * h + 45 * m, Ev.LUNCH_END), Event(13 * h + 45 * m, Ev.IN),
            Event(15 * h, Ev.OUT), Event(15 * h, Ev.DUTY_START), Event(16 * h, Ev.DUTY_END), Event(16 * h, Ev.IN),
            Event(19 * h, Ev.OUT),
        )
        val segs = DayTimeline.segments(ev, 19 * h + 30 * m)
        assertEquals(listOf(Kind.OFFICE, Kind.LUNCH, Kind.OFFICE, Kind.DUTY, Kind.OFFICE, Kind.OUTSIDE), segs.map { it.kind })
        val t = DayTimeline.totals(segs)
        assertEquals((3 * 60 + 75 + 180) * 60L, t[Kind.OFFICE])
        assertEquals(45 * 60L, t[Kind.LUNCH])
        assertEquals(60 * 60L, t[Kind.DUTY])
        assertEquals(30 * 60L, t[Kind.OUTSIDE])
    }

    @Test fun liveDayGrowsToNow() {
        val segs = DayTimeline.segments(listOf(Event(9 * h, Ev.IN)), 11 * h)
        assertEquals(1, segs.size); assertEquals(2 * 3600L, segs[0].seconds)
    }

    @Test fun nothingBeforeFirstIn() {
        assertTrue(DayTimeline.segments(listOf(Event(8 * h, Ev.OUT)), 9 * h).isEmpty())
    }

    @Test fun outingBetweenPunchesCountsAsBreak() {
        val m = 60_000L
        // IN 10:25, OUT 14:14, IN 15:24, OUT 21:01 (minutes from midnight)
        val ev = listOf(
            DayTimeline.Event(625 * m, DayTimeline.Ev.IN), DayTimeline.Event(854 * m, DayTimeline.Ev.OUT),
            DayTimeline.Event(924 * m, DayTimeline.Ev.IN), DayTimeline.Event(1261 * m, DayTimeline.Ev.OUT),
        )
        val segs = DayTimeline.segments(ev, 1320 * m)   // looking at 22:00
        // 70 min outing counts; the hour after 21:01 does not.
        org.junit.Assert.assertEquals(70 * 60L, DayTimeline.breakSec(ev, segs))
        val office = DayTimeline.totals(segs)[DayTimeline.Kind.OFFICE]!!
        org.junit.Assert.assertEquals((229 + 337) * 60L, office)                  // 9h 26m
        // Lunch rule: 60 min allowance, 70 min break taken → nothing more off → net 9h 26m.
        org.junit.Assert.assertEquals(566 * 60L, WorkedTime.netSec(office, 0, DayTimeline.breakSec(ev, segs), 3600))
    }

    @Test fun outAndInAtTheSameMomentJoinIntoOneStay() {
        val ev = listOf(Event(9 * h, Ev.IN), Event(12 * h, Ev.IN), Event(12 * h, Ev.OUT), Event(15 * h, Ev.OUT))
        val segs = DayTimeline.segments(ev, 15 * h)
        assertEquals(listOf(Kind.OFFICE), segs.map { it.kind })
        assertEquals(6 * 3600L, segs.single().seconds)
    }
}
