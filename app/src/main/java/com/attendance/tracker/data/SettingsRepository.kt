package com.attendance.tracker.data

import android.content.Context
import com.attendance.tracker.core.AccuracyConfig
import com.attendance.tracker.core.Gate
import com.attendance.tracker.core.LatLng
import com.attendance.tracker.core.LunchState
import com.attendance.tracker.core.OfficeConfig
import com.attendance.tracker.core.Presence
import com.attendance.tracker.core.WorkSchedule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek

data class AppSettings(
    val office: OfficeConfig? = null,
    val schedule: WorkSchedule = WorkSchedule(),
    val accuracy: AccuracyConfig = AccuracyConfig(),
)

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("attendance_settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings

    /** Forget once-a-day reminder flags (after clearing records). */
    /**
     * One-time reminder flags ("pre_2026-11-30", "break_<ms>_2", ...) are only needed for the day they belong to.
     * Drops the ones older than [keepDays] so the settings file doesn't grow forever.
     */
    fun pruneOnceFlags(keepDays: Long = 45) {
        val cutoff = java.time.LocalDate.now().minusDays(keepDays)
        val cutoffMs = System.currentTimeMillis() - keepDays * 86_400_000L
        val date = Regex("\\d{4}-\\d{2}(?:-\\d{2})?")
        val old = prefs.all.keys.filter { it.startsWith("once_") }.filter { k ->
            val body = k.removePrefix("once_")
            val d = date.find(body)?.value
            when {
                d != null -> runCatching {
                    // Whole-month keys ("monthly_2026-10") are dated by the 1st.
                    (if (d.length == 7) java.time.LocalDate.parse("$d-01") else java.time.LocalDate.parse(d)).isBefore(cutoff)
                }.getOrDefault(false)
                body.startsWith("break_") -> body.split("_").getOrNull(1)?.toLongOrNull()?.let { it < cutoffMs } == true
                body.startsWith("mock_") -> body.removePrefix("mock_").toLongOrNull()?.let { it * 3_600_000L < cutoffMs } == true
                else -> false
            }
        }
        if (old.isNotEmpty()) prefs.edit().apply { old.forEach { remove(it) } }.apply()
    }

    fun clearOnceFlags() {
        val e = prefs.edit()
        prefs.all.keys.filter { it.startsWith("once_") }.forEach { e.remove(it) }
        e.apply()
    }

    /** Wipe all settings (office, gates, hours…). Permissions are untouched. */
    fun wipe() {
        prefs.edit().clear().commit()
        reload()
    }

    /** Re-read everything from storage (after a restore). */
    fun reload() { _settings.value = load() }

    fun save(s: AppSettings) {
        val e = prefs.edit()
        val o = s.office
        if (o == null) {
            e.remove("office")
        } else {
            val gates = JSONArray()
            o.gates.forEach {
                gates.put(JSONObject().put("id", it.id).put("name", it.name)
                    .put("lat", it.lat).put("lng", it.lng).put("r", it.radiusM))
            }
            val poly = JSONArray()
            o.polygon.forEach { poly.put(JSONArray().put(it.lat).put(it.lng)) }
            e.putString("office", JSONObject().put("name", o.name).put("lat", o.lat)
                .put("lng", o.lng).put("r", o.radiusM).put("gates", gates).put("poly", poly).toString())
        }
        val sc = s.schedule
        e.putString("workDays", sc.workDays.joinToString(",") { it.name })
            .putInt("maxLunch", sc.maxLunchMinutes).putInt("netMin", sc.netMinutes)
            .putInt("overtimeUntil", sc.overtimeUntilMin)
        val a = s.accuracy
        e.putFloat("maxAcc", a.maxAccuracyM).putInt("confirm", a.confirmSamples)
            .putBoolean("rejectMock", a.rejectMock).putInt("maxAge", a.maxFixAgeSec)
        e.apply()
        _settings.value = s
    }

    private fun load(): AppSettings {
        val office = prefs.getString("office", null)?.let { json ->
            runCatching {
                val j = JSONObject(json)
                val ga = j.optJSONArray("gates") ?: JSONArray()
                val gates = (0 until ga.length()).map { i ->
                    val g = ga.getJSONObject(i)
                    Gate(g.getString("id"), g.getString("name"), g.getDouble("lat"),
                        g.getDouble("lng"), g.optDouble("r", 25.0))
                }
                val pa = j.optJSONArray("poly") ?: JSONArray()
                val poly = (0 until pa.length()).map { i -> pa.getJSONArray(i).let { LatLng(it.getDouble(0), it.getDouble(1)) } }
                OfficeConfig(j.getString("name"), j.getDouble("lat"), j.getDouble("lng"),
                    j.getDouble("r"), gates, poly)
            }.getOrNull()
        }
        val d = WorkSchedule()
        val days = prefs.getString("workDays", null)
            ?.split(",")?.filter { it.isNotBlank() }
            ?.mapNotNull { runCatching { DayOfWeek.valueOf(it) }.getOrNull() }?.toSet()
            ?: d.workDays
        val schedule = WorkSchedule(
            workDays = days,
            maxLunchMinutes = prefs.getInt("maxLunch", d.maxLunchMinutes),
            // Older versions stored the whole day incl. lunch ("requiredMin"); convert once to net hours.
            netMinutes = when {
                prefs.contains("netMin") -> prefs.getInt("netMin", d.netMinutes)
                prefs.contains("requiredMin") -> (prefs.getInt("requiredMin", d.requiredMinutes) - prefs.getInt("maxLunch", d.maxLunchMinutes)).coerceAtLeast(60)
                else -> d.netMinutes
            },
            overtimeUntilMin = prefs.getInt("overtimeUntil", d.overtimeUntilMin),
        )
        val da = AccuracyConfig()
        val accuracy = AccuracyConfig(
            maxAccuracyM = prefs.getFloat("maxAcc", da.maxAccuracyM),
            confirmSamples = prefs.getInt("confirm", da.confirmSamples),
            rejectMock = prefs.getBoolean("rejectMock", da.rejectMock),
            maxFixAgeSec = prefs.getInt("maxAge", da.maxFixAgeSec),
        )
        return AppSettings(office, schedule, accuracy)
    }

    // ---- runtime state that must survive restarts ----
    var trackingEnabled: Boolean
        get() = prefs.getBoolean("tracking", false)
        set(v) = prefs.edit().putBoolean("tracking", v).apply()

    /** True when the user explicitly paused tracking (suppresses auto-start). */
    var userPaused: Boolean
        get() = prefs.getBoolean("userPaused", false)
        set(v) = prefs.edit().putBoolean("userPaused", v).apply()

    var lastHeartbeatMs: Long
        get() = prefs.getLong("heartbeat", 0L)
        set(v) = prefs.edit().putLong("heartbeat", v).apply()

    private fun flag(key: String, def: Boolean = true) = prefs.getBoolean(key, def)
    private fun setFlag(key: String, v: Boolean) = prefs.edit().putBoolean(key, v).apply()

    /** Ask "Was this lunch?" after an afternoon OUT → IN. */
    var autoLunch: Boolean get() = flag("autoLunch"); set(v) = setFlag("autoLunch", v)
    var remindBeforeLogout: Boolean get() = flag("remindBefore"); set(v) = setFlag("remindBefore", v)
    var remindHoursDone: Boolean get() = flag("remindDone"); set(v) = setFlag("remindDone", v)
    var remindLunchOver: Boolean get() = flag("remindLunch"); set(v) = setFlag("remindLunch", v)

    /** True when [key] was already used by [firstTime] (does not mark it). */
    fun seen(key: String): Boolean = prefs.getBoolean("once_$key", false)

    /** Returns true the first time [key] is seen (used for once-a-day reminders). */
    fun firstTime(key: String): Boolean {
        if (prefs.getBoolean("once_$key", false)) return false
        prefs.edit().putBoolean("once_$key", true).apply()
        return true
    }


    // ---- on duty (official work outside the office) ----
    var dutyStartMs: Long get() = prefs.getLong("dutyStart", 0L); set(v) = prefs.edit().putLong("dutyStart", v).apply()
    var dutyReason: String get() = prefs.getString("dutyReason", "Official work")!!; set(v) = prefs.edit().putString("dutyReason", v).apply()
    var pendingDutyOutMs: Long get() = prefs.getLong("pendingDutyOut", 0L); set(v) = prefs.edit().putLong("pendingDutyOut", v).apply()
    var askDuty: Boolean get() = flag("askDuty"); set(v) = setFlag("askDuty", v)

    /** If no lunch was taken, the standard lunch is deducted at this time of day (minutes, default 4 PM). */
    var lunchDeductAtMin: Int
        get() = prefs.getInt("lunchDeductAt", 16 * 60)
        set(v) = prefs.edit().putInt("lunchDeductAt", v.coerceIn(0, 24 * 60)).apply()

    /** Reminder times (minutes after midnight); defaults come from [com.attendance.tracker.core.Rules]. */
    var morningCheckFromMin: Int
        get() = prefs.getInt("morningCheckFrom", com.attendance.tracker.core.Rules.MORNING_CHECK_FROM_MIN)
        set(v) = prefs.edit().putInt("morningCheckFrom", v.coerceIn(0, 12 * 60)).apply()
    var noLunchReminderFromMin: Int
        get() = prefs.getInt("noLunchRemindFrom", com.attendance.tracker.core.Rules.NO_LUNCH_REMINDER_FROM_MIN)
        set(v) = prefs.edit().putInt("noLunchRemindFrom", v.coerceIn(0, 24 * 60)).apply()
    var missedOutCheckFromMin: Int
        get() = prefs.getInt("missedOutFrom", com.attendance.tracker.core.Rules.MISSED_OUT_CHECK_FROM_MIN)
        set(v) = prefs.edit().putInt("missedOutFrom", v.coerceIn(0, 12 * 60)).apply()
    var weeklyReportFromMin: Int
        get() = prefs.getInt("weeklyReportFrom", com.attendance.tracker.core.Rules.WEEKLY_REPORT_SATURDAY_FROM_MIN)
        set(v) = prefs.edit().putInt("weeklyReportFrom", v.coerceIn(0, 24 * 60 - 1)).apply()

    /** Review inbox: items you dismissed ("2026-12-02:SHORT"), and the time up to which removed-glitch notes were acknowledged. */
    var reviewDismissed: Set<String>
        get() = prefs.getStringSet("reviewDismissed", emptySet()) ?: emptySet()
        set(v) = prefs.edit().putStringSet("reviewDismissed", v.toSet()).apply()
    var reviewAckMs: Long get() = prefs.getLong("reviewAck", 0L); set(v) = prefs.edit().putLong("reviewAck", v).apply()

    /** Ring an alarm when you leave before your net hours are complete. */
    var earlyLeaveAlarm: Boolean get() = flag("earlyLeaveAlarm"); set(v) = setFlag("earlyLeaveAlarm", v)

    /** 0 follow phone, 1 light, 2 dark, 3 dark from 7 PM to 7 AM. */
    var themeMode: Int
        get() = prefs.getInt("themeMode", 0)
        set(v) { prefs.edit().putInt("themeMode", v).apply(); com.attendance.tracker.ui.ThemeMode.mode = v }

    /** Accent colour: 0 Indigo (classic), 1 Ocean, 2 Violet, 3 Rose. */
    var accentStyle: Int
        get() = prefs.getInt("accentStyle", 1)
        set(v) { prefs.edit().putInt("accentStyle", v).apply(); com.attendance.tracker.ui.ThemeMode.accent = v }

    /** Leave allowed per year, by type code (CL, SL, EL). */
    var leaveQuota: Map<String, Double>
        get() = runCatching {
            val o = JSONObject(prefs.getString("leaveQuota", "{}")!!)
            mapOf("CL" to 12.0, "SL" to 6.0, "EL" to 15.0) + o.keys().asSequence().associateWith { o.getDouble(it) }
        }.getOrDefault(mapOf("CL" to 12.0, "SL" to 6.0, "EL" to 15.0))
        set(v) { val o = JSONObject(); v.forEach { (k, d) -> o.put(k, d) }; prefs.edit().putString("leaveQuota", o.toString()).apply() }

    /** Goal: arrive by this time (minutes after midnight), or -1 for none. */
    var goalArrivalMin: Int get() = prefs.getInt("goalArrival", -1); set(v) = prefs.edit().putInt("goalArrival", v).apply()
    /** Goal: no short days this month. */
    var goalNoShort: Boolean get() = prefs.getBoolean("goalNoShort", true); set(v) = prefs.edit().putBoolean("goalNoShort", v).apply()

    /** Company report totals (minutes) by day, saved when you compare; used to tick matching days. */
    var companyTotals: Map<String, Int>
        get() = runCatching {
            val o = JSONObject(prefs.getString("companyTotals", "{}")!!)
            o.keys().asSequence().associateWith { o.getInt(it) }
        }.getOrDefault(emptyMap())
        set(v) { val o = JSONObject(); v.forEach { (k, m) -> o.put(k, m) }; prefs.edit().putString("companyTotals", o.toString()).apply() }

    /** Metres travelled during the current On duty (for travel claims). */
    var dutyMeters: Float get() = prefs.getFloat("dutyMeters", 0f); set(v) = prefs.edit().putFloat("dutyMeters", v).apply()
    /** Travel claim rate, ₹ per km. */
    var kmRate: Float get() = prefs.getFloat("kmRate", 0f); set(v) = prefs.edit().putFloat("kmRate", v).apply()

    data class WorkSite(val name: String, val lat: Double, val lng: Double, val radiusM: Double = 150.0)

    /** Client sites / second offices: being there counts as On duty automatically. */
    var workSites: List<WorkSite>
        get() = runCatching {
            val a = JSONArray(prefs.getString("workSites", "[]")!!)
            (0 until a.length()).map { i -> a.getJSONObject(i).let { WorkSite(it.getString("n"), it.getDouble("lat"), it.getDouble("lng"), it.optDouble("r", 150.0)) } }
        }.getOrDefault(emptyList())
        set(v) {
            val a = JSONArray(); v.forEach { a.put(JSONObject().put("n", it.name).put("lat", it.lat).put("lng", it.lng).put("r", it.radiusM)) }
            prefs.edit().putString("workSites", a.toString()).apply()
        }

    /** Put leave and holidays into the phone's calendar. */
    var calendarSync: Boolean get() = prefs.getBoolean("calSync", false); set(v) = prefs.edit().putBoolean("calSync", v).apply()
    /** Ask for fingerprint / screen lock before Salary and Backup. */
    var appLock: Boolean get() = prefs.getBoolean("appLock", false); set(v) = prefs.edit().putBoolean("appLock", v).apply()
    /** Gentle nudge after 2 hours in the office without a break. */
    var breakNudge: Boolean get() = prefs.getBoolean("breakNudge", false); set(v) = prefs.edit().putBoolean("breakNudge", v).apply()

    /** Tracking gaps up to this time were seen and acknowledged on the health screen. */
    var gapsAcknowledgedMs: Long get() = prefs.getLong("gapsAck", 0L); set(v) = prefs.edit().putLong("gapsAck", v).apply()

    // ---- alert preferences ----
    /** IN / OUT alerts: shown at all (the punch is always recorded either way). */
    var punchAlertsOn: Boolean get() = flag("punchAlertsOn"); set(v) = setFlag("punchAlertsOn", v)
    var remindWeekly: Boolean get() = flag("remindWeekly"); set(v) = setFlag("remindWeekly", v)
    var remindMonthly: Boolean get() = flag("remindMonthly"); set(v) = setFlag("remindMonthly", v)
    var morningCheckOn: Boolean get() = flag("morningCheckOn"); set(v) = setFlag("morningCheckOn", v)
    var missedOutCheckOn: Boolean get() = flag("missedOutOn"); set(v) = setFlag("missedOutOn", v)

    // ---- permission (short leave that counts as worked time) ----
    /** Permission you're allowed per month, in minutes (default 2 hours). */
    var permissionMonthMin: Int
        get() = prefs.getInt("permMonthMin", 120)
        set(v) = prefs.edit().putInt("permMonthMin", v.coerceIn(0, 24 * 60)).apply()

    /** Permission minutes per day, keyed yyyy-MM-dd. */
    var permissions: Map<String, Int>
        get() = runCatching {
            val o = JSONObject(prefs.getString("permDays", "{}")!!)
            o.keys().asSequence().associateWith { o.getInt(it) }
        }.getOrDefault(emptyMap())
        set(v) {
            val o = JSONObject(); v.filterValues { it > 0 }.forEach { (k, m) -> o.put(k, m) }
            prefs.edit().putString("permDays", o.toString()).apply()
        }

    fun permissionMin(day: String): Int = permissions[day] ?: 0

    /** Minutes of permission used in the month of [day] (yyyy-MM-dd), optionally leaving one day out. */
    fun permissionUsedInMonth(day: String, except: String? = null): Int =
        permissions.filterKeys { it.take(7) == day.take(7) && it != except }.values.sum()

    // ---- end-of-day summary ----
    var autoSummary: Boolean get() = flag("autoSummary"); set(v) = setFlag("autoSummary", v)
    var managerPhone: String get() = prefs.getString("managerPhone", "")!!; set(v) = prefs.edit().putString("managerPhone", v).apply()

    /** OUT / IN times of an afternoon break waiting for "Was this lunch?" (0 = none). */
    var pendingLunchOut: Long get() = prefs.getLong("pendingLunchOut", 0L); set(v) = prefs.edit().putLong("pendingLunchOut", v).apply()
    var pendingLunchIn: Long get() = prefs.getLong("pendingLunchIn", 0L); set(v) = prefs.edit().putLong("pendingLunchIn", v).apply()

    // ---- holidays ----
    /** Fixed national holidays (26 Jan, 15 Aug, 2 Oct). */
    var holNational: Boolean get() = flag("holNational"); set(v) = setFlag("holNational", v)
    var holNewYear: Boolean get() = flag("holNewYear", false); set(v) = setFlag("holNewYear", v)
    var holMayDay: Boolean get() = flag("holMayDay", false); set(v) = setFlag("holMayDay", v)
    var holChristmas: Boolean get() = flag("holChristmas", false); set(v) = setFlag("holChristmas", v)
    /** Company / festival holidays added by the user: yyyy-MM-dd → name. */
    var customHolidays: Map<String, String>
        get() = runCatching {
            val o = JSONObject(prefs.getString("holCustom", "{}")!!)
            o.keys().asSequence().associateWith { o.getString(it) }
        }.getOrDefault(emptyMap())
        set(v) { val o = JSONObject(); v.forEach { (k, n) -> o.put(k, n) }; prefs.edit().putString("holCustom", o.toString()).apply() }

    // ---- commute ----
    var homeLat: Double get() = java.lang.Double.longBitsToDouble(prefs.getLong("homeLat", 0L)); set(v) = prefs.edit().putLong("homeLat", v.toRawBits()).apply()
    var homeLng: Double get() = java.lang.Double.longBitsToDouble(prefs.getLong("homeLng", 0L)); set(v) = prefs.edit().putLong("homeLng", v.toRawBits()).apply()
    val hasHome: Boolean get() = prefs.contains("homeLat")
    fun clearHome() = prefs.edit().remove("homeLat").remove("homeLng").remove("atHome").apply()
    /** null = not known yet */
    var atHome: Boolean?
        get() = if (prefs.contains("atHome")) prefs.getBoolean("atHome", false) else null
        set(v) { if (v == null) prefs.edit().remove("atHome").apply() else prefs.edit().putBoolean("atHome", v).apply() }
    var lastAtHomeMs: Long get() = prefs.getLong("lastAtHome", 0L); set(v) = prefs.edit().putLong("lastAtHome", v).apply()

    // ---- salary rules (all earnings & deductions) ----
    private fun rulesFromJson(o: JSONObject): com.attendance.tracker.core.SalaryRules {
        fun list(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { i -> a.getJSONArray(i).let { it.getString(0) to it.getDouble(1) } } } ?: emptyList()
        val d = com.attendance.tracker.core.SalaryRules()
        return com.attendance.tracker.core.SalaryRules(
            monthlyGross = o.optDouble("gross", 0.0), basicPercent = o.optDouble("basicPct", d.basicPercent),
            overtimeRatePerHour = o.optDouble("otRate", 0.0),
            pfEnabled = o.optBoolean("pf", d.pfEnabled), pfPercent = o.optDouble("pfPct", d.pfPercent),
            pfCapOn = o.optBoolean("pfCap", d.pfCapOn), pfCapBasic = o.optDouble("pfCapBasic", d.pfCapBasic),
            employerPfInSalary = o.optBoolean("erPf", false), employerPfPercent = o.optDouble("erPfPct", d.employerPfPercent),
            insurance = o.optDouble("ins", 0.0),
            esiEnabled = o.optBoolean("esi", d.esiEnabled), esiPercent = o.optDouble("esiPct", d.esiPercent),
            esiGrossLimit = o.optDouble("esiLimit", d.esiGrossLimit),
            professionalTax = o.optDouble("pt", 0.0), tds = o.optDouble("tds", 0.0), loanEmi = o.optDouble("loan", 0.0),
            dayBasis = o.optString("dayBasis", d.dayBasis), gratuityInCtc = o.optBoolean("grat", false),
            gratuityPercent = o.optDouble("gratPct", d.gratuityPercent), autoTds = o.optBoolean("autoTds", false),
            deductAbsent = o.optBoolean("lopAbsent", d.deductAbsent), deductHalfDay = o.optBoolean("lopHalf", d.deductHalfDay),
            otherDeductions = list("otherDed"), otherEarnings = list("otherEarn"),
        )
    }

    private fun rulesToJson(r: com.attendance.tracker.core.SalaryRules): JSONObject {
        fun arr(l: List<Pair<String, Double>>) = JSONArray().apply { l.forEach { put(JSONArray().put(it.first).put(it.second)) } }
        return JSONObject().put("gross", r.monthlyGross).put("basicPct", r.basicPercent).put("otRate", r.overtimeRatePerHour)
            .put("pf", r.pfEnabled).put("pfPct", r.pfPercent).put("pfCap", r.pfCapOn).put("pfCapBasic", r.pfCapBasic)
            .put("esi", r.esiEnabled).put("esiPct", r.esiPercent).put("esiLimit", r.esiGrossLimit)
            .put("pt", r.professionalTax).put("tds", r.tds).put("loan", r.loanEmi)
            .put("erPf", r.employerPfInSalary).put("erPfPct", r.employerPfPercent).put("ins", r.insurance)
            .put("dayBasis", r.dayBasis).put("grat", r.gratuityInCtc).put("gratPct", r.gratuityPercent).put("autoTds", r.autoTds)
            .put("lopAbsent", r.deductAbsent).put("lopHalf", r.deductHalfDay)
            .put("otherDed", arr(r.otherDeductions)).put("otherEarn", arr(r.otherEarnings))
    }

    /** The latest salary settings (used for the current and future months). */
    var salaryRules: com.attendance.tracker.core.SalaryRules
        get() {
            val json = prefs.getString("salaryRules", null)
                // Carry over the simple pay settings from earlier versions.
                ?: return com.attendance.tracker.core.SalaryRules(
                    monthlyGross = monthlySalary.toDouble(), overtimeRatePerHour = overtimeRate.toDouble(),
                    deductAbsent = deductAbsent, deductHalfDay = deductHalfDay,
                )
            return runCatching { rulesFromJson(JSONObject(json)) }.getOrDefault(com.attendance.tracker.core.SalaryRules())
        }
        set(r) { prefs.edit().putString("salaryRules", rulesToJson(r).toString()).apply() }

    /** Salary settings by the month they took effect (yyyy-MM), so a raise doesn't rewrite past months. */
    private var salaryHistory: Map<String, com.attendance.tracker.core.SalaryRules>
        get() = runCatching {
            val o = JSONObject(prefs.getString("salaryHistory", "{}")!!)
            o.keys().asSequence().associateWith { rulesFromJson(o.getJSONObject(it)) }
        }.getOrDefault(emptyMap())
        set(v) { val o = JSONObject(); v.forEach { (k, r) -> o.put(k, rulesToJson(r)) }; prefs.edit().putString("salaryHistory", o.toString()).apply() }

    /** Rules that applied in [month]: the latest change made on or before it, else the current rules. */
    fun salaryRulesFor(month: java.time.YearMonth): com.attendance.tracker.core.SalaryRules {
        val key = month.toString()
        return salaryHistory.filterKeys { it <= key }.maxByOrNull { it.key }?.value
            ?: salaryRules
    }

    /**
     * Save salary settings effective from [from]. Earlier months keep what they had; this month and later use [r].
     */
    fun saveSalaryRules(r: com.attendance.tracker.core.SalaryRules, from: java.time.YearMonth) {
        val h = salaryHistory.toMutableMap()
        // First change ever: remember what applied before, so earlier months don't change.
        if (h.isEmpty() && prefs.contains("salaryRules")) h["0000-01"] = salaryRules
        h[from.toString()] = r
        h.keys.filter { it > from.toString() }.forEach { h.remove(it) }   // later entries are replaced by this edit
        salaryHistory = h
        salaryRules = r
    }

    /** What was actually credited to your bank, by month (yyyy-MM). */
    var creditedPay: Map<String, Double>
        get() = runCatching {
            val o = JSONObject(prefs.getString("creditedPay", "{}")!!)
            o.keys().asSequence().associateWith { o.getDouble(it) }
        }.getOrDefault(emptyMap())
        set(v) { val o = JSONObject(); v.forEach { (k, d) -> o.put(k, d) }; prefs.edit().putString("creditedPay", o.toString()).apply() }

    // ---- pay (older simple settings; kept for migration) ----
    var monthlySalary: Float get() = prefs.getFloat("salary", 0f); set(v) = prefs.edit().putFloat("salary", v).apply()
    var overtimeRate: Float get() = prefs.getFloat("otRate", 0f); set(v) = prefs.edit().putFloat("otRate", v).apply()
    var deductAbsent: Boolean get() = flag("dedAbsent"); set(v) = setFlag("dedAbsent", v)
    var deductHalfDay: Boolean get() = flag("dedHalf", false); set(v) = setFlag("dedHalf", v)

    /** Show the tracking notification as an Android 16 Live Update (status-bar chip / Live Alerts). */
    var liveUpdates: Boolean get() = flag("liveUpdates"); set(v) = setFlag("liveUpdates", v)

    /** Sound + vibration when IN / OUT is recorded. */
    var punchSound: Boolean
        get() = prefs.getBoolean("punchSound", true)
        set(v) = prefs.edit().putBoolean("punchSound", v).apply()

    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) = prefs.edit().putBoolean("onboarded", v).apply()

    var presence: Presence
        get() = runCatching { Presence.valueOf(prefs.getString("presence", "UNKNOWN")!!) }
            .getOrDefault(Presence.UNKNOWN)
        set(v) = prefs.edit().putString("presence", v.name).apply()

    var lunch: LunchState
        get() = LunchState(prefs.getBoolean("lunchActive", false), prefs.getLong("lunchStart", 0L))
        set(v) = prefs.edit().putBoolean("lunchActive", v.active).putLong("lunchStart", v.startedAtMs).apply()
}
