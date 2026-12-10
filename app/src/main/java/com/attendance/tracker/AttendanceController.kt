package com.attendance.tracker

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.attendance.tracker.core.DayMark
import com.attendance.tracker.core.DayPlan
import com.attendance.tracker.core.DayPlanner
import com.attendance.tracker.core.LocationSample
import com.attendance.tracker.core.LunchState
import com.attendance.tracker.core.Presence
import com.attendance.tracker.core.PresenceEngine
import com.attendance.tracker.core.StatusResolver
import com.attendance.tracker.core.WorkStatus
import com.attendance.tracker.data.AttendanceDb
import com.attendance.tracker.data.EventType
import com.attendance.tracker.data.SettingsRepository
import com.attendance.tracker.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

data class DaySummary(
    val firstInMs: Long? = null,
    val lastOutMs: Long? = null,
    val secondsByStatus: Map<String, Long> = emptyMap(),
    /** Every IN / OUT punch of the day, in order. */
    val punches: List<com.attendance.tracker.data.AttendanceEvent> = emptyList(),
    /** Punches + lunch + duty events (for the live timeline). */
    val timeline: List<com.attendance.tracker.data.AttendanceEvent> = emptyList(),
)

data class LiveState(
    val status: WorkStatus = WorkStatus.UNKNOWN,
    val presence: Presence = Presence.UNKNOWN,
    val trackingOn: Boolean = false,
    val lastFix: LocationSample? = null,
    val lastAcceptedMs: Long? = null,
    val distanceM: Double? = null,
    /** Metres from the office boundary: negative inside, positive outside. */
    val edgeDistanceM: Double? = null,
    val lastReject: String? = null,
    val nearGate: String? = null,
    val lastGateUsed: String? = null,
    val lunch: LunchState = LunchState(),
    val today: DaySummary = DaySummary(),
    val plan: DayPlan? = null,
    /** An afternoon OUT → IN waiting for "Was this lunch?" (outMs to inMs). */
    val pendingLunch: Pair<Long, Long>? = null,
    /** On duty since (ms) with reason, or null. */
    val duty: Pair<Long, String>? = null,
    /** Left during work hours, waiting for "Official work?" (OUT time). */
    val pendingDutyOut: Long? = null,
)

/**
 * Central place that combines location → presence → work status, writes the
 * attendance log and accumulates daily durations. Used by both the tracking
 * service and the UI.
 */
@SuppressLint("StaticFieldLeak")
object AttendanceController {
    internal lateinit var app: Context
    lateinit var settings: SettingsRepository; private set
    lateinit var db: AttendanceDb; private set

    private val engine = PresenceEngine()
    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state

    private var lastTickMs = 0L
    private var lastStatus: WorkStatus? = null

    fun init(context: Context) {
        app = context.applicationContext
        settings = SettingsRepository(app)
        db = AttendanceDb(app)
        com.attendance.tracker.ui.ThemeMode.mode = settings.themeMode
        runCatching { settings.pruneOnceFlags() }
        engine.reset(settings.presence)
        _state.value = LiveState(presence = engine.presence, lunch = settings.lunch)
        refresh()
    }

    /**
     * Deletes attendance records: everything, or only what is before today.
     * Setup (office, gates, hours) is kept and tracking carries on.
     */
    /** Deletes records from [from] to [to] (both included). A copy is saved on the phone first (outside the lock). */
    fun clearRange(from: LocalDate, to: LocalDate) {
        if (to.isBefore(from)) return
        com.attendance.tracker.backup.BackupManager.saveLocal(app, "before-reset")
        clearRangeLocked(from, to)
    }

    @Synchronized
    private fun clearRangeLocked(from: LocalDate, to: LocalDate) {
        val end = to.plusDays(1)
        db.clearRange(from.atStartOfDay(zone()).toInstant().toEpochMilli(), end.atStartOfDay(zone()).toInstant().toEpochMilli(),
            from.toString(), end.toString())
        settings.permissions = settings.permissions.filterKeys { it < from.toString() || it >= end.toString() }
        if (!LocalDate.now().isBefore(from) && !LocalDate.now().isAfter(to)) {
            settings.lunch = LunchState(); settings.dutyStartMs = 0L
            settings.pendingDutyOutMs = 0L; settings.pendingLunchOut = 0L; settings.pendingLunchIn = 0L
        }
        refresh()
    }

    fun clearRecords(keepToday: Boolean) {
        // Always keep an on-phone copy first, so a reset can be undone from Backup → On-phone copies.
        // The file copy is made before taking the lock so punches aren't held up while it is written.
        com.attendance.tracker.backup.BackupManager.saveLocal(app, "before-reset")
        clearRecordsLocked(keepToday)
    }

