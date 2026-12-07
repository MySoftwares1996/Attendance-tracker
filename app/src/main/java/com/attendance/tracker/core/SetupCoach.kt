package com.attendance.tracker.core

/** The short first-week checklist that gets punches right. Pure so it can be tested. */
object SetupCoach {
    enum class Step(val title: String, val hint: String) {
        OFFICE("Office area drawn on the map", "so IN and OUT know where the office is"),
        GATE("Main gate marked", "so leaving is caught at the gate"),
        LOCATION("Location allowed “All the time”", "so punches work with the app closed"),
        BATTERY("Battery set to Unrestricted", "so the phone doesn't stop tracking"),
        FIRST_PUNCH("First automatic punch seen", "walk through the gate once to confirm"),
        HOURS("Net hours and lunch confirmed", "so logout times and overtime are right"),
    }

    data class Item(val step: Step, val done: Boolean)

    data class Progress(val items: List<Item>) {
        val doneCount: Int get() = items.count { it.done }
        val total: Int get() = items.size
        val complete: Boolean get() = doneCount == total
        /** The step to do next. */
        val next: Item? get() = items.firstOrNull { !it.done }
        val fraction: Float get() = if (total == 0) 1f else doneCount / total.toFloat()
    }

    fun progress(office: Boolean, gate: Boolean, location: Boolean, battery: Boolean, firstPunch: Boolean, hours: Boolean) =
        Progress(listOf(
            Item(Step.OFFICE, office), Item(Step.GATE, gate), Item(Step.LOCATION, location),
            Item(Step.BATTERY, battery), Item(Step.FIRST_PUNCH, firstPunch), Item(Step.HOURS, hours),
        ))
}
