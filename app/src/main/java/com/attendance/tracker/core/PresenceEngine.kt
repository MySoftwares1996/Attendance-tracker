package com.attendance.tracker.core

/**
 * Decides whether the user is INSIDE or OUTSIDE the office premises from a
 * stream of location fixes. Accuracy rules:
 *
 *  1. Reject untrustworthy fixes: mock locations, stale fixes, fixes whose
 *     accuracy radius is larger than the configured limit, and impossible
 *     jumps (teleporting faster than [MAX_SPEED_MPS]).
 *  2. A fix only counts as INSIDE if its whole accuracy circle is inside the
 *     office radius, and as OUTSIDE only if its whole accuracy circle is
 *     outside. Fixes on the boundary are "ambiguous" and never change state.
 *  3. State only flips after [AccuracyConfig.confirmSamples] consecutive
 *     confident fixes agree (hysteresis against GPS jitter).
 *  4. The transition time is the time of the FIRST fix of the confirming
 *     run, refined by the gate: arriving = first moment seen at the gate,
 *     leaving = last moment seen at the gate. The punch records which gate.
 *  5. If there was a gap in readings before the transition (phone asleep,
 *     app killed), the transition reports it so the punch is not presented
 *     as more precise than it is.
 */
class PresenceEngine(initial: Presence = Presence.UNKNOWN) {

    sealed class Result {
        data class Rejected(val reason: String) : Result()
        data class Accepted(
            val zone: Zone,
            val distanceM: Double,
            /** Metres from the office boundary: negative inside, positive outside. */
            val edgeDistanceM: Double,
            val nearGate: Gate?,
            val transition: Transition?,
        ) : Result()
    }

    enum class Zone { INSIDE, OUTSIDE, AMBIGUOUS }

    data class Transition(
        val from: Presence,
        val to: Presence,
        val atMs: Long,
        val gate: Gate?,
        /** Seconds without any accepted reading just before the change (0 = continuous). */
        val gapBeforeSec: Long = 0,
        /** True when [atMs] came from the gate crossing rather than the first confirming fix. */
        val timedByGate: Boolean = false,
        /** No reading landed at the gate; it was worked out from the path across the boundary. */
        val gateFromPath: Boolean = false,
        /** Readings were missing around the crossing; [atMs] was estimated from the path at walking pace. */
        val timedByPath: Boolean = false,
        /** Confirmed because your position stayed on the other side for several minutes (weak GPS). */
        val bySustained: Boolean = false,
        /** Confirmed from coarse (network) readings far from the office; timed at your last good reading inside. */
        val byCoarse: Boolean = false,
    )

    var presence: Presence = initial
        private set

    /** When the last IN / OUT was stamped: the next one is never stamped earlier than this. */
    private var lastTransitionMs = Long.MIN_VALUE

    /** A punch time that never runs backwards past the previous punch, and never into the future of [sampleMs]. */
    private fun stamp(at: Long, sampleMs: Long): Long {
        val v = maxOf(at, minOf(lastTransitionMs, sampleMs))
        lastTransitionMs = v
        return v
    }

    private var candidate: Presence? = null
    private var candidateCount = 0
    private var candidateSinceMs = 0L
    private var lastAccepted: LocationSample? = null
    private var consecutiveJumpRejects = 0
    private var lastGate: Gate? = null
    private var lastGateMs = 0L
    private var gateVisitStartMs = 0L
    /** Same, but only readings whose centre is inside the gate's own radius (no accuracy allowance): the true time at the gate. */
    private var lastGateCoreMs = 0L
    private var gateCoreVisitStartMs = 0L
    private var lastCoreGateId: String? = null
    private var candidatePrevMs = 0L
    /** Readings just before and at the start of a possible crossing (to find the gate from the path). */
    private var candidatePrevSample: LocationSample? = null
    private var candidateFirstSample: LocationSample? = null

    /** True while a possible in/out change is waiting for confirmation (poll faster). */
    val hasPendingChange: Boolean get() = candidate != null

    // Coarse-but-far readings while you're marked inside.
    private var coarseFarCount = 0
    private var coarseFirstMs = 0L

