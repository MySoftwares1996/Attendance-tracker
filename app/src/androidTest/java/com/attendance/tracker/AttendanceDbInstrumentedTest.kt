package com.attendance.tracker

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.attendance.tracker.data.AttendanceDb
import com.attendance.tracker.data.EventType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** On-device checks of the real SQLite layer. Run with `./gradlew connectedDebugAndroidTest` on a phone or emulator. */
@RunWith(AndroidJUnit4::class)
class AttendanceDbInstrumentedTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun insertedEventsComeBackInTimeOrder() {
        val db = AttendanceDb(ctx)
        val base = 4_000_000_000_000L
        db.insertEvent(base + 2000, EventType.STATUS, "b")
        db.insertEvent(base + 1000, EventType.STATUS, "a")
        val got = db.events(base, base + 10_000).map { it.detail }
        assertEquals(listOf("a", "b"), got)
    }

    @Test
    fun deletedEventIsGone() {
        val db = AttendanceDb(ctx)
        val base = 4_100_000_000_000L
        db.insertEvent(base + 1, EventType.STATUS, "x")
        val id = db.events(base, base + 10).single().id
        db.deleteEvent(id)
        assertEquals(0, db.events(base, base + 10).size)
    }
}
