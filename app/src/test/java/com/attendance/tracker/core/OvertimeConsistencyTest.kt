package com.attendance.tracker.core

import com.attendance.tracker.core.DayTimeline.Ev
import com.attendance.tracker.core.DayTimeline.Event
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A real day worked through the same functions the app uses (shown on screen as: IN 10:25 AM,
 * OUT 9:01 PM, extra lunch +10m, logout 8:05 PM, net 9h25m of 8h30m, +55m overtime).
 * The break is reconstructed as a 70m30s outing around 1:30 PM.
 */
class OvertimeConsistencyTest {
    private val day = LocalDate.of(2026, 11, 30)
    private fun ms(h: Int, m: Int, s: Int = 0) = (h * 3600L + m * 60 + s) * 1000

    private val events = listOf(
        Event(ms(10, 25), Ev.IN),
        Event(ms(13, 30), Ev.OUT), Event(ms(14, 40, 30), Ev.IN),
        Event(ms(21, 1), Ev.OUT),
    )
    private val target = 8 * 3600L + 30 * 60
    private val allowance = 3600L

    @Test fun netOvertimeAndLogoutAgree() {
        val segs = DayTimeline.segments(events, ms(21, 1))
        val office = DayTimeline.totals(segs)[DayTimeline.Kind.OFFICE] ?: 0L
        val breakSec = DayTimeline.breakSec(events, segs)
        assertEquals(9 * 3600L + 25 * 60 + 30, office)                 // 3h05m + 6h20m30s in the office
        assertEquals(70 * 60L + 30, breakSec)                           // the outing counts as the break

        val net = WorkedTime.netSec(office, 0, breakSec, allowance)
        assertEquals(office, net)                                       // lunch > allowance: nothing extra comes off
        assertEquals(55 * 60L + 30, WorkedTime.overtimeSec(net, target))

        // Logout moves later by the extra break, and overtime is what is left after that.
        val plan = DayPlanner.plan(day.atTime(21, 1), WorkSchedule(netMinutes = 510, maxLunchMinutes = 60),
            { day.atTime(10, 25) }, { breakSec })
        assertEquals(day.atTime(20, 5, 30), plan.expectedEnd)
        assertEquals(10 * 60L + 30, plan.extraLunchSec)
    }

    @Test fun timeAfterStandardLogoutIsNetOvertimePlusExtraBreak() {
        // 9:01 PM - 7:55 PM = 1h06m. The app reports 55m30s because the 10m30s of extra break is made up first.
        val afterStandardLogout = ms(21, 1) - ms(19, 55)
        assertEquals(66 * 60_000L, afterStandardLogout)
        assertEquals(afterStandardLogout / 1000, 55 * 60L + 30 + 10 * 60L + 30)
    }

    @Test fun overtimeIsNeverNegative() {
        assertEquals(0L, WorkedTime.overtimeSec(7 * 3600L, target))
    }
}