    /**
     * OUT from coarse readings: two readings (a minute apart) whose whole accuracy circle is at least
     * [COARSE_MARGIN_M] outside the office, or one that's more than [COARSE_FAR_M] away.
     * Timed at your last good reading in the office (when good GPS stopped is when you left).
     */
    private fun coarseOut(s: LocationSample, office: OfficeConfig): Result? {
        if (presence != Presence.INSIDE || s.accuracyM <= 0f || s.accuracyM > COARSE_MAX_ACC_M) return null
        val edge = office.edgeDistanceM(s.lat, s.lng)
        val clear = edge - s.accuracyM
        if (clear < COARSE_MARGIN_M) { coarseFarCount = 0; return null }
        if (coarseFarCount == 0) coarseFirstMs = s.timeMs
        coarseFarCount++
        val confirmed = clear >= COARSE_FAR_M || (coarseFarCount >= 2 && s.timeMs - coarseFirstMs >= 60_000L)
        if (!confirmed) return Result.Accepted(Zone.OUTSIDE, GeoMath.distanceM(s.lat, s.lng, office.lat, office.lng), edge, null, null)
        val last = lastAccepted
        // Only back-date to the last good reading if it was recent; after a long silence it says nothing about when you left.
        val at = stamp(last?.timeMs?.takeIf { it <= coarseFirstMs && coarseFirstMs - it <= COARSE_BACKDATE_MAX_MS } ?: coarseFirstMs, s.timeMs)
        val t = Transition(presence, Presence.OUTSIDE, at, null, ((coarseFirstMs - at) / 1000).coerceAtLeast(0), byCoarse = true)
        presence = Presence.OUTSIDE
        candidate = null; candidateCount = 0; lastGate = null
        sustainDir = null; sustainCount = 0; coarseFarCount = 0
        return Result.Accepted(Zone.OUTSIDE, GeoMath.distanceM(s.lat, s.lng, office.lat, office.lng), edge, null, t)
    }

    // Sustained-position rule: the centre of each reading keeps falling on the other side.
    private var sustainDir: Presence? = null
    private var sustainSinceMs = 0L
    private var sustainCount = 0

    fun reset(p: Presence) {
        lastTransitionMs = Long.MIN_VALUE
        sustainDir = null; sustainSinceMs = 0L; sustainCount = 0
        presence = p
        candidate = null
        candidateCount = 0
        lastAccepted = null
        consecutiveJumpRejects = 0
        lastGate = null
    }