    @Synchronized
    private fun clearRecordsLocked(keepToday: Boolean) {
        val today = LocalDate.now()
        if (keepToday) {
            db.clearRecords(today.atStartOfDay(zone()).toInstant().toEpochMilli(), today.toString())
            settings.permissions = settings.permissions.filterKeys { it >= today.toString() }
        } else {
            db.clearRecords(null, null)
            settings.permissions = emptyMap()
            settings.lunch = LunchState()
            settings.dutyStartMs = 0L
            settings.pendingDutyOutMs = 0L
            settings.pendingLunchOut = 0L; settings.pendingLunchIn = 0L
            settings.lastHeartbeatMs = 0L
            settings.clearOnceFlags()
            app.getSharedPreferences("trust", Context.MODE_PRIVATE).edit().clear().apply()
            // Start fresh: the next GPS reading decides inside/outside again.
            engine.reset(Presence.UNKNOWN)
            settings.presence = Presence.UNKNOWN
            (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancelAll()
        }
        lastStatus = null
        lastTickMs = 0L
        _state.value = LiveState(presence = engine.presence, lunch = settings.lunch, trackingOn = settings.trackingEnabled)
        refresh()
    }

    /** Deletes all records AND the whole setup; the app starts from the setup wizard again. */
    fun resetEverything() {
        runCatching { com.attendance.tracker.service.TrackingService.stop(app) }
        runCatching { com.attendance.tracker.service.GeofenceManager.unregister(app) }
        clearRecords(keepToday = false)
        synchronized(this) {
            settings.wipe()
            engine.reset(Presence.UNKNOWN)
            lastStatus = null
            _state.value = LiveState(presence = Presence.UNKNOWN)
            refresh()
        }
    }

    /** After a restore: re-read settings and state from storage. */
    @Synchronized
    fun reload() {
        settings.reload()
        engine.reset(settings.presence)
        lastStatus = null
        _state.value = LiveState(presence = engine.presence, lunch = settings.lunch)
        runCatching { com.attendance.tracker.service.GeofenceManager.register(app) }
        refresh()
    }

    internal fun zone(): ZoneId = ZoneId.systemDefault()
    private fun dayKey(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone()).toLocalDate().toString()

    private var lastSampleMs = 0L

    @Synchronized
    fun onLocation(sample: LocationSample, nowMs: Long = System.currentTimeMillis()) {
        // The same fix can arrive by more than one path (live callback, system delivery, geofence): use it once, in order.
        if (sample.timeMs in 1..lastSampleMs) return
        if (sample.timeMs > 0) lastSampleMs = sample.timeMs
        val s = settings.settings.value
        trackHome(sample)
        val res = engine.process(sample, s.office, s.accuracy, nowMs)
        var st = _state.value.copy(lastFix = sample)
        when (res) {
            is PresenceEngine.Result.Rejected -> {
                st = st.copy(lastReject = res.reason)
                if (sample.isMock) {
                    com.attendance.tracker.security.TrustChecks.recordMock(app, nowMs)
                    if (settings.firstTime("mock_${nowMs / 3_600_000}")) {
                        notify(4301, "Fake-GPS app detected", "Location readings are ignored until it is turned off. Punches today are marked Not verified.")
                    }
                }
            }
            is PresenceEngine.Result.Accepted -> {
                trail.addLast(sample); while (trail.size > 90) trail.removeFirst()
                trackDutyDistance(sample)
                checkSites(sample, nowMs)
                st = st.copy(
                    lastReject = null, lastAcceptedMs = sample.timeMs,
                    distanceM = res.distanceM, edgeDistanceM = res.edgeDistanceM, nearGate = res.nearGate?.name,
                    presence = engine.presence,
                )
                res.transition?.let { t ->
                    settings.presence = t.to
                    val gateTxt = t.gate?.let { when {
                        t.timedByGate -> " via ${it.name} (gate time)"
                        t.gateFromPath && t.timedByPath -> " via ${it.name} (gate & time from your path)"
                        t.gateFromPath -> " via ${it.name} (from your path)"
                        else -> " via ${it.name}"
                    } } ?: ""
                    val lateSec = (nowMs - t.atMs) / 1000
                    val noticedTxt = if (lateSec >= 20) " \u00b7 noticed ${clock(nowMs).replace(" ", "\u00a0")} (+${if (lateSec >= 120) "${lateSec / 60} min" else "$lateSec s"})" else ""
                    val gapTxt = noticedTxt + if (t.byCoarse) " \u00b7 GPS was weak: time of your last good reading in the office"
                    else if (t.bySustained) " \u00b7 confirmed by your position over several minutes"
                    else if (t.timedByPath && t.gate == null) " \u00b7 time estimated from your path"
                    else if (t.timedByPath) ""
                    else if (t.gapBeforeSec >= GAP_NOTE_SEC)
                        " · detected after ${t.gapBeforeSec / 60} min without location, time approximate" else ""
                    when (t.to) {
                        Presence.INSIDE -> {
                            val first = if (t.from == Presence.UNKNOWN) " (already inside when tracking started)" else ""
                            if (t.from == Presence.OUTSIDE && cancelFalseOut(t.atMs, s.office)) {
                                // The OUT just before was GPS drift (you never really left): it is removed, and no IN is added.
                            } else {
                                db.insertEvent(t.atMs, EventType.CHECK_IN, "Entered ${s.office?.name}$gateTxt$first$gapTxt${trustStamp()}",
                                    sample.lat, sample.lng, sample.accuracyM)
                                punchAlert(true, t.atMs, t.gate?.name, t.gapBeforeSec >= GAP_NOTE_SEC)
                                askArrivalIfOdd(t.atMs, "Entered ${s.office?.name}$gateTxt$first$gapTxt", sample.accuracyM)
                                cancelEarlyLeave() // came back in: no need to warn any more
                                if (t.from == Presence.OUTSIDE) onReturnInside(t.atMs)
                            }
                        }
                        Presence.OUTSIDE -> if (t.from == Presence.INSIDE) {
                            db.insertEvent(t.atMs, EventType.CHECK_OUT, "Left ${s.office?.name}$gateTxt$gapTxt${trustStamp()}",
                                sample.lat, sample.lng, sample.accuracyM)
                            punchAlert(false, t.atMs, t.gate?.name, t.gapBeforeSec >= GAP_NOTE_SEC)
                            maybeEarlyLeaveAlarm(t.atMs)
                        }
                        Presence.UNKNOWN -> Unit
                    }
                    st = st.copy(lastGateUsed = t.gate?.name ?: st.lastGateUsed)
                    saveTrail(t.atMs, if (t.to == Presence.INSIDE) "IN" else "OUT", t.gate?.name)
                }
            }
        }
        _state.value = st
        refresh(nowMs)
    }

    /**
     * You "left" and were back a few minutes later without ever getting beyond GPS-error distance from the boundary:
     * that OUT was drift near the gate, not a real exit. Removes it (the day keeps one unbroken stay) and says so in the log.
     * Returns true when it removed one. Only automatic OUTs are touched, never manual or edited ones.
     */
    private fun cancelFalseOut(inMs: Long, office: com.attendance.tracker.core.OfficeConfig?): Boolean {
        if (office == null) return false
        val day = LocalDateTime.ofInstant(Instant.ofEpochMilli(inMs), zone()).toLocalDate()
        val punches = db.events(day.atStartOfDay(zone()).toInstant().toEpochMilli(), inMs + 1)
            .filter { it.type == EventType.CHECK_IN || it.type == EventType.CHECK_OUT }
        val out = punches.lastOrNull()?.takeIf { it.type == EventType.CHECK_OUT } ?: return false
        if (out.detail.startsWith(MANUAL_PREFIX) || out.detail.contains("Edited from")) return false
        val gapMs = inMs - out.timeMs
        if (gapMs < 0 || gapMs > com.attendance.tracker.core.Rules.GLITCH_MAX_GAP_MS) return false
        val between = trail.filter { it.timeMs in (out.timeMs - 30_000L)..inMs }
        if (between.isEmpty()) return false          // no readings to judge by: keep the punch
        val farthest = between.maxOf { office.edgeDistanceM(it.lat, it.lng) }
        if (farthest > com.attendance.tracker.core.Rules.GLITCH_MAX_BEYOND_M) return false
        db.deleteEvent(out.id)
        db.insertEvent(inMs, EventType.TRACKING, "Removed a false OUT at ${clock(out.timeMs)} \u2014 GPS drifted outside the boundary " +
            "(at most ${farthest.coerceAtLeast(0.0).toInt()} m) and you were back by ${clock(inMs)}")
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(3102)
        cancelEarlyLeave()
        dismissPendingDutySilently()
        return true
    }

    // ───────────── on-duty distance (travel claims) ─────────────
    internal var dutyLast: LocationSample? = null

    /** Adds the distance between good fixes while on duty (ignores jitter under 25 m). */
    private fun trackDutyDistance(s: LocationSample) {
        if (settings.dutyStartMs <= 0 || s.accuracyM > com.attendance.tracker.core.Rules.DUTY_DISTANCE_MAX_ACCURACY_M) return
        val prev = dutyLast
        if (prev == null) { dutyLast = s; return }
        val d = com.attendance.tracker.core.GeoMath.distanceM(prev.lat, prev.lng, s.lat, s.lng)
        if (d >= com.attendance.tracker.core.Rules.DUTY_JITTER_M) { settings.dutyMeters = settings.dutyMeters + d.toFloat(); dutyLast = s }
    }

    // ───────────── extra work locations (client sites) ─────────────
    private var siteHits = 0
    private var siteAway = 0

    /**
     * At a saved client site / second office (outside the main office): starts On duty automatically
     * so the time counts as work; leaving the site ends it.
     */
    private fun checkSites(s: LocationSample, nowMs: Long) {
        val sites = settings.workSites
        if (sites.isEmpty() || engine.presence == Presence.INSIDE || s.accuracyM > com.attendance.tracker.core.Rules.SITE_MAX_ACCURACY_M) return
        val at = sites.firstOrNull { com.attendance.tracker.core.GeoMath.distanceM(s.lat, s.lng, it.lat, it.lng) + s.accuracyM <= it.radiusM }
        val onSiteDuty = settings.dutyStartMs > 0 && settings.dutyReason.startsWith("At ")
        if (at != null) {
            siteAway = 0
            if (settings.dutyStartMs <= 0 && ++siteHits >= com.attendance.tracker.core.Rules.SITE_CONFIRM_READINGS) {
                startDuty("At ${at.name}", s.timeMs); siteHits = 0
                notify(4103, "At ${at.name} \u00b7 on duty", "Time here counts as work until you leave.")
            }
        } else {
            siteHits = 0
            if (onSiteDuty && ++siteAway >= com.attendance.tracker.core.Rules.SITE_CONFIRM_READINGS) { endDuty(s.timeMs, auto = true); siteAway = 0 }
        }
    }

    // ───────────── gate-crossing trail (GPS points around each punch) ─────────────

    internal val trail = ArrayDeque<LocationSample>()

    data class TrailPoint(val lat: Double, val lng: Double, val acc: Float, val timeMs: Long)
    data class Trail(val punchMs: Long, val kind: String, val gate: String?, val points: List<TrailPoint>)

    // ───────────── regularisation list ─────────────

    data class RegItem(val date: LocalDate, val issue: String, val detail: String)

    // ───────────── long weekends ─────────────

    data class LongWeekend(val leaveDays: List<LocalDate>, val from: LocalDate, val to: LocalDate, val holiday: String?) {
        val totalDays: Int get() = (java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1).toInt()
    }

    // ───────────── permission history ─────────────

    // ───────────── rest days (tracking sleeps) ─────────────

    // ───────────── weekly report ─────────────

    /** Called periodically by the tracking service; accumulates time per status. */
    @Synchronized
    fun tick(nowMs: Long = System.currentTimeMillis()) {
        val prev = lastStatus
        if (lastTickMs > 0 && prev != null) {
            // Cap the gap so a killed/frozen service doesn't invent hours of time.
            val delta = ((nowMs - lastTickMs) / 1000).coerceIn(0, com.attendance.tracker.core.Rules.MAX_TICK_GAP_SEC)
            db.addDuration(dayKey(lastTickMs), prev.name, delta)
        }
        lastTickMs = nowMs
        com.attendance.tracker.security.TrustChecks.saveClockBaseline(app)
        refresh(nowMs)
    }

    /** Stop accounting (tracking stopped). */
    @Synchronized
    fun pauseAccounting() {
        tick()
        lastTickMs = 0L
        settings.lastHeartbeatMs = 0L
    }

    // ───────────── commute (home → office) ─────────────

    /** Notes when you leave home and get back, to measure travel time. */
    private fun trackHome(sample: LocationSample) {
        if (!settings.hasHome || sample.isMock || sample.accuracyM > com.attendance.tracker.core.Rules.HOME_MAX_ACCURACY_M) return
        val d = com.attendance.tracker.core.GeoMath.distanceM(sample.lat, sample.lng, settings.homeLat, settings.homeLng)
        val was = settings.atHome
        if (d <= com.attendance.tracker.core.Rules.HOME_ARRIVE_M) {
            if (was == false) db.insertEvent(sample.timeMs, EventType.REACHED_HOME, "Reached home")
            if (was != true) settings.atHome = true
            settings.lastAtHomeMs = sample.timeMs
        } else if (d > com.attendance.tracker.core.Rules.HOME_LEAVE_M) {
            // Left: timed at the last moment you were seen at home.
            if (was == true) db.insertEvent(settings.lastAtHomeMs.takeIf { it > 0 } ?: sample.timeMs, EventType.LEFT_HOME, "Left home")
            if (was != false) settings.atHome = false
        }
    }

    /** Today's (or [day]'s) morning commute in minutes and the departure time, if known. */
    fun commute(day: LocalDate): Pair<Long, Long>? {
        val from = day.atStartOfDay(zone()).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli()
        val ev = db.events(from - 6 * 3_600_000L, to)
        val firstIn = ev.firstOrNull { it.type == EventType.CHECK_IN && it.timeMs >= from }?.timeMs ?: return null
        val lefts = ev.filter { it.type == EventType.LEFT_HOME }.map { it.timeMs }
        val min = com.attendance.tracker.core.Insights.commuteMinutes(lefts, firstIn) ?: return null
        return min to lefts.filter { it < firstIn }.max()
    }

    /** True while the engine is confirming a possible punch (service polls faster). */
    val pendingChange: Boolean get() = engine.hasPendingChange

    /**
     * Called by the tracking service every tick. If the phone stopped the app during
     * the working day, the gap is written to the log so it is never silently lost.
     */
    @Synchronized
    fun recordHeartbeat(nowMs: Long, resumed: Boolean) {
        val prev = settings.lastHeartbeatMs
        // A pause is only a problem while tracking is meant to be active: not after the day is complete
        // (GPS rests on purpose then), and not on leave / holidays / weekly offs.
        val resting = _state.value.status == WorkStatus.DAY_COMPLETE || isRestDay(prev)
        // Out and far from the office (e.g. asleep at home overnight): a pause there can't miss a punch, so it isn't a problem to report.
        val farAway = _state.value.presence == Presence.OUTSIDE && (_state.value.edgeDistanceM ?: 0.0) > FAR_FROM_OFFICE_M
        if (prev > 0 && nowMs - prev > HEARTBEAT_GAP_MS && !resting && !farAway && (highAccuracyWanted(prev) || highAccuracyWanted(nowMs))) {
            val f = { ms: Long -> LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone()).let { "%02d:%02d".format(it.hour, it.minute) } }
            // You turned phone location off during the gap: that's not the app being stopped.
            val locationOff = db.events(prev, nowMs + 1).any { it.type == EventType.TRACKING && it.detail.startsWith("Tracking blocked") }
            val restarted = db.events(prev, nowMs + 1).firstOrNull { it.type == EventType.TRACKING &&
                (it.detail == "Phone restarted" || it.detail == "App updated") }?.detail
            db.insertEvent(nowMs, EventType.TRACKING,
                "No tracking from ${f(prev)} to ${f(nowMs)}" + when {
                    locationOff -> " — phone location was turned off"
                    restarted == "App updated" -> " — app was updated"
                    restarted == "Phone restarted" -> " — phone restarted"
                    resumed -> " — phone stopped the app; restarted automatically"
                    else -> " — phone was asleep"
                })
            // Were you in the office during the gap? Ask, so a missed IN/OUT is fixed the same day.
            val today = Instant.ofEpochMilli(nowMs).atZone(zone()).toLocalDate()
            val atOffice = db.events(today.atStartOfDay(zone()).toInstant().toEpochMilli(), nowMs).any { it.type == EventType.CHECK_IN }
            if (atOffice && com.attendance.tracker.core.PunchChecks.gapNeedsAsking((nowMs - prev) / 60_000, true, locationOff))
                notify(GAP_ASK_ID, "Phone wasn't tracking ${f(prev)}\u2013${f(nowMs)}",
                    "Were you in the office? If a punch was missed, add it from Today \u2192 Review.", private = true)
        }
        settings.lastHeartbeatMs = nowMs
    }

