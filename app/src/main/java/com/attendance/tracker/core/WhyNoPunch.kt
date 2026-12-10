package com.attendance.tracker.core

/** Works out, in plain words, why the phone has not recorded a punch. The most likely cause comes first. */
object WhyNoPunch {
    enum class Fix { NONE, LOCATION_PERMISSION, LOCATION_SWITCH, BATTERY, APP_SETTINGS, OFFICE_SETUP }

    data class Reason(val text: String, val fix: Fix = Fix.NONE)

    data class Inputs(
        val officeSet: Boolean,
        val trackingOn: Boolean,
        val userPaused: Boolean,
        val preciseLocation: Boolean,
        val backgroundLocation: Boolean,
        val locationSwitchOn: Boolean,
        val batteryUnrestricted: Boolean,
        /** Minutes since the last good GPS reading, null if none yet. */
        val lastFixAgeMin: Long?,
        val lastReject: String?,
        val presence: Presence,
        /** Metres from the boundary: negative inside, positive outside. */
        val edgeDistanceM: Double?,
    )

    fun reasons(i: Inputs): List<Reason> = buildList {
        if (!i.officeSet) add(Reason("Your office location isn't set up, so there is nothing to cross.", Fix.OFFICE_SETUP))
        if (i.userPaused) add(Reason("Tracking is paused. Turn it back on from Settings."))
        if (!i.preciseLocation) add(Reason("Precise location permission was removed.", Fix.LOCATION_PERMISSION))
        else if (!i.backgroundLocation) add(Reason("Location is not allowed “all the time”, so the phone stops it when the app is closed.", Fix.LOCATION_PERMISSION))
        if (!i.locationSwitchOn) add(Reason("Phone location (GPS) is switched off.", Fix.LOCATION_SWITCH))
        if (!i.batteryUnrestricted) add(Reason("Battery saving can pause the app while the screen is off.", Fix.BATTERY))
        if (i.officeSet && !i.userPaused && !i.trackingOn) add(Reason("The tracker isn't running. Open the app once and it restarts.", Fix.APP_SETTINGS))
        i.lastReject?.let { add(Reason("The latest GPS reading was ignored: $it.")) }
        val age = i.lastFixAgeMin
        if (age == null) add(Reason("No GPS reading has been received yet today."))
        else if (age >= 10) add(Reason("No good GPS reading for $age min. Step outside or near a window and wait a minute."))
        val edge = i.edgeDistanceM
        if (isEmpty() && edge != null) {
            val near = kotlin.math.abs(edge) < 30
            add(Reason(when {
                near -> "You are right at the boundary (${kotlin.math.abs(edge).toInt()} m ${if (edge < 0) "inside" else "outside"}). The punch comes once your whole GPS circle is clearly on one side, usually within a minute or two."
                i.presence == Presence.INSIDE && edge < 0 -> "The app already has you inside the office, so no new IN is needed."
                i.presence == Presence.OUTSIDE && edge > 0 -> "The app already has you outside the office, so no new OUT is needed."
                else -> "Waiting for readings to confirm which side of the boundary you are on."
            }))
        }
    }
}