    /**
     */
    fun process(s: LocationSample, office: OfficeConfig?, cfg: AccuracyConfig, nowMs: Long): Result {
        if (office == null) return Result.Rejected("Office location not configured")
        if (cfg.rejectMock && s.isMock) return Result.Rejected("Mock (fake) location detected")
        if (nowMs - s.timeMs > cfg.maxFixAgeSec * 1000L) return Result.Rejected("Stale location fix")
        if (s.accuracyM <= 0f || s.accuracyM > cfg.maxAccuracyM) {
            // Coarse (network / cell) reading. Never enough for an IN — but if even its whole uncertainty
            // circle is far from the office, you have clearly left (e.g. ±318 m but 3 km away at home).
            coarseOut(s, office)?.let { return it }
            return Result.Rejected("Low GPS accuracy (±${s.accuracyM.toInt()} m)")
        }

        lastAccepted?.let { prev ->
            val dtSec = (s.timeMs - prev.timeMs) / 1000.0
            if (dtSec > 0) {
                val d = GeoMath.distanceM(prev.lat, prev.lng, s.lat, s.lng)
                val excess = d - s.accuracyM - prev.accuracyM
                if (excess > 0 && excess / dtSec > MAX_SPEED_MPS) {
                    consecutiveJumpRejects++
                    // If many consecutive fixes disagree with the previous one,
                    // the previous fix was the outlier: accept and re-anchor.
                    if (consecutiveJumpRejects < 3) return Result.Rejected("Unrealistic location jump")
                }
            }
        }
        consecutiveJumpRejects = 0
        coarseFarCount = 0
        val prevSample = lastAccepted
        val prevAcceptedMs = lastAccepted?.timeMs ?: s.timeMs
        lastAccepted = s

        val gate = office.gates
            .map { it to GeoMath.distanceM(s.lat, s.lng, it.lat, it.lng) }
            .filter { (g, d) -> d <= g.radiusM + s.accuracyM }
            .minByOrNull { it.second }?.first
        if (gate != null) {
            if (gate.id != lastGate?.id || s.timeMs - lastGateMs > GATE_VISIT_BREAK_MS) gateVisitStartMs = s.timeMs
            lastGate = gate; lastGateMs = s.timeMs
            if (GeoMath.distanceM(s.lat, s.lng, gate.lat, gate.lng) <= gate.radiusM) {
                if (gate.id != lastCoreGateId || s.timeMs - lastGateCoreMs > GATE_VISIT_BREAK_MS) gateCoreVisitStartMs = s.timeMs
                lastCoreGateId = gate.id; lastGateCoreMs = s.timeMs
            }
        }

        val d = GeoMath.distanceM(s.lat, s.lng, office.lat, office.lng)
        val edge = office.edgeDistanceM(s.lat, s.lng)
        // The whole accuracy circle must be on one side of the (circle or drawn) boundary.
        // Phone GPS next to buildings often drifts 10-20 m while still reporting ±5 m, so a reading never counts as
        // clearly on one side unless it is at least MIN_EFFECTIVE_ACC_M from the boundary, whatever accuracy it claims.
        val effAcc = maxOf(s.accuracyM, MIN_EFFECTIVE_ACC_M)
        var zone = when {
            edge + effAcc <= 0 -> Zone.INSIDE
            edge - effAcc > 0 -> Zone.OUTSIDE
            else -> Zone.AMBIGUOUS
        }
        // A good reading well outside the boundary while you're marked inside is a real exit — no need to wait for
        // more readings (after the phone froze the app you may only get one or two fixes, already far away).
        // Timed from the last reading inside plus the time it takes to travel that far, never before that reading.
        if (presence == Presence.INSIDE && edge - s.accuracyM >= FAR_OUT_M) {
            val travelMs = (edge / TRAVEL_MPS * 1000).toLong()
            val lastInside = prevSample?.takeIf { office.edgeDistanceM(it.lat, it.lng) <= 0 }?.timeMs
            val at = stamp(maxOf(lastInside ?: Long.MIN_VALUE, s.timeMs - travelMs).coerceAtMost(s.timeMs), s.timeMs)
            val t = Transition(presence, Presence.OUTSIDE, at, null, ((s.timeMs - at) / 1000).coerceAtLeast(0))
            presence = Presence.OUTSIDE
            candidate = null; candidateCount = 0; lastGate = null
            sustainDir = null; sustainCount = 0; coarseFarCount = 0
            return Result.Accepted(Zone.OUTSIDE, d, edge, gate, t)
        }
        // Walked through a gate just now: strong evidence of a real crossing.
        val viaGate = lastGate != null && s.timeMs - lastGateMs <= GATE_FAST_MS
        // Leaving without passing a gate needs a clear reading: ±20 m or better, or well outside
        // the boundary. Weak indoor GPS (e.g. ±32 m just after the phone wakes) can't punch you OUT.
        if (zone == Zone.OUTSIDE && presence == Presence.INSIDE && !viaGate &&
            s.accuracyM > STRICT_OUT_ACC_M && edge - s.accuracyM < STRICT_OUT_MARGIN_M
        ) zone = Zone.AMBIGUOUS

        val zonePresence = when (zone) {
            Zone.INSIDE -> Presence.INSIDE
            Zone.OUTSIDE -> Presence.OUTSIDE
            Zone.AMBIGUOUS -> null
        }
        var transition: Transition? = null
        if (zonePresence != null) {
            if (zonePresence == presence) {
                candidate = null; candidateCount = 0
            } else {
                if (zonePresence == candidate) {
                    candidateCount++
                } else {
                    candidate = zonePresence; candidateCount = 1; candidateSinceMs = s.timeMs
                    candidatePrevMs = prevAcceptedMs
                    candidatePrevSample = prevSample; candidateFirstSample = s
                }
                // Right after a gate crossing, fewer readings are needed (punch at the gate, not later).
                val needed = if (viaGate) minOf(cfg.confirmSamples, 2) else cfg.confirmSamples
                // An exit must also last: drift puts you "outside" for a few seconds; a real exit keeps going.
                val dwellOk = zonePresence != Presence.OUTSIDE || s.timeMs - candidateSinceMs >= OUT_DWELL_MS
                if (candidateCount >= needed.coerceAtLeast(1) && dwellOk) {
                    val seenGate = lastGate?.takeIf { s.timeMs - lastGateMs <= GATE_WINDOW_MS }
                    // Moving fast (e.g. by vehicle) no reading may land inside the gate circle:
                    // take the gate your path crossed, between the last reading before and the first after.
                    val pathGate = if (seenGate == null) gateOnPath(office.gates, candidatePrevSample, candidateFirstSample) else null
                    val usedGate = seenGate ?: pathGate
                    var at = candidateSinceMs
                    var byGate = false
                    if (usedGate != null) {
                        if (zonePresence == Presence.INSIDE) {
                            // Arrived: the moment you first reached the gate.
                            // Prefer the moment you were really at the gate (its own radius) over the looser "seen near it".
                            val arrive = gateCoreVisitStartMs.takeIf { it > 0 && lastCoreGateId == usedGate.id && it <= candidateSinceMs && candidateSinceMs - it <= GATE_TIME_WINDOW_MS }
                                ?: gateVisitStartMs
                            if (arrive <= candidateSinceMs && candidateSinceMs - arrive <= GATE_TIME_WINDOW_MS) {
                                at = arrive; byGate = true
                            }
                        } else {
                            // Left: the last moment you were at the gate.
                            val left = lastGateCoreMs.takeIf { it > 0 && lastCoreGateId == usedGate.id && it <= candidateSinceMs && candidateSinceMs - it <= GATE_TIME_WINDOW_MS }
                                ?: lastGateMs
                            if (left <= candidateSinceMs && candidateSinceMs - left <= GATE_TIME_WINDOW_MS) {
                                at = left; byGate = true
                            }
                        }
                    }
                    // Readings missing around the crossing (weak GPS indoors, phone asleep): don't stamp the punch
                    // with the late reading. Estimate when you crossed from the path at walking pace:
                    //  IN  = last reading outside + time to walk from there to the gate / boundary,
                    //  OUT = first reading outside − time to walk there from the gate / boundary.
                    var byPath = false
                    val before = candidatePrevSample; val after = candidateFirstSample
                    if (!byGate && before != null && after != null && after.timeMs - before.timeMs >= PATH_TIME_MIN_GAP_MS) {
                        fun distToCrossing(p: LocationSample): Double = usedGate?.let { GeoMath.distanceM(p.lat, p.lng, it.lat, it.lng) }
                            ?: office.nearestOnBoundary(p.lat, p.lng).second
                        if (zonePresence == Presence.INSIDE) {
                            val d = distToCrossing(before)
                            if (office.edgeDistanceM(before.lat, before.lng) > 0 && d <= PATH_TIME_MAX_M) {
                                at = minOf(candidateSinceMs, before.timeMs + (d / WALK_MPS * 1000).toLong()); byPath = true
                            }
                        } else {
                            val d = distToCrossing(after)
                            if (d <= PATH_TIME_MAX_M) {
                                at = maxOf(before.timeMs, after.timeMs - (d / WALK_MPS * 1000).toLong()); byPath = true
                            }
                        }
                    }
                    val gap = ((candidateSinceMs - candidatePrevMs) / 1000).coerceAtLeast(0)
                    at = stamp(at, s.timeMs)
                    transition = Transition(presence, zonePresence, at, usedGate, gap, byGate, gateFromPath = pathGate != null, timedByPath = byPath)
                    presence = zonePresence
                    candidate = null; candidateCount = 0
                    lastGate = null
                }
            }
        }
        // Weak GPS near the building may never give one clear reading. If the centre of every reading
        // stays on the other side for several minutes, that's a real change: confirm it, timed at the
        // first such reading. (A single weak reading, or a few within a minute, never does this.)
        val centreDir = when { edge > 0 -> Presence.OUTSIDE; edge < 0 -> Presence.INSIDE; else -> null }
        if (transition != null || centreDir == null || centreDir == presence) {
            sustainDir = null; sustainCount = 0
        } else {
            if (sustainDir != centreDir) { sustainDir = centreDir; sustainSinceMs = s.timeMs; sustainCount = 0 }
            sustainCount++
            val (needCount, needMs) = if (centreDir == Presence.OUTSIDE) SUSTAIN_OUT_READINGS to SUSTAIN_OUT_MS else SUSTAIN_IN_READINGS to SUSTAIN_IN_MS
            if (sustainCount >= needCount && s.timeMs - sustainSinceMs >= needMs && !(centreDir == Presence.OUTSIDE && presence != Presence.INSIDE)) {
                transition = Transition(presence, centreDir, stamp(sustainSinceMs, s.timeMs), null, 0, false, bySustained = true)
                presence = centreDir
                candidate = null; candidateCount = 0; lastGate = null
                sustainDir = null; sustainCount = 0
            }
        }
        return Result.Accepted(zone, d, edge, gate, transition)
    }