    private const val GAP_NOTE_SEC = 10 * 60L
    private const val FAR_FROM_OFFICE_M = 2_000.0
    /** A pause longer than this is logged (the deep-sleep guard wakes the app every ~5–9 min). */
    /** A lunch shorter than this (e.g. Lunch tapped twice by mistake) isn't treated as lunch taken. */
    private const val MIN_REAL_LUNCH_SEC = com.attendance.tracker.core.WorkedTime.MIN_REAL_BREAK_SEC

    private const val HEARTBEAT_GAP_MS = 15 * 60_000L

    /** First office entry on [date]. */
    private fun firstCheckIn(date: LocalDate): LocalDateTime? {
        val from = date.atStartOfDay(zone()).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli()
        return db.events(from, to).firstOrNull { it.type == EventType.CHECK_IN }
            ?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it.timeMs), zone()) }
    }

    /** Total lunch taken on [date] from the lunch log, plus a lunch still in progress. */
    private fun lunchTakenSec(date: LocalDate, nowMs: Long): Long {
        val from = date.atStartOfDay(zone()).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli()
        var total = 0L
        var open: Long? = null
        for (e in db.events(from, to)) {
            when (e.type) {
                EventType.LUNCH_START -> open = e.timeMs
                EventType.LUNCH_END -> { open?.let { total += (e.timeMs - it) / 1000 }; open = null }
                else -> Unit
            }
        }
        val active = settings.lunch
        if (active.active && active.startedAtMs in from until to) total += ((nowMs - active.startedAtMs) / 1000).coerceAtLeast(0)
        // Outings you came back from count as your lunch break too (e.g. OUT 2:14, IN 3:24 = 70 min).
        val ev = db.events(from, to)
        val tev = timelineEvents(ev)
        val withOutings = com.attendance.tracker.core.DayTimeline.breakSec(tev,
            com.attendance.tracker.core.DayTimeline.segments(tev, minOf(nowMs, to)))
        return maxOf(total, withOutings)
    }

    fun plan(nowMs: Long = System.currentTimeMillis()): DayPlan {
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone())
        val mark = db.dayMark(now.toLocalDate().toString())
        var sched = settings.settings.value.schedule
        if (mark == DayMark.HALF_DAY) sched = sched.copy(netMinutes = sched.netMinutes / 2, maxLunchMinutes = 0)
        // Permission: that much less to be in the office, so logout moves earlier.
        val perm = settings.permissionMin(now.toLocalDate().toString())
        if (perm > 0) sched = sched.copy(netMinutes = (sched.netMinutes - perm).coerceAtLeast(0))
        val p = DayPlanner.plan(now, sched, ::firstCheckIn) { lunchTakenSec(it, nowMs) }
        if (mark?.fullDayOff == true) return p.copy(workDay = false, dayOff = mark.label)
        // Public / company holiday (a day mark set by you always wins)
        if (mark == null) com.attendance.tracker.data.Holidays.name(now.toLocalDate())?.let { return p.copy(workDay = false, dayOff = "Holiday \u00b7 $it") }
        return p
    }

    fun dayMark(day: LocalDate): DayMark? = db.dayMark(day.toString())

    fun setDayMark(day: LocalDate, mark: DayMark?) {
        db.setDayMark(day.toString(), mark)
        refresh()
    }

    /**
     * Marks every working day from [from] to [to] that has no punches and no mark yet
     * (e.g. the days before you installed the app). Returns how many days were marked.
     */
    fun markEmptyDays(from: LocalDate, to: LocalDate, mark: DayMark): Int {
        if (to.isBefore(from)) return 0
        val sched = settings.settings.value.schedule
        val marks = db.dayMarks(from.toString(), to.toString())
        val punchDays = db.events(from.atStartOfDay(zone()).toInstant().toEpochMilli(), to.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli())
            .filter { it.type == EventType.CHECK_IN || it.type == EventType.CHECK_OUT }
            .map { Instant.ofEpochMilli(it.timeMs).atZone(zone()).toLocalDate() }.toSet()
        var n = 0
        var d = from
        while (!d.isAfter(to)) {
            if (d.dayOfWeek in sched.workDays && d !in punchDays && marks[d.toString()] == null &&
                com.attendance.tracker.data.Holidays.name(d) == null) {
                db.setDayMark(d.toString(), mark); n++
            }
            d = d.plusDays(1)
        }
        refresh()
        return n
    }

    // ───────────── leave ─────────────

    enum class LeaveType(val code: String, val label: String, val mark: DayMark) {
        CASUAL("CL", "Casual leave", DayMark.LEAVE),
        SICK("SL", "Sick leave", DayMark.SICK),
        EARNED("EL", "Earned leave", DayMark.LEAVE),
        UNPAID("LOP", "Loss of pay", DayMark.ABSENT),
        /** Earned by working on a weekly off or holiday. */
        COMP_OFF("CO", "Comp-off", DayMark.LEAVE),
    }

    data class LeaveDay(val date: LocalDate, val type: LeaveType, val half: Boolean, val reason: String, val pending: Boolean = false)

    // ───────────── permission ─────────────

    fun permissionMin(day: LocalDate): Int = settings.permissionMin(day.toString())

    /** Minutes still available this month for [day] (its own permission not counted as used). */
    fun permissionLeftMin(day: LocalDate): Int =
        (settings.permissionMonthMin - settings.permissionUsedInMonth(day.toString(), except = day.toString())).coerceAtLeast(0)

    fun setPermission(day: LocalDate, minutes: Int) {
        settings.permissions = settings.permissions.toMutableMap().apply {
            if (minutes > 0) put(day.toString(), minutes) else remove(day.toString())
        }
        refresh()
    }

    // ───────────── missed punches ─────────────

    /** Adds a punch the phone missed (battery dead, phone off). Clearly marked as manual. */
    @Synchronized
    fun addManualPunch(isIn: Boolean, timeMs: Long, reason: String): Long {
        val id = db.insertEvent(timeMs, if (isIn) EventType.CHECK_IN else EventType.CHECK_OUT, "$MANUAL_PREFIX${reason.trim()}")
        followLatestPunch(isIn, timeMs)
        refresh()
        return id
    }

    /** If the punch at [timeMs] is today's latest, detection follows it, so the next crossing is recorded automatically. */
    private fun followLatestPunch(isIn: Boolean, timeMs: Long) {
        val day = LocalDateTime.ofInstant(Instant.ofEpochMilli(timeMs), zone()).toLocalDate()
        val later = db.events(timeMs + 1, day.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli())
            .any { it.type == EventType.CHECK_IN || it.type == EventType.CHECK_OUT }
        if (day == LocalDate.now() && !later) {
            val p = if (isIn) Presence.INSIDE else Presence.OUTSIDE
            engine.reset(p); settings.presence = p
            _state.value = _state.value.copy(presence = p)
            runCatching { com.attendance.tracker.service.TrackingService.start(app, burst = true) }
        }
    }

    // ───────────── undo (the 5-second bar after an action) ─────────────

    /** Undo of [addManualPunch]: the punch goes away without a trace (it was a slip, not a correction). */
    @Synchronized
    fun undoManualPunch(id: Long, isIn: Boolean, timeMs: Long) {
        db.deleteEvent(id)
        followLatestPunch(!isIn, timeMs - 1)
        refresh()
    }

    /** Undo of [editPunch]: the punch gets back its original time and note. */
    @Synchronized
    fun undoEditPunch(original: com.attendance.tracker.data.AttendanceEvent) {
        db.updateEvent(original.id, original.timeMs, original.detail)
        refresh()
    }

    /** Undo of [removePunch]: the punch comes back exactly as it was, and the removal note is dropped. */
    @Synchronized
    fun restorePunch(e: com.attendance.tracker.data.AttendanceEvent) {
        db.events(e.timeMs, e.timeMs + 1).filter { it.type == EventType.TRACKING && it.detail.startsWith("Removed ") }
            .forEach { db.deleteEvent(it.id) }
        db.insertEvent(e.timeMs, e.type, e.detail, e.lat, e.lng, e.accuracyM)
        followLatestPunch(e.type == EventType.CHECK_IN, e.timeMs)
        refresh()
    }

    /** Undo of [startLunch] made at [atMs]. */
    @Synchronized
    fun undoStartLunch(atMs: Long) {
        val l = settings.lunch
        if (!l.active || l.startedAtMs != atMs) return
        db.events(atMs, atMs + 1).filter { it.type == EventType.LUNCH_START }.forEach { db.deleteEvent(it.id) }
        settings.lunch = LunchState()
        refresh()
    }

    /** Undo of [endLunch] made at [endMs]: lunch is running again from [startedAtMs]. */
    @Synchronized
    fun undoEndLunch(startedAtMs: Long, endMs: Long) {
        if (settings.lunch.active) return
        db.events(endMs, endMs + 1).filter { it.type == EventType.LUNCH_END || (it.type == EventType.STATUS && it.detail.startsWith("Extra lunch")) }
            .forEach { db.deleteEvent(it.id) }
        settings.lunch = LunchState(true, startedAtMs)
        refresh()
    }

    /**
     * Corrects the time of an IN / OUT. The original time and your reason stay in the record
     * ("Edited from 9:27 AM · reason"), so a correction is never hidden.
     */
    @Synchronized
    fun editPunch(e: com.attendance.tracker.data.AttendanceEvent, newMs: Long, reason: String) {
        if (e.type != EventType.CHECK_IN && e.type != EventType.CHECK_OUT) return
        val base = e.detail.substringBefore(" \u00b7 Edited from ")
        val note = "$base \u00b7 Edited from ${clock(e.timeMs)}" + (if (reason.isNotBlank()) " (${reason.trim()})" else "")
        db.updateEvent(e.id, newMs, note)
        refresh()
    }

    /**
     * Removes a wrong IN / OUT (e.g. a false OUT from weak indoor GPS). The removal and your reason
     * are written to the day's log. If it was today's latest punch, detection goes back to before it.
     */
    @Synchronized
    fun removePunch(e: com.attendance.tracker.data.AttendanceEvent, reason: String) {
        if (e.type != EventType.CHECK_IN && e.type != EventType.CHECK_OUT) return
        val isIn = e.type == EventType.CHECK_IN
        db.deleteEvent(e.id)
        db.insertEvent(e.timeMs, EventType.TRACKING,
            "Removed ${if (isIn) "IN" else "OUT"} at ${clock(e.timeMs)}" + if (reason.isNotBlank()) " (${reason.trim()})" else "")
        val day = LocalDateTime.ofInstant(Instant.ofEpochMilli(e.timeMs), zone()).toLocalDate()
        val laterPunch = db.events(e.timeMs + 1, day.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli())
            .any { it.type == EventType.CHECK_IN || it.type == EventType.CHECK_OUT }
        if (day == LocalDate.now() && !laterPunch) {
            val back = if (isIn) Presence.OUTSIDE else Presence.INSIDE
            engine.reset(back); settings.presence = back
            _state.value = _state.value.copy(presence = back)
        }
        refresh()
    }

    /** What an OUT punch's outing looks like: when you came back (if you did) and whether it is marked On duty. */
    data class Outing(val outMs: Long, val inMs: Long?, val onDuty: Boolean)

    fun outingFor(out: com.attendance.tracker.data.AttendanceEvent): Outing? {
        if (out.type != EventType.CHECK_OUT) return null
        val day = LocalDateTime.ofInstant(Instant.ofEpochMilli(out.timeMs), zone()).toLocalDate()
        val ev = db.events(out.timeMs, day.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli())
        val nextIn = ev.firstOrNull { it.type == EventType.CHECK_IN && it.timeMs > out.timeMs }?.timeMs
        val end = nextIn ?: Long.MAX_VALUE
        val duty = ev.any { (it.type == EventType.DUTY_START || it.type == EventType.DUTY_END) && it.timeMs in out.timeMs..end } ||
            (settings.dutyStartMs > 0 && settings.dutyStartMs in out.timeMs..end)
        return Outing(out.timeMs, nextIn, duty)
    }

    /** Counts this outing as official work: the time out counts as worked hours. (Outings are lunch by default.) */
    @Synchronized
    fun markOutingOnDuty(out: com.attendance.tracker.data.AttendanceEvent, reason: String): Boolean {
        val o = outingFor(out) ?: return false
        if (o.onDuty) return true
        val end = o.inMs
        // The lunch recorded for this outing would take priority over duty: remove it.
        db.events(out.timeMs, (end ?: out.timeMs) + 1).filter { (it.type == EventType.LUNCH_START || it.type == EventType.LUNCH_END) && it.timeMs in out.timeMs..(end ?: out.timeMs) }
            .forEach { db.deleteEvent(it.id) }
        if (end == null) {
            // Still out (today): on duty from the OUT until you come back.
            if (LocalDate.now() != LocalDateTime.ofInstant(Instant.ofEpochMilli(out.timeMs), zone()).toLocalDate()) return false
            settings.lunch = LunchState()
            startDuty(reason, out.timeMs)
            return true
        }
        db.insertEvent(out.timeMs, EventType.DUTY_START, "On duty \u00b7 $reason")
        db.insertEvent(end, EventType.DUTY_END, "Back from duty \u00b7 $reason \u00b7 ${(end - out.timeMs) / 60_000} min counted as work")
        refresh()
        return true
    }

    /** Back to the default: this outing is lunch / personal time again. */
    @Synchronized
    fun markOutingPersonal(out: com.attendance.tracker.data.AttendanceEvent) {
        val o = outingFor(out) ?: return
        val end = o.inMs ?: Long.MAX_VALUE
        db.events(out.timeMs, if (end == Long.MAX_VALUE) System.currentTimeMillis() + 1 else end + 1)
            .filter { (it.type == EventType.DUTY_START || it.type == EventType.DUTY_END) && it.timeMs in out.timeMs..end }
            .forEach { db.deleteEvent(it.id) }
        if (settings.dutyStartMs > 0 && settings.dutyStartMs in out.timeMs..end) {
            settings.dutyStartMs = 0L; settings.dutyMeters = 0f; dutyLast = null
        }
        refresh()
    }

    @Synchronized
    fun deleteManualPunch(e: com.attendance.tracker.data.AttendanceEvent) {
        if (e.detail.startsWith(MANUAL_PREFIX)) { db.deleteEvent(e.id); refresh() }
    }

    const val MANUAL_PREFIX = "Manual \u00b7 "

    // ───────────── automatic lunch ─────────────

    /** Called on every OUT → IN. Ends an open lunch, or asks whether the break was lunch. */
    private fun onReturnInside(inMs: Long) {
        val day = LocalDateTime.ofInstant(Instant.ofEpochMilli(inMs), zone()).toLocalDate()
        val from = day.atStartOfDay(zone()).toInstant().toEpochMilli()
        val events = db.events(from, inMs + 1)
        if (settings.dutyStartMs > 0) { endDuty(inMs, auto = true); return }
        dismissPendingDutySilently()
        val lastOut = events.lastOrNull { it.type == EventType.CHECK_OUT && it.timeMs < inMs } ?: return
        val l = settings.lunch
        if (l.active) {
            // Went out for lunch and came back: end it automatically at the moment you walked in.
            if (lastOut.timeMs >= l.startedAtMs) {
                db.insertEvent(inMs, EventType.LUNCH_END, "Lunch ended automatically when you came back")
                settings.lunch = LunchState()
                notify(4101, "Welcome back \u2014 lunch ended", "Lunch ended at ${clock(inMs)} when you came in.")
            }
            return
        }
        if (!settings.autoLunch) return
        val gapMin = (inMs - lastOut.timeMs) / 60_000
        val outAt = LocalDateTime.ofInstant(Instant.ofEpochMilli(lastOut.timeMs), zone())
        val outMin = outAt.hour * 60 + outAt.minute
        val allowance = settings.settings.value.schedule.maxLunchMinutes * 60L
        if (gapMin !in com.attendance.tracker.core.Rules.AUTO_LUNCH_MIN_GAP_MIN..com.attendance.tracker.core.Rules.AUTO_LUNCH_MAX_GAP_MIN ||
            outMin !in com.attendance.tracker.core.Rules.AUTO_LUNCH_OUT_FROM_MIN..com.attendance.tracker.core.Rules.AUTO_LUNCH_OUT_TO_MIN) return
        // lunch taken BEFORE this outing (the outing itself is already in the day's break time)
        if (lunchTakenSec(day, inMs) - gapMin * 60L >= allowance) return
        // Default: a midday outing like this is lunch. No question; it is recorded so the timeline says Lunch.
        // If it was official work, tap the OUT punch and mark it On duty.
        db.insertEvent(lastOut.timeMs, EventType.LUNCH_START, "Lunch (auto-detected)")
        db.insertEvent(inMs, EventType.LUNCH_END, "Lunch ended after $gapMin min (auto-detected)")
    }

    /** "Yes, lunch": record the break as lunch (extra minutes extend logout). */
    @Synchronized
    fun confirmPendingLunch() {
        val out = settings.pendingLunchOut; val inn = settings.pendingLunchIn
        if (out > 0 && inn > out) {
            db.insertEvent(out, EventType.LUNCH_START, "Lunch (auto-detected, confirmed)")
            db.insertEvent(inn, EventType.LUNCH_END, "Lunch ended after ${(inn - out) / 60_000} min (auto-detected)")
        }
        dismissPendingLunch()
    }

    /** "No, work": the time outside was work, so it counts as on duty instead of a break. */
    @Synchronized
    fun declinePendingLunch() {
        val out = settings.pendingLunchOut; val inn = settings.pendingLunchIn
        if (out > 0 && inn > out) {
            db.insertEvent(out, EventType.DUTY_START, "On duty \u00b7 Work outside (not lunch)")
            db.insertEvent(inn, EventType.DUTY_END, "Back from duty \u00b7 Work outside (not lunch) \u00b7 ${(inn - out) / 60_000} min counted as work")
        }
        dismissPendingLunch()
    }

    @Synchronized
    fun dismissPendingLunch() {
        settings.pendingLunchOut = 0L; settings.pendingLunchIn = 0L
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(LUNCH_ASK_ID)
        refresh()
    }

    // ───────────── reminders ─────────────

    private fun reminders(now: LocalDateTime, plan: DayPlan, status: WorkStatus, lunch: LunchState, nowMs: Long) {
        val day = plan.date.toString()
        val end = plan.expectedEnd
        if (end != null && status == WorkStatus.IN_OFFICE && settings.remindBeforeLogout) {
            val minsLeft = java.time.Duration.between(now, end).toMinutes()
            if (minsLeft in 0..15 && settings.firstTime("pre_$day")) {
                notify(4201, "$minsLeft min to your logout \u00b7 ${clock(end)}", "Get ready to wrap up.", snooze = true)
            }
        }
        if (status == WorkStatus.OVERTIME && settings.remindHoursDone && settings.firstTime("done_$day")) {
            val req = settings.settings.value.schedule.netMinutes
            notify(4202, "Your ${req / 60}h${if (req % 60 > 0) " ${req % 60}m" else ""} net hours are complete \u2014 you can leave \uD83C\uDF89",
                "Time in office from now counts as overtime.")
        }
        // Morning check: near the office but no IN recorded yet.
        val minOfDay = now.hour * 60 + now.minute
        if (plan.workDay && plan.dayOff == null && plan.start == null && minOfDay in settings.morningCheckFromMin until maxOf(com.attendance.tracker.core.Rules.MORNING_CHECK_TO_MIN, settings.morningCheckFromMin + 150)) {
            val st = _state.value
            val fresh = st.lastAcceptedMs?.let { nowMs - it < 10 * 60_000 } == true
            val near = fresh && (st.edgeDistanceM ?: 9999.0) < com.attendance.tracker.core.Rules.MORNING_CHECK_NEAR_M
            if (near && settings.morningCheckOn && settings.firstTime("morning_$day")) morningCheck(nowMs)
        }
        // Healthy-break nudge: 2 hours in the office since you came in or came back from lunch.
        if (status == WorkStatus.IN_OFFICE && settings.breakNudge && !lunch.active) {
            val since = _state.value.today.timeline.lastOrNull { it.type == EventType.CHECK_IN || it.type == EventType.LUNCH_END }?.timeMs
            if (since != null) {
                val blocks = (nowMs - since) / (com.attendance.tracker.core.Rules.BREAK_NUDGE_HOURS * 3_600_000L)
                if (blocks >= 1 && settings.firstTime("break_${since}_$blocks"))
                    notify(4208, "Time for a short break \u2615", "${blocks * 2} hours at work without a break. Stretch, walk, drink some water.", snooze = true)
            }
        }
        // Monthly summary on the 1st (from 9 AM) for last month.
        if (now.dayOfMonth == 1 && minOfDay >= com.attendance.tracker.core.Rules.MONTHLY_SUMMARY_FROM_MIN && settings.remindMonthly) {
            val last = java.time.YearMonth.from(now).minusMonths(1)
            if (settings.firstTime("monthly_$last")) runCatching { monthlySummary(last) }
        }
        // Pay check, a few days into the month: once the salary has probably arrived, ask for the credited amount.
        if (now.dayOfMonth in 3..10 && minOfDay >= com.attendance.tracker.core.Rules.MONTHLY_SUMMARY_FROM_MIN && settings.remindMonthly) {
            val prev = java.time.YearMonth.from(now).minusMonths(1)
            if (settings.creditedPay[prev.toString()] == null && settings.salaryRulesFor(prev).monthlyGross > 0 && settings.firstTime("paycheck_$prev")) {
                runCatching {
                    com.attendance.tracker.report.MonthReports.build(prev).payslip()?.let { p ->
                        notify(4209, "Salary for ${prev.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())} arrived?",
                            "Estimate \u20B9${"%,.0f".format(p.net)}. Open Salary and enter the amount credited to check the difference.", private = true)
                    }
                }
            }
        }
        // Missed-OUT safety net: yesterday ended with an IN and no OUT.
        if (minOfDay >= settings.missedOutCheckFromMin && settings.missedOutCheckOn && settings.firstTime("missedout_$day")) {
            missedOutYesterday(now.toLocalDate())?.let { (_, inMs) ->
                notify(4207, "No OUT recorded yesterday", "Last IN was ${clock(inMs)}. Open the app and add the time you left so the day counts correctly.")
            }
        }
        // Weekly report: Saturday evening (or Sunday if Saturday was missed).
        if ((now.dayOfWeek == java.time.DayOfWeek.SATURDAY && minOfDay >= settings.weeklyReportFromMin) || now.dayOfWeek == java.time.DayOfWeek.SUNDAY) {
            val wk = now.toLocalDate().with(java.time.DayOfWeek.MONDAY).toString()
            if (settings.remindWeekly && settings.firstTime("weekly_$wk")) runCatching { weeklyReport(now.toLocalDate()) }
        }
        // Lunch reminder: in the office, no lunch yet by 2 PM (the hour comes off at 4 PM anyway).
        if (status == WorkStatus.IN_OFFICE && settings.remindLunchOver && plan.lunchTakenSec == 0L && !lunch.active &&
            minOfDay in settings.noLunchReminderFromMin until settings.lunchDeductAtMin && settings.firstTime("lunchremind_$day")) {
            val at = settings.lunchDeductAtMin
            notify(4204, "No lunch yet \uD83C\uDF74",
                "Take your break \u2014 the ${settings.settings.value.schedule.maxLunchMinutes} min is deducted at ${"%d:%02d %s".format(if ((at / 60) % 12 == 0) 12 else (at / 60) % 12, at % 60, if (at < 720) "AM" else "PM")} even if you skip it.", snooze = true)
        }
        if (lunch.active && settings.remindLunchOver) {
            val over = plan.lunchTakenSec - settings.settings.value.schedule.maxLunchMinutes * 60L
            if (over >= com.attendance.tracker.core.Rules.LUNCH_OVER_ALERT_SEC && settings.firstTime("lunchover_$day")) {
                notify(4203, "Lunch is ${over / 60} min over", "Logout moves to ${end?.let { clock(it) } ?: "later"}.", snooze = true)
            }
        }
    }

    private fun morningCheck(nowMs: Long) {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val rec = PendingIntent.getBroadcast(app, 84, Intent(app, EarlyLeaveReceiver::class.java).setAction(EarlyLeaveReceiver.RECORD_IN),
            PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            nm.notify(MORNING_ID, NotificationCompat.Builder(app, AttendanceApp.CHANNEL_EARLY_LEAVE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("You're at the office but no IN is recorded")
                .setContentText("Tap \u201cI'm in\u201d to record it now, or add the real time as a missed punch.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .addAction(0, "I'm in \u00b7 record ${clock(nowMs)}", rec)
                .setContentIntent(PendingIntent.getActivity(app, 7, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true).build())
        }
    }

    /** "I'm in" from the morning check: a clearly labelled manual IN at the moment of the tap. */
    @Synchronized
    fun recordInNow() {
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(MORNING_ID)
        if (plan().start == null) addManualPunch(true, System.currentTimeMillis(), "Confirmed at morning check")
    }

    /** The phone froze tracking during work hours (battery saver / app killer). */
    fun notifyTrackingFrozen(gapMin: Long) {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val open = PendingIntent.getActivity(app, 85, Intent(app, MainActivity::class.java).putExtra("openSetupPage", "check"), PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            nm.notify(FROZEN_ID, NotificationCompat.Builder(app, AttendanceApp.CHANNEL_REMINDERS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Tracking was paused by the phone for $gapMin min")
                .setContentText("Battery saving stopped the app. Tap to fix it so punches aren't missed.")
                .setContentIntent(open).setAutoCancel(true).build())
        }
    }

    // ───────────── weekly balance / planner ─────────────

    /** Net minus target summed over this week's finished working days (Mon … yesterday). */
    fun weekBalanceSec(today: LocalDate = LocalDate.now()): Long {
        var sum = 0L
        var d = today.with(java.time.DayOfWeek.MONDAY)
        val sched = settings.settings.value.schedule
        while (d.isBefore(today)) {
            val ev = db.events(d.atStartOfDay(zone()).toInstant().toEpochMilli(), d.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli())
            val mark = db.dayMark(d.toString())
            if (d.dayOfWeek in sched.workDays && mark?.fullDayOff != true && mark != DayMark.PRESENT && mark != DayMark.ABSENT &&
                ev.any { it.type == EventType.CHECK_IN }) {
                sum += netWorkedSec(ev, ev.maxOf { it.timeMs }, d) - netTargetSec(d)
            }
            d = d.plusDays(1)
        }
        return sum
    }

    /** Net you'd have if you stay until [atMs] (only time inside the office keeps counting). */
    fun projectedNetAt(atMs: Long): Long {
        val nowMs = System.currentTimeMillis()
        val day = LocalDate.now()
        val st = _state.value
        val (office, duty, lunch) = if (st.today.punches.isEmpty()) Triple(0L, 0L, 0L) else presenceSec(st.today.timeline, nowMs)
        val inside = st.status == WorkStatus.IN_OFFICE || st.status == WorkStatus.OVERTIME
        val extra = if (inside) ((atMs - nowMs) / 1000).coerceAtLeast(0) else 0L
        val closing = LocalDateTime.ofInstant(Instant.ofEpochMilli(atMs), zone())
        val deduct = com.attendance.tracker.core.WorkedTime.deductLunchNow(lunch, false, closing.hour * 60 + closing.minute, settings.lunchDeductAtMin)
        val perm = permissionMin(day) * 60L
        return if (deduct) com.attendance.tracker.core.WorkedTime.netSec(office + extra, duty + perm, lunch, lunchAllowanceSec(day))
        else com.attendance.tracker.core.WorkedTime.liveNetSec(office + extra, duty + perm, lunch, lunchAllowanceSec(day), netTargetSec(day))
    }

    // ───────────── company report ─────────────

    data class ReportDiff(val date: LocalDate, val status: String, val companyMin: Int, val appMin: Int?, val mark: DayMark?)

    internal fun clock(ms: Long) = clock(LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone()))
    internal fun clock(t: LocalDateTime) = "%d:%02d %s".format(if (t.hour % 12 == 0) 12 else t.hour % 12, t.minute, if (t.hour < 12) "AM" else "PM")

    internal fun notify(id: Int, title: String, text: String, snooze: Boolean = false, private: Boolean = false) {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pi = PendingIntent.getActivity(app, 7, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(app, AttendanceApp.CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setGroup(AttendanceApp.GROUP_TODAY)
            .setContentIntent(pi).setAutoCancel(true)
        if (snooze) b.addAction(0, "Remind in 10 min", PendingIntent.getBroadcast(app, 1000 + id,
            Intent(app, AlertActionReceiver::class.java).setAction(AlertActionReceiver.SNOOZE)
                .putExtra(AlertActionReceiver.EXTRA_ID, id).putExtra(AlertActionReceiver.EXTRA_TITLE, title).putExtra(AlertActionReceiver.EXTRA_TEXT, text),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        if (private) b.setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(
            NotificationCompat.Builder(app, AttendanceApp.CHANNEL_REMINDERS).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Attendance update").setContentText("Unlock to see details").build())
        runCatching { nm.notify(id, b.build()); postGroupSummary(nm) }
    }

    private const val LUNCH_ASK_ID = 4100

    /** High-accuracy GPS from 5 AM on working days until overtime cut-off. */
    fun highAccuracyWanted(nowMs: Long = System.currentTimeMillis()): Boolean {
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone())
        val p = plan(nowMs)
        if (!p.workDay) return false
        // No arrival window: on working days use precise GPS from 5 AM (it adapts by distance anyway).
        val opens = p.date.atStartOfDay().plusMinutes(com.attendance.tracker.core.Rules.HIGH_ACCURACY_FROM_MIN.toLong())
        return now >= opens && now < p.cutoff
    }

    @Synchronized
    fun refresh(nowMs: Long = System.currentTimeMillis()) {
        val s = settings.settings.value
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone())
        var dayPlan = plan(nowMs)
        var lunch = settings.lunch
        // Auto-close a lunch that is still open once the working day is over.
        if (lunch.active && (!dayPlan.workDay || now >= dayPlan.cutoff)) {
            db.insertEvent(nowMs, EventType.LUNCH_END, "Lunch auto-ended (working day over)")
            lunch = LunchState(); settings.lunch = lunch
            dayPlan = plan(nowMs)
        }
        // Auto-close duty left open past the end of its working day (e.g. you went home from a client and
        // never tapped "End duty"): it counts as work until your logout time, not until the overtime cut-off.
        val dutyStart = settings.dutyStartMs
        if (dutyStart > 0) {
            val dp = plan(dutyStart)
            val endAt = com.attendance.tracker.core.DutyRules.autoEndMs(
                dutyStart, dp.expectedEnd?.atZone(zone())?.toInstant()?.toEpochMilli(),
                dp.cutoff.atZone(zone()).toInstant().toEpochMilli(), nowMs)
            if (endAt != null) {
                endDuty(endAt, auto = true, closedAtLogout = true)
                dayPlan = plan(nowMs)
            }
        }
        // A "left during work — official work?" question only makes sense while that working day is still running.
        val pendingOut = settings.pendingDutyOutMs
        if (pendingOut > 0) {
            val op = plan(pendingOut)
            if (com.attendance.tracker.core.DutyRules.pendingQuestionExpired(pendingOut,
                    op.expectedEnd?.atZone(zone())?.toInstant()?.toEpochMilli(),
                    op.cutoff.atZone(zone()).toInstant().toEpochMilli(), nowMs)) {
                dismissPendingDutySilently()
                cancelEarlyLeave()
            }
        }
        val status = StatusResolver.resolve(now, nowMs, dayPlan, s.schedule, engine.presence, lunch, onDuty = settings.dutyStartMs > 0)
        val old = lastStatus
        if (old != null && old != status) {
            db.insertEvent(nowMs, EventType.STATUS, "${old.label} → ${status.label}")
            if (status == WorkStatus.DAY_COMPLETE) alert(status, dayPlan)
            if (status == WorkStatus.DAY_COMPLETE && settings.autoSummary && settings.firstTime("eod_${dayPlan.date}")) {
                notifySummary(dayPlan.date)
            }
        }
        lastStatus = status
        reminders(now, dayPlan, status, lunch, nowMs)
        val pl = settings.pendingLunchOut.takeIf { it > 0 }?.let { it to settings.pendingLunchIn }
        _state.value = _state.value.copy(
            status = status, presence = engine.presence, lunch = lunch,
            trackingOn = settings.trackingEnabled, today = summary(now.toLocalDate()), plan = dayPlan,
            pendingLunch = pl,
            duty = settings.dutyStartMs.takeIf { it > 0 }?.let { it to settings.dutyReason },
            pendingDutyOut = settings.pendingDutyOutMs.takeIf { it > 0 },
        )
        runCatching { com.attendance.tracker.widget.AttendanceWidget.updateIfChanged(app) }
    }

    fun summary(day: LocalDate): DaySummary {
        val from = day.atStartOfDay(zone()).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli()
        val ev = db.events(from, to)
        return DaySummary(
            firstInMs = ev.firstOrNull { it.type == EventType.CHECK_IN }?.timeMs,
            lastOutMs = ev.lastOrNull { it.type == EventType.CHECK_OUT }?.timeMs,
            secondsByStatus = db.durations(day.toString()),
            punches = ev.filter { it.type == EventType.CHECK_IN || it.type == EventType.CHECK_OUT },
            timeline = ev.filter { it.type in TIMELINE_TYPES },
        )
    }

    data class WorkedStats(
        val todaySec: Long,
        /** Average per worked day over the last 30 days (today excluded unless it's the only day). */
        val avgSec: Long?,
        val daysCounted: Int,
        val weekAvgSec: Long?,
        /** Last 7 days, oldest first, today last. */
        val last7: List<Pair<LocalDate, Long>>,
        val targetSec: Long,
    )

    /** Worked time per day from the IN / OUT punches, and the averages shown on Today. */
    fun workedStats(nowMs: Long = System.currentTimeMillis()): WorkedStats {
        val today = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone()).toLocalDate()
        val from = today.minusDays(30).atStartOfDay(zone()).toInstant().toEpochMilli()
        val to = today.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli()
        val byDay = db.events(from, to).groupBy {
            Instant.ofEpochMilli(it.timeMs).atZone(zone()).toLocalDate()
        }
        fun dayWorked(d: LocalDate): Long {
            val ev = byDay[d] ?: return 0
            val punches = workPunches(ev)
            // Open stay: today → now; past day → last thing recorded that day.
            val close = if (d == today) nowMs else ev.maxOf { it.timeMs }
            if (punches.isEmpty()) return 0
            return netWorkedSec(ev, close, d)
        }
        val past = (1L..30L).map { dayWorked(today.minusDays(it)) }
        val todaySec = dayWorked(today)
        val avg = com.attendance.tracker.core.WorkedTime.averageSec(past)
            ?: com.attendance.tracker.core.WorkedTime.averageSec(listOf(todaySec))
        val counted = past.count { it > 0 }.let { if (it == 0 && todaySec > 0) 1 else it }
        // This week = Monday..today
        val weekDays = (0L..((today.dayOfWeek.value - 1).toLong())).map { today.minusDays(it) }
        val weekAvg = com.attendance.tracker.core.WorkedTime.averageSec(weekDays.map { if (it == today) todaySec else dayWorked(it) })
        val last7 = (6L downTo 0L).map { today.minusDays(it) }.map { it to if (it == today) todaySec else dayWorked(it) }
        return WorkedStats(todaySec, avg, counted, weekAvg, last7, settings.settings.value.schedule.netMinutes * 60L)
    }

    /** IN/OUT punches plus on-duty time (counted as worked) for worked-time maths. */
    fun workPunches(ev: List<com.attendance.tracker.data.AttendanceEvent>): List<com.attendance.tracker.core.WorkedTime.Punch> =
        ev.mapNotNull {
            when (it.type) {
                EventType.CHECK_IN, EventType.DUTY_START -> com.attendance.tracker.core.WorkedTime.Punch(it.timeMs, true)
                EventType.CHECK_OUT, EventType.DUTY_END -> com.attendance.tracker.core.WorkedTime.Punch(it.timeMs, false)
                else -> null
            }
        }

    /** Time in office + on duty (lunch excluded), before the lunch deduction. */
    fun presenceSec(ev: List<com.attendance.tracker.data.AttendanceEvent>, closeMs: Long): Triple<Long, Long, Long> {
        val tev = timelineEvents(ev)
        val segs = com.attendance.tracker.core.DayTimeline.segments(tev, closeMs)
        val t = com.attendance.tracker.core.DayTimeline.totals(segs)
        // Third value = break time against the lunch allowance: declared lunch + outings you came back from.
        return Triple(
            t[com.attendance.tracker.core.DayTimeline.Kind.OFFICE] ?: 0L,
            t[com.attendance.tracker.core.DayTimeline.Kind.DUTY] ?: 0L,
            com.attendance.tracker.core.DayTimeline.breakSec(tev, segs),
        )
    }

    /** Lunch allowance that is always deducted on [day] (none on a half day). */
    fun lunchAllowanceSec(day: LocalDate): Long =
        if (db.dayMark(day.toString()) == DayMark.HALF_DAY) 0L else settings.settings.value.schedule.maxLunchMinutes * 60L

    /** Net target for [day]: e.g. 8h 30m, halved on a half day. */
    fun netTargetSec(day: LocalDate): Long {
        val net = settings.settings.value.schedule.netMinutes * 60L
        return if (db.dayMark(day.toString()) == DayMark.HALF_DAY) net / 2 else net
    }

    /** Net worked on [day]: office + on duty, minus lunch (at least the allowance, even if skipped). */
    fun netWorkedSec(ev: List<com.attendance.tracker.data.AttendanceEvent>, closeMs: Long, day: LocalDate): Long {
        val (office, duty, lunch) = presenceSec(ev, closeMs)
        return netFrom(office, duty, lunch, closeMs, day)
    }

    /**
     * Net from office / duty / lunch seconds. Today, before logout time, the live rule is used
     * so the number counts up from arrival; otherwise the untaken lunch allowance is fully deducted.
     */
    fun netFrom(office: Long, dutyOnly: Long, lunch: Long, closeMs: Long, day: LocalDate): Long {
        // Permission counts as worked time.
        val duty = dutyOnly + permissionMin(day) * 60L
        val allowance = lunchAllowanceSec(day)
        val today = LocalDateTime.ofInstant(Instant.ofEpochMilli(System.currentTimeMillis()), zone()).toLocalDate()
        val end = if (day == today) runCatching { plan(closeMs).expectedEnd }.getOrNull() else null
        val closing = LocalDateTime.ofInstant(Instant.ofEpochMilli(closeMs), zone())
        val deductNow = com.attendance.tracker.core.WorkedTime.deductLunchNow(lunch, settings.lunch.active,
            closing.hour * 60 + closing.minute, settings.lunchDeductAtMin)
        return if (end != null && closing.isBefore(end))
            com.attendance.tracker.core.WorkedTime.liveNetSec(office, duty, lunch, allowance, netTargetSec(day), deductNow)
        else com.attendance.tracker.core.WorkedTime.netSec(office, duty, lunch, allowance)
    }

    private fun trustStamp(): String = runCatching { com.attendance.tracker.security.TrustChecks.stamp(app) }.getOrDefault("")

    // ───────────── on duty ─────────────

    /** Left during work hours (not at lunch): ask "Official work?". */
    // ───────────── leaving early ─────────────

    private fun fmtHm(sec: Long): String { val m = (sec + 59) / 60; return if (m >= 60) "${m / 60}h ${"%02d".format(m % 60)}m" else "${m}m" }

    /**
     * You left before your net hours are done (after lunch, or after the lunch-deduct time).
     * Rings an alarm: go back, or regularise with permission in one tap. True when it rang.
     */
    private fun maybeEarlyLeaveAlarm(outMs: Long): Boolean {
        if (!settings.earlyLeaveAlarm || settings.lunch.active || settings.dutyStartMs > 0) return false
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(outMs), zone())
        val day = now.toLocalDate()
        val p = plan(outMs)
        if (!p.workDay || p.dayOff != null || p.start == null) return false
        val ev = db.events(day.atStartOfDay(zone()).toInstant().toEpochMilli(), day.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli())
        val lunchTaken = presenceSec(ev, outMs).third
        // A midday OUT is probably lunch: only warn once lunch is done or it's past the lunch-deduct time.
        val afterLunch = lunchTaken >= MIN_REAL_LUNCH_SEC || now.hour * 60 + now.minute >= settings.lunchDeductAtMin
        if (!afterLunch) return false
        val target = netTargetSec(day)
        val net = netWorkedSec(ev, outMs, day)
        val short = target - net
        if (short < 60) return false
        val left = permissionLeftMin(day) - permissionMin(day)
        val needMin = (((short + 59) / 60 + 29) / 30 * 30).toInt()   // round up to 30 min
        val canCover = left >= needMin
        settings.pendingDutyOutMs = outMs
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        fun action(a: String, req: Int, min: Int = 0) = PendingIntent.getBroadcast(
            app, req, Intent(app, EarlyLeaveReceiver::class.java).setAction(a).putExtra(EarlyLeaveReceiver.EXTRA_MIN, min),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val body = "Net worked ${fmtHm(net)} of ${fmtHm(target)} · ${fmtHm(short)} short.\n" +
            "Go back in to finish your hours" + when {
                canCover -> ", or regularise with ${fmtHm(needMin * 60L)} permission (${fmtHm(left * 60L)} left this month)."
                left > 0 -> ". Only ${fmtHm(left * 60L)} permission left this month — not enough to cover it."
                else -> ". No permission left this month."
            }
        val b = NotificationCompat.Builder(app, AttendanceApp.CHANNEL_EARLY_LEAVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("⚠ Leaving early? ${fmtHm(short)} still to work")
            .setContentText("Net ${fmtHm(net)} of ${fmtHm(target)}. Go back, or use permission.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(app, AttendanceApp.CHANNEL_EARLY_LEAVE).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("\u26A0 Leaving early?").setContentText("Unlock for options").build())
            .setContentIntent(PendingIntent.getActivity(app, 9, Intent(app, com.attendance.tracker.ui.MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
        if (canCover) b.addAction(0, "Use ${fmtHm(needMin * 60L)} permission", action(EarlyLeaveReceiver.USE_PERMISSION, 81, needMin))
        else if (left > 0) b.addAction(0, "Use ${fmtHm(left * 60L)} permission", action(EarlyLeaveReceiver.USE_PERMISSION, 81, left))
        b.addAction(0, "On duty", action(EarlyLeaveReceiver.ON_DUTY, 82))
        b.addAction(0, "OK", action(EarlyLeaveReceiver.DISMISS, 83))
        runCatching { nm.notify(EARLY_LEAVE_ID, b.build()) }
        refresh()
        return true
    }

    /**
     * You're out after lunch (or after the lunch-deduct time) with net time still short:
     * returns (seconds short, permission minutes that would cover it, permission minutes left), else null.
     */
    fun earlyLeaveShortfall(nowMs: Long = System.currentTimeMillis()): Triple<Long, Int, Int>? {
        val st = _state.value
        if (st.status != WorkStatus.OUTSIDE_OFFICE || settings.dutyStartMs > 0) return null
        val day = LocalDate.now()
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone())
        val (_, _, lunch) = presenceSec(st.today.timeline, nowMs)
        val minOfDay = now.hour * 60 + now.minute
        // A lunch only counts once it's real (10+ min); a few seconds from tapping Lunch twice doesn't.
        if (lunch < MIN_REAL_LUNCH_SEC && minOfDay < settings.lunchDeductAtMin) return null
        // Out now for less than a lunch break (+30 min) before the lunch-deduct time: probably lunch, don't nag.
        val lastOut = st.today.punches.lastOrNull()?.takeIf { it.type == EventType.CHECK_OUT }?.timeMs
        if (lastOut != null && minOfDay < settings.lunchDeductAtMin &&
            nowMs - lastOut < (settings.settings.value.schedule.maxLunchMinutes + 30) * 60_000L) return null
        val short = netTargetSec(day) - netWorkedSec(st.today.timeline, nowMs, day)
        if (short < 60) return null
        val need = (((short + 59) / 60 + 29) / 30 * 30).toInt()
        val left = permissionLeftMin(day) - permissionMin(day)
        return Triple(short, need, left)
    }

    @Synchronized
    fun usePermissionForEarlyLeave(minutes: Int) {
        val today = LocalDate.now()
        val add = minutes.coerceAtMost(permissionLeftMin(today) - permissionMin(today)).coerceAtLeast(0)
        if (add > 0) setPermission(today, permissionMin(today) + add)
        settings.pendingDutyOutMs = 0L
        cancelEarlyLeave()
    }

    fun earlyLeaveOnDuty() {
        cancelEarlyLeave()
        confirmPendingDuty("Official work")
    }

    @Synchronized
    fun dismissEarlyLeave() {
        settings.pendingDutyOutMs = 0L
        cancelEarlyLeave()
    }

    private fun cancelEarlyLeave() {
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(EARLY_LEAVE_ID)
    }

    /** Start on-duty now, or from the pending OUT time if there is one. */
    @Synchronized
    fun confirmPendingDuty(reason: String) {
        val from = settings.pendingDutyOutMs.takeIf { it > 0 } ?: System.currentTimeMillis()
        startDuty(reason, from)
    }

    @Synchronized
    fun startDuty(reason: String, fromMs: Long = System.currentTimeMillis()) {
        if (settings.dutyStartMs > 0) { setDutyReason(reason); return }
        settings.dutyStartMs = fromMs
        settings.dutyReason = reason
        settings.dutyMeters = 0f; dutyLast = null
        db.insertEvent(fromMs, EventType.DUTY_START, "On duty \u00b7 $reason")
        dismissPendingDutySilently()
        refresh()
    }

    fun setDutyReason(reason: String) {
        settings.dutyReason = reason
        refresh()
    }

    @Synchronized
    fun endDuty(atMs: Long = System.currentTimeMillis(), auto: Boolean = false, closedAtLogout: Boolean = false) {
        val start = settings.dutyStartMs
        if (start <= 0) return
        val mins = (atMs - start) / 60_000
        val km = settings.dutyMeters / 1000.0
        db.insertEvent(atMs, EventType.DUTY_END, "Back from duty \u00b7 ${settings.dutyReason} \u00b7 $mins min counted as work" +
            if (km >= 0.1) " \u00b7 %.1f km".format(java.util.Locale.US, km) else "")
        settings.dutyStartMs = 0L
        settings.dutyMeters = 0f; dutyLast = null
        if (closedAtLogout) notify(4102, "Duty closed at logout \u00b7 ${clock(atMs)}",
            "You didn't tap End duty, so $mins min of ${settings.dutyReason} were counted as work until logout. Edit it in History if that's wrong.")
        else if (auto) notify(4102, "Welcome back \u2014 duty ended", "$mins min of ${settings.dutyReason} counted as work.")
        refresh()
    }

    @Synchronized
    @Synchronized
    fun dismissPendingDuty() { dismissPendingDutySilently(); refresh() }

    private fun dismissPendingDutySilently() {
        settings.pendingDutyOutMs = 0L
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(DUTY_ASK_ID)
    }

    // ───────────── end-of-day summary ─────────────

    fun summaryText(day: LocalDate): String {
        val from = day.atStartOfDay(zone()).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli()
        val ev = db.events(from, to)
        val now = System.currentTimeMillis()
        val close = if (day == LocalDate.now()) now else ev.maxOfOrNull { it.timeMs } ?: from
        val worked = netWorkedSec(ev, close, day)
        val segs = com.attendance.tracker.core.DayTimeline.segments(timelineEvents(ev), close)
        val totals = com.attendance.tracker.core.DayTimeline.totals(segs)
        // Same break time the net calculation uses: declared lunch plus outings you came back from.
        val lunchTaken = presenceSec(ev, close).third
        val lunchDeducted = maxOf(lunchTaken, lunchAllowanceSec(day))
        fun hm(sec: Long) = "${sec / 3600}h ${"%02d".format((sec % 3600) / 60)}m"
        val gate = Regex("via (.+?)( \\(|$| \u00b7)")
        val lines = mutableListOf("\uD83D\uDCCB Attendance \u2013 ${day.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM yyyy"))}")
        ev.filter { it.type == EventType.CHECK_IN || it.type == EventType.CHECK_OUT }.forEach { e ->
            val g = gate.find(e.detail)?.groupValues?.get(1)?.let { " ($it)" } ?: ""
            val m = if (e.detail.startsWith(MANUAL_PREFIX)) " (manual)" else ""
            lines += "${if (e.type == EventType.CHECK_IN) "IN " else "OUT"} ${clock(e.timeMs)}$g$m"
        }
        lines += "Net worked ${hm(worked)} of ${hm(netTargetSec(day))}"
        lines += "Lunch deducted ${hm(lunchDeducted)}" + if (lunchTaken == 0L) " (not taken)" else ""
        totals[com.attendance.tracker.core.DayTimeline.Kind.DUTY]?.let { lines += "On duty ${hm(it)}" }
        db.dayMark(day.toString())?.let { lines += it.label }
        return lines.joinToString("\n")
    }

    fun timelineEvents(ev: List<com.attendance.tracker.data.AttendanceEvent>): List<com.attendance.tracker.core.DayTimeline.Event> =
        ev.mapNotNull { e ->
            val k = when (e.type) {
                EventType.CHECK_IN -> com.attendance.tracker.core.DayTimeline.Ev.IN
                EventType.CHECK_OUT -> com.attendance.tracker.core.DayTimeline.Ev.OUT
                EventType.LUNCH_START -> com.attendance.tracker.core.DayTimeline.Ev.LUNCH_START
                EventType.LUNCH_END -> com.attendance.tracker.core.DayTimeline.Ev.LUNCH_END
                EventType.DUTY_START -> com.attendance.tracker.core.DayTimeline.Ev.DUTY_START
                EventType.DUTY_END -> com.attendance.tracker.core.DayTimeline.Ev.DUTY_END
                else -> null
            }
            k?.let { kind -> com.attendance.tracker.core.DayTimeline.Event(e.timeMs, kind) }
        }

    fun shareIntent(text: String): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share today's attendance"
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Opens WhatsApp to the manager's number with the text filled in (you still tap Send). */
    fun managerIntent(text: String): Intent? {
        val digits = settings.managerPhone.filter { it.isDigit() }
        if (digits.length < 8) return null
        return Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/$digits?text=" + java.net.URLEncoder.encode(text, "UTF-8")))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun notifySummary(day: LocalDate) {
        val text = summaryText(day)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val share = PendingIntent.getActivity(app, 81, shareIntent(text), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = NotificationCompat.Builder(app, AttendanceApp.CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Day complete \u00b7 " + text.lines().firstOrNull { it.startsWith("Net worked") }.orEmpty())
            .setContentText("Tap Share to send today's summary")
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .addAction(0, "Share", share)
            .setAutoCancel(true)
        managerIntent(text)?.let {
            b.addAction(0, "Send to manager", PendingIntent.getActivity(app, 82, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        runCatching { nm.notify(4401, b.build()) }
    }

    /** Average first-IN time (minutes after midnight) over the last 30 days, or null. */
    /** First IN of the day far from your usual arrival, with a time that wasn't precisely measured: ask if it is right. */
    private fun askArrivalIfOdd(atMs: Long, note: String, accuracyM: Float) = runCatching {
        val day = Instant.ofEpochMilli(atMs).atZone(zone()).toLocalDate()
        val earlier = db.events(day.atStartOfDay(zone()).toInstant().toEpochMilli(), atMs)
            .any { it.type == EventType.CHECK_IN }
        if (earlier) return@runCatching
        val t = LocalDateTime.ofInstant(Instant.ofEpochMilli(atMs), zone())
        val usual = usualArrivalMin() ?: return@runCatching
        val q = com.attendance.tracker.core.PunchMethod.of(note, accuracyM).quality
        if (com.attendance.tracker.core.PunchChecks.shouldAskArrival(t.hour * 60 + t.minute, usual, q))
            notify(ARRIVAL_ASK_ID, "IN recorded ${clock(atMs)}",
                "You usually arrive about ${clock(day.atStartOfDay().plusMinutes(usual.toLong()))}. If this time is wrong, open the app and tap the day bar \u2192 the punch to change it.", private = true)
    }

    fun usualArrivalMin(): Int? {
        val today = LocalDate.now()
        val from = today.minusDays(30).atStartOfDay(zone()).toInstant().toEpochMilli()
        val to = today.atStartOfDay(zone()).toInstant().toEpochMilli()
        val firsts = db.events(from, to).filter { it.type == EventType.CHECK_IN }
            .groupBy { Instant.ofEpochMilli(it.timeMs).atZone(zone()).toLocalDate() }
            .map { (_, v) -> Instant.ofEpochMilli(v.minOf { it.timeMs }).atZone(zone()).toLocalTime().let { it.hour * 60 + it.minute } }
        return if (firsts.isEmpty()) null else firsts.sum() / firsts.size
    }

    private const val DUTY_ASK_ID = 4110
    private const val EARLY_LEAVE_ID = 4120
    private const val MORNING_ID = 4130
    private const val FROZEN_ID = 4140
    private const val GAP_ASK_ID = 4141
    private const val ARRIVAL_ASK_ID = 4142
    private val TIMELINE_TYPES = setOf(EventType.CHECK_IN, EventType.CHECK_OUT, EventType.LUNCH_START,
        EventType.LUNCH_END, EventType.DUTY_START, EventType.DUTY_END)

    /** Declare lunch break. Returns an error message or null on success. */
    @Synchronized
    fun startLunch(nowMs: Long = System.currentTimeMillis()): String? {
        val s = settings.settings.value
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone())
        StatusResolver.canStartLunch(now, plan(nowMs), s.schedule, settings.lunch)?.let { return it }
        tick(nowMs)
        settings.lunch = LunchState(true, nowMs)
        val where = when (engine.presence) {
            Presence.INSIDE -> "inside office"
            Presence.OUTSIDE -> "outside office"
            Presence.UNKNOWN -> "location unknown"
        }
        db.insertEvent(nowMs, EventType.LUNCH_START, "Lunch declared ($where)")
        // Going out for lunch: watch GPS closely so the walk out is caught at once.
        if (engine.presence == Presence.INSIDE) runCatching { com.attendance.tracker.service.TrackingService.start(app, burst = true) }
        refresh(nowMs)
        return null
    }

    @Synchronized
    fun endLunch(nowMs: Long = System.currentTimeMillis()) {
        val l = settings.lunch
        if (!l.active) return
        tick(nowMs)
        val mins = (nowMs - l.startedAtMs) / 60_000
        db.insertEvent(nowMs, EventType.LUNCH_END, "Lunch ended after $mins min")
        settings.lunch = LunchState()
        val p = plan(nowMs)
        if (p.extraLunchSec > 0 && p.expectedEnd != null) {
            val t = "%02d:%02d".format(p.expectedEnd.hour, p.expectedEnd.minute)
            db.insertEvent(nowMs, EventType.STATUS, "Extra lunch ${p.extraLunchSec / 60} min today — logout moved to $t")
        }
        refresh(nowMs)
    }

    /** Office/geofence changed: forget the old inside/outside decision and re-arm geofences. */
    @Synchronized
    fun onOfficeChanged() {
        engine.reset(Presence.UNKNOWN)
        settings.presence = Presence.UNKNOWN
        com.attendance.tracker.service.GeofenceManager.register(app)
        refresh()
    }

    fun hasFineLocation(ctx: Context) = ContextCompat.checkSelfPermission(
        ctx, Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    /** Chime + vibration + notification for every automatic IN / OUT. */
    private fun punchAlert(isIn: Boolean, atMs: Long, gate: String?, approximate: Boolean) {
        if (!settings.punchAlertsOn) return
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val t = LocalDateTime.ofInstant(Instant.ofEpochMilli(atMs), zone())
        val time = "%d:%02d %s".format(if (t.hour % 12 == 0) 12 else t.hour % 12, t.minute, if (t.hour < 12) "AM" else "PM")
        val where = gate ?: settings.settings.value.office?.name ?: "Office"
        // Short title so it reads at a glance on a watch: "IN 9:27 AM · Main Gate".
        val title = (if (isIn) "IN " else "OUT ") + (if (approximate) "~" else "") + time + " \u00b7 " + where
        val text = if (isIn) {
            val p = plan(System.currentTimeMillis())
            p.expectedEnd?.let { "Expected out ${"%d:%02d %s".format(if (it.hour % 12 == 0) 12 else it.hour % 12, it.minute, if (it.hour < 12) "AM" else "PM")}" } ?: "Have a great day!"
        } else {
            // From the punches (same as Today): net worked so far.
            val day = t.toLocalDate()
            val ev = db.events(day.atStartOfDay(zone()).toInstant().toEpochMilli(), day.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli())
            val worked = netWorkedSec(ev, atMs, day)
            "Net worked ${worked / 3600}h ${(worked % 3600) / 60}m today"
        }
        // With sound on, every IN / OUT plays the chime at full volume itself (PunchSound) and the notification only
        // vibrates, so it is never quiet and never doubled. With sound off the notification is silent.
        val channel = if (settings.punchSound) AttendanceApp.CHANNEL_PUNCH_VIBRATE else AttendanceApp.CHANNEL_PUNCH_SILENT
        if (settings.punchSound) com.attendance.tracker.service.PunchSound.play(app, isIn)
        val pi = PendingIntent.getActivity(app, 5, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val undo = PendingIntent.getBroadcast(app, if (isIn) 91 else 92,
            Intent(app, AlertActionReceiver::class.java).setAction(AlertActionReceiver.UNDO)
                .putExtra(AlertActionReceiver.EXTRA_TIME, atMs).putExtra(AlertActionReceiver.EXTRA_IN, isIn),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching {
            nm.notify(
                if (isIn) 3101 else 3102,
                NotificationCompat.Builder(app, channel)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setColor(if (isIn) 0xFF12B886.toInt() else 0xFFF0506E.toInt())
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setContentIntent(pi)
                    .addAction(0, "Not me \u2013 undo", undo)
                    .setGroup(AttendanceApp.GROUP_TODAY)
                    .setTimeoutAfter(60 * 60_000L)      // old punch alerts clear themselves after an hour
                    .setAutoCancel(true)
                    .setWhen(atMs).setShowWhen(true)
                    .build()
            )
            postGroupSummary(nm)
        }
    }

    /** Groups today's alerts (punches, reminders, reports) into one stack. */
    internal fun postGroupSummary(nm: NotificationManager) {
        // Post the group header once; re-posting it each time also makes the shade flicker.
        if (runCatching { nm.activeNotifications.any { it.id == 4999 } }.getOrDefault(false)) return
        runCatching {
            nm.notify(4999, NotificationCompat.Builder(app, AttendanceApp.CHANNEL_PUNCH_SILENT)
                .setSmallIcon(R.drawable.ic_notification).setContentTitle("Attendance today")
                .setGroup(AttendanceApp.GROUP_TODAY).setGroupSummary(true).setAutoCancel(true)
                .setSilent(true).build())
        }
    }

    /**
     * "Not me – undo" on a punch alert, within 5 minutes: removes that IN / OUT and puts detection
     * back to where it was (a GPS jump shouldn't punch you).
     */
    @Synchronized
    fun undoPunch(atMs: Long, isIn: Boolean): Boolean {
        if (System.currentTimeMillis() - atMs > com.attendance.tracker.core.Rules.UNDO_WINDOW_MS) return false
        val type = if (isIn) EventType.CHECK_IN else EventType.CHECK_OUT
        val ev = db.events(atMs - 1, atMs + 1).firstOrNull { it.type == type } ?: return false
        db.deleteEvent(ev.id)
        db.insertEvent(System.currentTimeMillis(), EventType.TRACKING, "Undid ${if (isIn) "IN" else "OUT"} at ${clock(atMs)} (not me)")
        val back = if (isIn) Presence.OUTSIDE else Presence.INSIDE
        engine.reset(back); settings.presence = back
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(if (isIn) 3101 else 3102)
        _state.value = _state.value.copy(presence = back)
        refresh()
        return true
    }

    /** On the 1st: last month in one notification (kept off the lock screen: it has pay). */
    internal fun monthlySummary(month: java.time.YearMonth) {
        val r = com.attendance.tracker.report.MonthReports.build(month)
        val pay = r.payslip()?.let { " \u00b7 take-home \u20B9 %,.0f".format(it.net) } ?: ""
        val perm = r.permissionMin
        val from = month.atDay(1).atStartOfDay(zone()).toInstant().toEpochMilli()
        val to = month.plusMonths(1).atDay(1).atStartOfDay(zone()).toInstant().toEpochMilli()
        val acc = com.attendance.tracker.core.PunchChecks.accuracyLine(db.events(from, to)
            .filter { it.type == EventType.CHECK_IN || it.type == EventType.CHECK_OUT }
            .map { com.attendance.tracker.core.PunchMethod.of(it.detail, it.accuracyM) })
        notify(4206, "${month.format(java.time.format.DateTimeFormatter.ofPattern("MMMM"))}: ${r.presentDays} days present",
            "Absent ${r.absentDays} \u00b7 half days ${r.halfDays} \u00b7 permission ${perm / 60}h ${perm % 60}m$pay\nDetection: $acc \u00b7 backup saved", private = true)
        runCatching { com.attendance.tracker.backup.BackupManager.backupSoon(app) }
    }

    /** Morning after: a day that ended with an IN but no OUT (phone off / battery dead). */
    internal fun missedOutYesterday(today: LocalDate): Pair<LocalDate, Long>? {
        val y = today.minusDays(1)
        val ev = db.events(y.atStartOfDay(zone()).toInstant().toEpochMilli(), today.atStartOfDay(zone()).toInstant().toEpochMilli())
            .filter { it.type == EventType.CHECK_IN || it.type == EventType.CHECK_OUT }
        val last = ev.lastOrNull() ?: return null
        return if (last.type == EventType.CHECK_IN) y to last.timeMs else null
    }

    private fun alert(status: WorkStatus, plan: DayPlan) {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pi = PendingIntent.getActivity(
            app, 1, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val text = when (status) {
            WorkStatus.OUTSIDE_OFFICE -> "You are outside the office during working hours."
            WorkStatus.LUNCH_EXCEEDED -> "Lunch is over the allowed time — every extra minute is added to your logout."
            WorkStatus.DAY_COMPLETE -> "Work day complete. Have a good evening!"
            else -> status.label
        }
        runCatching {
            nm.notify(
                2001,
                NotificationCompat.Builder(app, AttendanceApp.CHANNEL_ALERTS)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(status.label)
                    .setContentText(text)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build()
            )
        }
    }
}
