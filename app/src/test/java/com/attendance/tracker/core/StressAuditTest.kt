package com.attendance.tracker.core

import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.Random

/**
 * Large-scale randomised checks of the pure logic with realistic dummy data (every check runs on
 * thousands of generated cases). Each check records the first few counter-examples, so one run lists everything wrong.
 * The normal build runs a 3,000-case version of each check; the "Stress audit" workflow runs 100,000 cases.
 */
class StressAuditTest {
    private val on = true
    private val n get() = (System.getenv("STRESS_N")?.toIntOrNull() ?: 3_000)

    private class Findings(val name: String) {
        val list = mutableListOf<String>(); var count = 0
        fun add(msg: () -> String) { count++; if (list.size < 5) list += msg() }
        fun done() { if (count > 0) fail("$name: $count violations. First: ${list.joinToString(" || ")}") }
    }

    private fun rnd(seed: Long) = Random(seed)
    private fun Random.range(a: Long, b: Long) = a + (nextDouble() * (b - a)).toLong()
    private fun Random.range(a: Int, b: Int) = a + nextInt(b - a)
    private fun Random.range(a: Double, b: Double) = a + nextDouble() * (b - a)

    private val dayStart = 1_800_000_000_000L

    // ───────────── worked time ─────────────

    @Test fun workedTime_wellFormedStaysAddUpExactly() {
        assumeTrue(on); val f = Findings("workedTime exact"); val r = rnd(1)
        repeat(n) { i ->
            val pairs = r.range(0, 9)
            var t = dayStart + r.range(0L, 6 * 3_600_000L)
            val punches = mutableListOf<WorkedTime.Punch>(); var expect = 0L
            repeat(pairs) { val a = t; val b = a + r.range(1_000L, 4 * 3_600_000L); punches += WorkedTime.Punch(a, true); punches += WorkedTime.Punch(b, false); expect += b - a; t = b + r.range(1_000L, 3_600_000L) }
            punches.shuffle(r)
            val got = WorkedTime.workedSec(punches, t + 10_000_000L)
            if (got != expect / 1000) f.add { "case $i expected ${expect / 1000} got $got punches=$punches" }
        }
        f.done()
    }

    @Test fun workedTime_garbageNeverNegativeNeverOverSpanAndOrderFree() {
        assumeTrue(on); val f = Findings("workedTime garbage"); val r = rnd(2)
        repeat(n) { i ->
            val k = r.range(0, 14)
            val punches = List(k) { WorkedTime.Punch(dayStart + r.range(0L, 86_400_000L), r.nextBoolean()) }
            val close = dayStart + 86_400_000L + r.range(0L, 3_600_000L)
            val a = WorkedTime.workedSec(punches, close)
            val b = WorkedTime.workedSec(punches.shuffled(r), close)
            val span = if (punches.isEmpty()) 0L else (close - punches.minOf { it.timeMs }) / 1000
            if (a < 0 || a > span) f.add { "case $i worked=$a span=$span $punches" }
            if (a != b) f.add { "case $i order matters $a vs $b $punches" }
        }
        f.done()
    }

    @Test fun netAndLiveNet_stayInBounds() {
        assumeTrue(on); val f = Findings("net bounds"); val r = rnd(3)
        repeat(n) { i ->
            val office = r.range(0L, 16 * 3600L); val duty = r.range(0L, 4 * 3600L)
            val lunch = r.range(0L, 3 * 3600L); val allow = r.range(0L, 2 * 3600L); val target = r.range(0L, 12 * 3600L)
            val net = WorkedTime.netSec(office, duty, lunch, allow)
            val gross = office + duty
            if (net < 0 || net > gross) f.add { "case $i net=$net gross=$gross" }
            if (WorkedTime.netSec(office + 60, duty, lunch, allow) < net) f.add { "case $i net falls as office grows" }
            if (WorkedTime.netSec(office, duty, lunch, allow + 60) > net) f.add { "case $i net rises as allowance grows" }
            for (dn in listOf(false, true)) {
                val live = WorkedTime.liveNetSec(office, duty, lunch, allow, target, dn)
                if (live < 0 || live < net || live > maxOf(gross, net)) f.add { "case $i live=$live net=$net gross=$gross dn=$dn" }
            }
            val ot = WorkedTime.overtimeSec(net, target)
            if (ot < 0 || (net <= target && ot != 0L) || (net > target && ot != net - target)) f.add { "case $i overtime $ot net=$net target=$target" }
        }
        f.done()
    }