    /** The gate closest to the straight path from [a] to [b], if within [PATH_GATE_M]. */
    private fun gateOnPath(gates: List<Gate>, a: LocationSample?, b: LocationSample?): Gate? {
        if (a == null || b == null || gates.isEmpty()) return null
        return gates.map { g ->
            // Local flat projection around the gate, in metres.
            val k = 111_195.0; val kx = k * kotlin.math.cos(Math.toRadians(g.lat))
            val ax = (a.lng - g.lng) * kx; val ay = (a.lat - g.lat) * k
            val bx = (b.lng - g.lng) * kx; val by = (b.lat - g.lat) * k
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            g to kotlin.math.hypot(ax + t * dx, ay + t * dy)
        }.filter { (g, d) -> d <= maxOf(PATH_GATE_M, g.radiusM * 2) }.minByOrNull { it.second }?.first
    }

    companion object {
        /** A gate this close to your path across the boundary is taken as the one you used. */
        const val PATH_GATE_M = 60.0
        /** Walking pace used to estimate a crossing time from the path (m/s). */
        const val WALK_MPS = 1.4
        /** Coarse readings up to this accuracy can prove you've left… */
        const val COARSE_MAX_ACC_M = 2_000f
        /** …when their whole circle is at least this far outside the office (two readings a minute apart)… */
        const val COARSE_MARGIN_M = 300.0
        /** …or at once when it's this far away. */
        const val COARSE_FAR_M = 1_500.0
        /** An accurate reading whose whole circle is at least this far outside punches OUT at once. */
        const val FAR_OUT_M = 300.0
        /** A reading counts as clearly inside / outside only beyond this distance from the boundary, even if its accuracy is better. */
        const val MIN_EFFECTIVE_ACC_M = 12f
        /** The readings that confirm an exit must span at least this long. */
        const val OUT_DWELL_MS = 15_000L
        /** Assumed speed when estimating when you crossed the boundary from a far-away reading (m/s, ~22 km/h). */
        const val TRAVEL_MPS = 6.0
        /** The OUT is timed at the last good reading only if that was at most this long before the first coarse one. */
        const val COARSE_BACKDATE_MAX_MS = 90 * 60_000L
        /** Sustained OUT: centre outside on this many readings spanning at least this long. */
        const val SUSTAIN_OUT_READINGS = 4
        const val SUSTAIN_OUT_MS = 6 * 60_000L
        /** Sustained IN: centre inside on this many readings spanning at least this long. */
        const val SUSTAIN_IN_READINGS = 3
        const val SUSTAIN_IN_MS = 4 * 60_000L
        /** Only estimate from the path when the reading was this close to the gate / boundary… */
        const val PATH_TIME_MAX_M = 300.0
        /** …and readings were missing for at least this long around the crossing. */
        const val PATH_TIME_MIN_GAP_MS = 2 * 60_000L
        /** OUT without a gate: reading at least this accurate… */
        const val STRICT_OUT_ACC_M = 20f
        /** …or its whole accuracy circle at least this far outside the boundary. */
        const val STRICT_OUT_MARGIN_M = 40.0
        /** ~216 km/h: anything faster between two fixes is a GPS glitch. */
        const val MAX_SPEED_MPS = 60.0
        /** A gate visit within this window before a transition is attributed to it. */
        const val GATE_WINDOW_MS = 10 * 60 * 1000L
        /** A gate visit this recent lets a crossing confirm quickly. */
        const val GATE_FAST_MS = 90 * 1000L
        /** Gate time refines the punch only if the crossing was this recent. */
        const val GATE_TIME_WINDOW_MS = 3 * 60 * 1000L
        /** Away from a gate this long = a new visit. */
        const val GATE_VISIT_BREAK_MS = 2 * 60 * 1000L
    }
}
