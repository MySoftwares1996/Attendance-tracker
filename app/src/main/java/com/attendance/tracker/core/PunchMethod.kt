package com.attendance.tracker.core

/**
 * How an IN / OUT was found, read back from the note written when it was recorded.
 * Used by the detection report so each punch says why it has the time it has.
 */
object PunchMethod {
    enum class Quality { GOOD, FAIR, WEAK, MANUAL }

    enum class Kind(val label: String, val quality: Quality) {
        GATE("Gate crossed", Quality.GOOD),
        PATH("Timed from your path", Quality.GOOD),
        BOUNDARY("Crossed the boundary", Quality.GOOD),
        SUSTAINED("Held position several minutes", Quality.FAIR),
        ALREADY_INSIDE("Already inside when tracking started", Quality.FAIR),
        GAP("Found after a gap in location", Quality.WEAK),
        WEAK_GPS("Weak GPS, last good reading", Quality.WEAK),
        MANUAL("Added by hand", Quality.MANUAL),
    }

    data class Info(
        val kind: Kind,
        val gate: String?,
        val edited: Boolean,
        /** Minutes between the real crossing and when the phone noticed it (null if under 20 s). */
        val noticedLateMin: Int?,
        val accuracyM: Int?,
    ) {
        /** Quality after accuracy is taken into account: a "good" method with poor GPS is only fair. */
        val quality: Quality get() = when {
            kind.quality == Quality.MANUAL || edited -> Quality.MANUAL
            kind.quality == Quality.GOOD && (accuracyM ?: 0) > POOR_ACC_M -> Quality.FAIR
            else -> kind.quality
        }

        /** One line for the report, e.g. "Main gate · ±8 m". */
        val detail: String get() = buildList {
            gate?.let { add(it) }
            accuracyM?.let { add("±$it m") }
            noticedLateMin?.takeIf { it > 0 }?.let { add("noticed $it min later") }
            if (edited) add("time edited")
        }.joinToString(" · ")
    }

    const val MANUAL_PREFIX = "Manual · "
    const val POOR_ACC_M = 35

    private val gateRe = Regex("via (.+?)( \\(|$| ·)")
    private val lateRe = Regex("\\(\\+(\\d+) (min|s)\\)")

    fun of(detail: String, accuracyM: Float? = null): Info {
        val kind = when {
            detail.startsWith(MANUAL_PREFIX) || detail.startsWith("Manual") -> Kind.MANUAL
            "GPS was weak" in detail -> Kind.WEAK_GPS
            "confirmed by your position" in detail -> Kind.SUSTAINED
            "already inside when tracking started" in detail -> Kind.ALREADY_INSIDE
            "without location" in detail || "time approximate" in detail -> Kind.GAP
            "(gate time)" in detail -> Kind.GATE
            "from your path" in detail -> Kind.PATH
            gateRe.containsMatchIn(detail) -> Kind.GATE
            else -> Kind.BOUNDARY
        }
        val gate = if (kind == Kind.MANUAL) null else gateRe.find(detail)?.groupValues?.get(1)
        val late = lateRe.find(detail)?.let { m -> if (m.groupValues[2] == "min") m.groupValues[1].toInt() else 0 }
        return Info(kind, gate, "Edited from" in detail, late, if (kind == Kind.MANUAL) null else accuracyM?.toInt())
    }

    /** Overall verdict for a day's punches: share recorded automatically and the weakest quality seen. */
    data class Summary(val auto: Int, val total: Int, val weak: Int) {
        val label: String get() = when {
            total == 0 -> "No punches"
            weak > 0 -> "Check $weak"
            auto == total -> "Good"
            else -> "Partly by hand"
        }
    }

    fun summary(infos: List<Info>): Summary =
        Summary(infos.count { it.quality != Quality.MANUAL }, infos.size, infos.count { it.quality == Quality.WEAK })
}