    // ───────────── timeline ─────────────

    @Test fun timeline_segmentsAreContiguousAndCoverTheDay() {
        assumeTrue(on); val f = Findings("timeline"); val r = rnd(4)
        val evs = DayTimeline.Ev.values()
        repeat(n) { i ->
            val k = r.range(0, 16)
            val events = List(k) { DayTimeline.Event(dayStart + r.range(0L, 86_400_000L), evs[r.nextInt(evs.size)]) }
            val until = dayStart + 86_400_000L + r.range(0L, 1_000_000L)
            val segs = DayTimeline.segments(events, until)
            val hasStart = events.any { it.ev == DayTimeline.Ev.IN || it.ev == DayTimeline.Ev.DUTY_START }
            if (!hasStart) { if (segs.isNotEmpty()) f.add { "case $i segments without a start" }; return@repeat }
            val first = events.filter { it.ev == DayTimeline.Ev.IN || it.ev == DayTimeline.Ev.DUTY_START }.minOf { it.timeMs }
            if (segs.isEmpty()) { f.add { "case $i no segments $events" }; return@repeat }
            if (segs.first().startMs != first) f.add { "case $i starts ${segs.first().startMs} expected $first" }
            if (segs.last().endMs != until) f.add { "case $i ends ${segs.last().endMs} expected $until" }
            segs.zipWithNext().forEach { (a, b) ->
                if (a.endMs != b.startMs) f.add { "case $i gap/overlap $a $b" }
                if (a.kind == b.kind) f.add { "case $i unmerged $a $b" }
            }
            if (segs.any { it.endMs <= it.startMs }) f.add { "case $i empty or reversed segment" }
            val brk = DayTimeline.breakSec(events, segs)
            val total = segs.sumOf { it.seconds }
            if (brk < 0 || brk > total) f.add { "case $i break=$brk total=$total" }
        }
        f.done()
    }

    // ───────────── pay ─────────────

    private fun randomRules(r: Random) = SalaryRules(
        monthlyGross = if (r.nextInt(20) == 0) 0.0 else r.range(8_000.0, 600_000.0),
        basicPercent = r.range(20.0, 100.0), overtimeRatePerHour = if (r.nextBoolean()) 0.0 else r.range(0.0, 2_000.0),
        pfEnabled = r.nextBoolean(), pfPercent = r.range(0.0, 20.0), pfCapOn = r.nextBoolean(), pfCapBasic = if (r.nextBoolean()) 15_000.0 else 25_000.0,
        employerPfInSalary = r.nextBoolean(), employerPfPercent = r.range(0.0, 20.0),
        esiEnabled = r.nextBoolean(), professionalTax = if (r.nextBoolean()) 200.0 else 0.0,
        insurance = if (r.nextBoolean()) r.range(0.0, 5_000.0) else 0.0, tds = if (r.nextBoolean()) r.range(0.0, 20_000.0) else 0.0,
        loanEmi = if (r.nextBoolean()) r.range(0.0, 20_000.0) else 0.0,
        dayBasis = listOf("working", "calendar", "26", "30")[r.nextInt(4)],
        gratuityInCtc = r.nextBoolean(), autoTds = r.nextBoolean(), deductAbsent = r.nextInt(5) != 0, deductHalfDay = r.nextInt(5) != 0,
        otherDeductions = if (r.nextBoolean()) listOf("Canteen" to r.range(0.0, 3_000.0)) else emptyList(),
        otherEarnings = if (r.nextBoolean()) listOf("Bonus" to r.range(0.0, 30_000.0)) else emptyList(),
    )

