package com.attendance.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PayReconcileTest {
    private val slip = Payslip(
        earnings = listOf(PayLine("Salary", 50000.0)),
        deductions = listOf(PayLine("Provident Fund", 1800.0), PayLine("Insurance", 1858.0)),
    )

    @Test fun exactMatchGivesNoHint() = assertTrue(PayReconcile.hints(0.4, slip, 1800.0).isEmpty())

    @Test fun oneDayLessIsNamedAsADay() {
        val h = PayReconcile.hints(-1800.0, slip, 1800.0)
        assertTrue(h.any { it.contains("1 day") })
    }

    @Test fun halfDayIsRecognised() {
        val h = PayReconcile.hints(900.0, slip, 1800.0)
        assertTrue(h.any { it.contains("0.5 days") })
    }

    @Test fun missingDeductionLineIsNamed() {
        val h = PayReconcile.hints(1858.0, slip, 2300.0)
        assertTrue(h.any { it.contains("Insurance") })
    }

    @Test fun unrelatedGapGivesNoGuess() = assertEquals(emptyList<String>(), PayReconcile.hints(-137.0, slip, 2300.0))
}
