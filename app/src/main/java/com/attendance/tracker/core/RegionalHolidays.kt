package com.attendance.tracker.core

import java.time.LocalDate
import java.time.MonthDay

/**
 * Telangana / Andhra Pradesh holidays that fall on the same date every year.
 * Festivals that follow the moon (Ugadi, Sankranti shifts, Eid, Dasara, Diwali...) change every year,
 * so none of them is guessed here: paste your company's list under Holidays instead.
 */
object RegionalHolidays {
    private val FIXED = mapOf(
        MonthDay.of(4, 14) to "Ambedkar Jayanti",
        MonthDay.of(6, 2) to "Telangana Formation Day",
        MonthDay.of(12, 26) to "Boxing Day",
    )

    fun name(date: LocalDate): String? = FIXED[MonthDay.from(date)]

    /** Date list for a year, for showing in Setup. */
    fun forYear(year: Int): List<Pair<LocalDate, String>> =
        FIXED.map { (md, n) -> md.atYear(year) to n }.sortedBy { it.first }
}