    @Test fun payslip_isFiniteConsistentAndMonotone() {
        assumeTrue(on); val f = Findings("payslip"); val r = rnd(5)
        repeat(n) { i ->
            val rules = randomRules(r)
            val wd = r.range(18, 27); val cal = r.range(28, 32)
            val absent = r.range(0, wd + 1); val half = r.range(0, 4); val ot = r.range(0L, 80 * 3600L)
            val p = PayCalculator.payslip(rules, wd, ot, absent, half, cal, 2025)
            val lines = p.earnings + p.deductions
            if (lines.any { !it.amount.isFinite() || it.amount < 0 }) f.add { "case $i bad line $lines" }
            if (!p.net.isFinite()) f.add { "case $i net not finite" }
            if (Math.abs(p.net - (p.gross - p.totalDeductions)) > 1e-6) f.add { "case $i net mismatch" }
            val lop = p.deductions.filter { it.label.startsWith("Loss of pay") }.sumOf { it.amount }
            if (lop > PayCalculator.lopBase(rules) + 0.02) f.add { "case $i loss of pay ${"%.2f".format(lop)} exceeds payable ${"%.2f".format(PayCalculator.lopBase(rules))} absent=$absent half=$half wd=$wd basis=${rules.dayBasis} cal=$cal" }
            val p2 = PayCalculator.payslip(rules, wd, ot, absent + 1, half, cal, 2025)
            if (p2.net > p.net + 0.02 + (if (rules.autoTds) 1.0 else 0.0)) f.add { "case $i more absence raised net ${p.net} -> ${p2.net}" }
            if (rules.esiEnabled && rules.monthlyGross > rules.esiGrossLimit && p.deductions.any { it.label == "ESI" }) f.add { "case $i ESI above limit" }
            if (!rules.pfEnabled && p.deductions.any { it.label.startsWith("Provident") || it.label.startsWith("Employer PF") }) f.add { "case $i PF while off" }
        }
        f.done()
    }

    @Test fun incomeTax_isMonotoneAndBounded() {
        assumeTrue(on); val f = Findings("income tax"); val r = rnd(6)
        repeat(n) { i ->
            val s = r.range(0.0, 8_000_000.0)
            val t = PayCalculator.annualTaxNewRegime(s)
            if (!t.isFinite() || t < 0 || t > s) f.add { "case $i salary=$s tax=$t" }
            val t2 = PayCalculator.annualTaxNewRegime(s + 1_000.0)
            if (t2 + 1e-6 < t) f.add { "case $i tax drops as salary rises $s: $t -> $t2" }
            if (t2 - t > 1_000.0 * 1.04 + 1.0) f.add { "case $i tax jumps $s: $t -> $t2" }
        }
        f.done()
    }

    // ───────────── geometry ─────────────

    private fun metresToLat(m: Double) = m / 111_195.0

    @Test fun geometry_signAndDistanceAgreeWithAnIndependentCheck() {
        assumeTrue(on); val f = Findings("geometry"); val r = rnd(7)
        val lat0 = 12.97; val lng0 = 77.59; val kx = 111_195.0 * Math.cos(Math.toRadians(lat0))
        repeat(n / 10) { i ->
            val corners = r.range(3, 10); val base = r.range(30.0, 400.0)
            val angles = List(corners) { r.range(0.0, 2 * Math.PI) }.sorted()
            val pm = angles.map { a -> val rad = base * r.range(0.5, 1.2); (rad * Math.cos(a)) to (rad * Math.sin(a)) } // (east m, north m)
            val poly = pm.map { (x, y) -> LatLng(lat0 + y / 111_195.0, lng0 + x / kx) }
            val px = r.range(-2 * base, 2 * base); val py = r.range(-2 * base, 2 * base)
            // independent ray cast in metres
            var inside = false
            for (j in pm.indices) { val (x1, y1) = pm[j]; val (x2, y2) = pm[(j + 1) % pm.size]
                if ((y1 > py) != (y2 > py) && px < (x2 - x1) * (py - y1) / (y2 - y1) + x1) inside = !inside }
            val d = GeoMath.signedPolygonDistanceM(lat0 + py / 111_195.0, lng0 + px / kx, poly)
            if (Math.abs(d) > 0.3 && (d < 0) != inside) f.add { "case $i sign wrong d=$d inside=$inside" }
            val (np, nd) = GeoMath.nearestPointOnPolygon(lat0 + py / 111_195.0, lng0 + px / kx, poly)
            if (Math.abs(Math.abs(d) - nd) > 0.05) f.add { "case $i |signed|=${Math.abs(d)} nearest=$nd" }
            val onEdge = Math.abs(GeoMath.signedPolygonDistanceM(np.lat, np.lng, poly))
            if (onEdge > 0.05) f.add { "case $i nearest point is ${onEdge} m off the outline" }
            val c = GeoMath.centroid(poly)
            if (!c.lat.isFinite() || !c.lng.isFinite()) f.add { "case $i centroid not finite" }
            if (GeoMath.areaM2(poly) <= 0.0) f.add { "case $i area not positive" }
        }
        f.done()
    }

