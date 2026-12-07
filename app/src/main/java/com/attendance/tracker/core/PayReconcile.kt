package com.attendance.tracker.core

import kotlin.math.abs
import kotlin.math.round

/**
 * When the amount that reached the bank differs from the estimate, suggest what the gap most likely is.
 * Only matches that are close are suggested; with no match the answer is empty rather than a guess.
 */
object PayReconcile {
    /** [diff] = credited − estimate (negative: paid less). [perDay] = one day's pay for loss of pay. */
    fun hints(diff: Double, slip: Payslip, perDay: Double): List<String> {
        if (abs(diff) < 1) return emptyList()
        val gap = abs(diff)
        val tol = maxOf(3.0, gap * 0.02)
        val out = mutableListOf<String>()
        // 1. A whole or half number of days of pay.
        if (perDay > 0) {
            val halves = round(gap / (perDay / 2))
            if (halves >= 1 && halves <= 12 && abs(gap - halves * perDay / 2) <= maxOf(tol, perDay * 0.01)) {
                val days = halves / 2
                val txt = if (days % 1.0 == 0.0) "${days.toInt()} day" + (if (days.toInt() == 1) "" else "s") else "%.1f days".format(days)
                out += if (diff < 0) "About $txt of pay: a day you were marked present may have been loss of pay on the company's side"
                       else "About $txt of pay more: a day counted as loss of pay here may have been paid"
            }
        }
        // 2. A single line of the payslip that is about the size of the gap.
        val lines = (slip.deductions + slip.earnings).filter { it.amount > 0 && abs(it.amount - gap) <= tol }
        lines.forEach { l ->
            val label = l.label.substringBefore(" (")
            out += if (diff > 0 && slip.deductions.contains(l)) "Looks like “$label” wasn't deducted by the company"
                   else if (diff < 0 && slip.deductions.contains(l)) "Looks like “$label” was deducted by the company but isn't in your estimate"
                   else "Close to the “$label” line"
        }
        return out.distinct().take(2)
    }
}