    // ───────────── presence engine ─────────────

    @Test fun presenceEngine_longRandomJourneysStayConsistent() {
        assumeTrue(on); val f = Findings("presence engine"); val falsePunch = Findings("presence false punches")
        val sims = (n / 2500).coerceAtLeast(4)
        for (seed in 0 until sims) {
            val r = rnd(1000L + seed)
            val gate = Gate("g", "Main", 12.9716 + metresToLat(0.0), 77.5950 + 80.0 / (111_195.0 * Math.cos(Math.toRadians(12.9716))), 20.0)
            val office = OfficeConfig("HQ", 12.9716, 77.5950, 80.0, listOf(gate))
            val cfg = AccuracyConfig(maxAccuracyM = 35f, confirmSamples = 3)
            val e = PresenceEngine(); var x = 3000.0; var y = 0.0; var t = dayStart
            var targetX = 3000.0; var targetY = 0.0; var steps = 0; var lastAt = Long.MIN_VALUE
            val kx = 111_195.0 * Math.cos(Math.toRadians(12.9716))
            repeat(2500) { s ->
                if (steps-- <= 0) { steps = r.range(5, 60); if (r.nextBoolean()) { targetX = r.range(-30.0, 30.0); targetY = r.range(-30.0, 30.0) } else { val a = r.range(0.0, 6.28); val d = r.range(150.0, 4000.0); targetX = d * Math.cos(a); targetY = d * Math.sin(a) } }
                val dt = if (r.nextInt(25) == 0) r.range(120L, 1800L) else r.range(1L, 12L)
                t += dt * 1000
                val speed = if (r.nextInt(4) == 0) 8.0 else 1.4
                val dx = targetX - x; val dy = targetY - y; val dist = Math.hypot(dx, dy)
                val move = minOf(dist, speed * dt)
                if (dist > 0) { x += dx / dist * move; y += dy / dist * move }
                val sd = r.range(2.0, 18.0)
                val honest = r.nextInt(50) != 0
                var ex = x + r.nextGaussian() * sd; var ey = y + r.nextGaussian() * sd
                if (r.nextInt(100) == 0) { ex += r.range(-3000.0, 3000.0); ey += r.range(-3000.0, 3000.0) }
                val acc = if (honest) (sd * r.range(1.0, 2.0)).toFloat().coerceIn(3f, 80f) else 5f
                val sample = LocationSample(12.9716 + ey / 111_195.0, 77.5950 + ex / kx, acc, t, r.nextInt(200) == 0)
                val before = e.presence
                val res = try { e.process(sample, office, cfg, t + r.range(0L, 4000L)) } catch (ex2: Throwable) { f.add { "seed $seed step $s threw $ex2" }; return@repeat }
                if (res is PresenceEngine.Result.Accepted) {
                    if (!res.distanceM.isFinite() || !res.edgeDistanceM.isFinite()) f.add { "seed $seed step $s non-finite distance" }
                    val tr = res.transition
                    if (tr != null) {
                        if (tr.from != before || tr.to == tr.from || e.presence != tr.to) f.add { "seed $seed step $s bad transition ${tr.from}->${tr.to} engine was $before now ${e.presence}" }
                        if (tr.atMs > sample.timeMs) f.add { "seed $seed step $s punch time ${tr.atMs - sample.timeMs} ms in the future" }
                        if (tr.atMs < lastAt) f.add { "seed $seed step $s punch time goes backwards by ${(lastAt - tr.atMs) / 1000}s" }
                        if (tr.gapBeforeSec < 0) f.add { "seed $seed step $s negative gap" }
                        lastAt = maxOf(lastAt, tr.atMs)
                        val trueEdge = office.edgeDistanceM(12.9716 + y / 111_195.0, 77.5950 + x / kx)
                        if (tr.to == Presence.INSIDE && trueEdge > 60) falsePunch.add { "seed $seed step $s IN while truly ${trueEdge.toInt()} m outside (reading ±${acc.toInt()} honest=$honest)" }
                        if (tr.to == Presence.OUTSIDE && trueEdge < -60) falsePunch.add { "seed $seed step $s OUT while truly ${(-trueEdge).toInt()} m inside (reading ±${acc.toInt()} honest=$honest)" }
                    }
                }
            }
        }
        f.done()
        // Dishonest readings (claimed ±5 m but really 30 m off) can fool any filter; only report when it is common.
        if (falsePunch.count > sims * 6) falsePunch.done()
    }

    // ───────────── text parsers (no input may crash them) ─────────────

    private fun junk(r: Random): String {
        val parts = listOf("12.9716", ",", " ", "77.5946", "https://maps.google.com/?q=", "@", "!3d", "!4d", "geo:", "%2C", "+", "-", "11-Nov-2026", "GS", "XX", "10.08", "21.04",
            "0", "99.99", "<td>", "</tr>", "&nbsp;", "\n", "2027-01-14", "14/01/2027", "Pongal", "29 Feb 2027", "31-02-2026", "\u0000", "💥", "−90.1", "181.0", "LEAVE:CL:H", "·", "")
        return buildString { repeat(r.range(0, 30)) { append(parts[r.nextInt(parts.size)]) } }
    }

    @Test fun parsers_neverThrowOnGarbage() {
        assumeTrue(on); val f = Findings("parsers"); val r = rnd(8)
        repeat(n) { i ->
            val s = junk(r)
            fun <T> t(name: String, b: () -> T) { try { b() } catch (e: Throwable) { f.add { "$name threw $e on [${s.take(120)}]" } } }
            t("MapLinkParser.parse") { MapLinkParser.parse(s) }
            t("MapLinkParser.strict") { MapLinkParser.parse(s, true) }
            t("MapLinkParser.extractUrl") { MapLinkParser.extractUrl(s)?.let { MapLinkParser.isShortLink(it) } }
            t("CompanyReport.parse") { CompanyReport.parse(s) }
            t("Insights.parseHolidays") { Insights.parseHolidays(s) }
            t("LeaveNote.parse") { LeaveNote.parse(s) }
            MapLinkParser.parse(s)?.let { p -> if (p.lat !in -90.0..90.0 || p.lng !in -180.0..180.0) f.add { "parse gave out-of-range ${p} for [$s]" } }
            CompanyReport.parse(s).forEach { row -> if (row.inMin > 24 * 60 + 59 || row.outMin > 24 * 60 + 59 || row.totalMin > 30 * 60) f.add { "report row has impossible time $row from [${s.take(100)}]" } }
        }
        f.done()
    }

    @Test fun simplify_outlineOfRandomDrawingsIsSane() {
        assumeTrue(on); val f = Findings("simplify"); val r = rnd(9)
        repeat(n / 20) { i ->
            val k = r.range(0, 4000)
            val raw = List(k) { Simplify.P(r.range(0.0, 1080.0), r.range(0.0, 1920.0)) }
            val out = try { Simplify.outline(raw, r.range(2.0, 40.0), r.range(3, 16)) } catch (e: Throwable) { f.add { "case $i threw $e" }; return@repeat }
            if (out.isNotEmpty() && out.size < 3) f.add { "case $i returned ${out.size} corners" }
        }
        f.done()
    }

    @Test fun leaveNoteAndLunchLog_roundTripAndStayNonNegative() {
        assumeTrue(on); val f = Findings("leave note and lunch log"); val r = rnd(11)
        val codes = listOf("CL", "SL", "EL", "LOP", "CO")
        val reasons = listOf("", "fever", "family function", "trip · long", "50% done", "a:b", "ñandú 💥", "  spaced  ")
        repeat(n) { i ->
            val code = codes[r.nextInt(codes.size)]; val half = r.nextBoolean(); val reason = reasons[r.nextInt(reasons.size)]
            val p = LeaveNote.parse(LeaveNote.format(code, half, reason))
            if (p == null || p.code != code || p.half != half || p.reason != reason.trim()) f.add { "case $i $code/$half/[$reason] came back as $p" }
            // a sorted log of lunch starts and ends
            var t = dayStart; val log = mutableListOf<Pair<Boolean, Long>>()
            repeat(r.range(0, 8)) { t += r.range(1_000L, 3_600_000L); log += (r.nextBoolean() to t) }
            val total = DayDecisions.lunchLogSec(log, if (r.nextBoolean()) t + r.range(0L, 1_000_000L) else null, t + 5_000_000L, dayStart, dayStart + 86_400_000L)
            if (total < 0 || total > 3 * 86_400L) f.add { "case $i lunch total $total from $log" }
            val short = r.range(-3_600L, 20_000L)
            val perm = DayDecisions.permissionNeededMin(short)
            if (perm < 0 || perm % 30 != 0 || (short > 0 && perm * 60L < short)) f.add { "case $i permission $perm min for short $short s" }
        }
        f.done()
    }

    @Test fun backupCrypto_roundTripsAnyTextAndRejectsWrongPassword() {
        assumeTrue(on); val f = Findings("backup crypto"); val r = rnd(12)
        repeat((n / 5000).coerceAtLeast(3)) { i ->
            val text = buildString { repeat(r.range(0, 3000)) { append(listOf("a", "Z", "0", " ", "\n", "\"", "{", "é", "₹", "💥")[r.nextInt(10)]) } }
            val pw = buildString { repeat(r.range(1, 40)) { append(('!'..'~').toList()[r.nextInt(94)]) } }
            try {
                val enc = BackupCrypto.encrypt(text, pw)
                if (!BackupCrypto.isEncrypted(enc)) f.add { "case $i not recognised as encrypted" }
                if (BackupCrypto.decrypt(enc, pw) != text) f.add { "case $i round trip changed the text" }
                val wrong = try { BackupCrypto.decrypt(enc, pw + "x"); "accepted" } catch (e: IllegalStateException) { e.message } catch (e: Throwable) { "threw $e" }
                if (wrong != BackupCrypto.WRONG_PASSWORD) f.add { "case $i wrong password gave: $wrong" }
            } catch (e: Throwable) { f.add { "case $i threw $e" } }
        }
        f.done()
    }

    @Test fun insights_streaksAndCommuteStayConsistent() {
        assumeTrue(on); val f = Findings("insights"); val r = rnd(10)
        repeat(n) { i ->
            val days = List(r.range(0, 400)) { when (r.nextInt(5)) { 0 -> null; 1 -> false; else -> true } }
            val (cur, best) = Insights.streaks(days)
            if (cur < 0 || cur > best || best > days.count { it == true }) f.add { "case $i current=$cur best=$best" }
            val firstIn = dayStart + r.range(0L, 86_400_000L)
            val left = List(r.range(0, 6)) { firstIn + r.range(-6 * 3_600_000L, 3_600_000L) }
            val c = Insights.commuteMinutes(left, firstIn)
            if (c != null && (c < 1 || c > 180)) f.add { "case $i commute=$c" }
        }
        f.done()
    }
}
