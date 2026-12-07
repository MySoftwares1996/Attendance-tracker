package com.attendance.tracker.ui

import com.attendance.tracker.travelClaims

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.R
import com.attendance.tracker.core.PayLine
import com.attendance.tracker.core.Payslip
import com.attendance.tracker.core.SalaryRules
import com.attendance.tracker.report.MonthReport
import com.attendance.tracker.report.MonthReports
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Which editor line a payslip line belongs to (null: one of your own custom lines). */
private fun lineKey(label: String): String? = when {
    label.startsWith("Salary") || label.startsWith("CTC") -> "salary"
    label.startsWith("Overtime") -> "overtime"
    label.startsWith("Provident") || label.startsWith("Employer PF") -> "pf"
    label.startsWith("ESI") -> "esi"
    label.startsWith("Professional") -> "pt"
    label.startsWith("Insurance") -> "insurance"
    label.startsWith("Income tax") -> "tds"
    label.startsWith("Gratuity") -> "gratuity"
    label.startsWith("Loss of pay") -> "lop"
    label.startsWith("Loan") -> "loan"
    else -> null
}

private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy")
private fun rs(v: Double) = "₹ %,.0f".format(v)

/**
 * Pay, in two simple pages. The first is for reading: the take-home estimate, a short summary and the details one tap away.
 * The second is for changing the rules: you edit a draft, see the new take-home as you go, and nothing is saved until you tap Save.
 */
@Composable
fun SalaryScreen() {
    val c = Soft.colors
    val ctx = LocalContext.current
    var month by remember { mutableStateOf(YearMonth.now()) }
    var rules by remember(month) { mutableStateOf(AttendanceController.settings.salaryRulesFor(month)) }
    var tick by remember { mutableIntStateOf(0) }
    val report = rememberInBackground(month, tick) { MonthReports.build(month) }
    val slip = remember(report, rules) { if (rules.monthlyGross > 0) report?.payslip() else null }
    // Editing works on a copy (the draft); the saved rules change only on Save.
    var editing by remember { mutableStateOf(rules.monthlyGross <= 0) }
    var draft by remember { mutableStateOf(rules) }
    var focus by remember { mutableStateOf<String?>(if (rules.monthlyGross <= 0) "salary" else null) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var showBreakdown by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    val dirty = editing && draft != rules
    fun startEdit(line: String? = null) { draft = rules; focus = line; editing = true }
    fun save() {
        AttendanceController.settings.saveSalaryRules(draft, month)
        rules = draft; tick++; editing = false
        android.widget.Toast.makeText(ctx, "Saved \u00b7 applies from ${month.format(monthFmt)} onward", android.widget.Toast.LENGTH_LONG).show()
    }
    androidx.activity.compose.BackHandler(enabled = editing) { if (dirty) confirmDiscard = true else editing = false }
    if (confirmDiscard) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text("Discard your changes?") },
        text = { Text("You changed the salary rules but haven't saved them.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { confirmDiscard = false; draft = rules; editing = false }) { Text("Discard") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
        shape = RoundedCornerShape(28.dp), containerColor = c.card,
    )

    if (editing) {
        SalaryEditorPage(month, draft, rules, report, focus, onChange = { draft = it }, onSave = ::save,
            onCancel = { if (dirty) confirmDiscard = true else editing = false })
        return
    }

    var extraAbsent by remember { mutableIntStateOf(0) }
    var showCredited by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Title, with the two occasional actions as small icons
        Row(Modifier.padding(top = 6.dp, start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Salary", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
            if (slip != null && report != null) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(c.card).pressScale { startEdit() }, contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Filled.Edit), "Edit salary", tint = c.accent, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(42.dp).clip(CircleShape).background(c.card).pressScale {
                    runCatching { com.attendance.tracker.report.ReportExporter.sharePayslipPdf(ctx, report, slip) }
                }, contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Filled.Share), "Share payslip", tint = c.accent, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Month switcher
        Row(
            Modifier.fillMaxWidth().clip(Soft.pillShape).background(c.card).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("\u2039", Modifier.clip(CircleShape).pressScale { month = month.minusMonths(1) }.padding(horizontal = 22.dp, vertical = 4.dp),
                style = MaterialTheme.typography.headlineMedium, color = c.accent)
            Text(month.format(monthFmt), Modifier.weight(1f), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            val canNext = month < YearMonth.now()
            Text("\u203A", Modifier.clip(CircleShape).then(if (canNext) Modifier.pressScale { month = month.plusMonths(1) } else Modifier)
                .padding(horizontal = 22.dp, vertical = 4.dp),
                style = MaterialTheme.typography.headlineMedium, color = if (canNext) c.accent else c.hairline)
        }

        if (rules.monthlyGross > 0 && report == null) {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                androidx.compose.material3.CircularProgressIndicator(color = c.accent)
            }
        } else if (slip != null && report != null) {
            TakeHomeHero(slip, month, report)

            // What if I'm absent: the take-home for 0-3 more absent days
            val daysInMonth = month.lengthOfMonth()
            if (month == YearMonth.now() && report.remainingWorkingDays() > 0) {
                val perDay = com.attendance.tracker.core.PayCalculator.lopBase(rules) /
                    com.attendance.tracker.core.PayCalculator.dayDivisor(rules, report.workingDays, daysInMonth).coerceAtLeast(1)
                val netWith = com.attendance.tracker.core.PayCalculator.payslip(rules, report.workingDays, report.overtimeSec,
                    report.absentDays + extraAbsent, report.halfDays, daysInMonth, com.attendance.tracker.core.TaxTables.financialYearOf(month)).net
                SoftCard {
                    Text("What if I'm absent\u2026", style = MaterialTheme.typography.titleSmall, color = c.textSecondary)
                    Spacer(Modifier.height(8.dp))
                    Segmented(listOf("0 days" to 0, "1 day" to 1, "2 days" to 2, "3 days" to 3), extraAbsent) { extraAbsent = it }
                    Spacer(Modifier.height(10.dp))
                    Text(rs(netWith), style = MaterialTheme.typography.headlineSmall, color = c.textPrimary)
                    Text("Each absent day costs ${rs(perDay)}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
            }

            // Where it goes: one bar for the deductions, the biggest lines under it
            val ded = slip.deductions.filter { it.amount > 0 }
            val palette = listOf(Color(0xFF5B6BFF), Color(0xFF9BA6FF), Color(0xFFF59F00), Color(0xFFE0455E), Color(0xFF12A87A), Color(0xFF8E63E0), Color(0xFF0E8C8C))
            SoftCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Where it goes", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Text(rs(slip.totalDeductions), style = MaterialTheme.typography.titleMedium, color = c.danger)
                }
                if (ded.isEmpty()) {
                    Text("No deductions this month", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                } else {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp))) {
                        ded.forEachIndexed { i, l -> Box(Modifier.weight(l.amount.toFloat().coerceAtLeast(0.01f)).fillMaxHeight().background(palette[i % palette.size])) }
                    }
                    Spacer(Modifier.height(8.dp))
                    ded.take(5).forEachIndexed { i, l ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(9.dp).clip(CircleShape).background(palette[i % palette.size]))
                            Spacer(Modifier.width(8.dp))
                            Text(l.label.substringBefore(" ("), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.textPrimary, maxLines = 1)
                            Text(rs(l.amount), style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                MiniAction(if (showBreakdown) "Hide every line \u25B4" else "See every line \u25BE") { showBreakdown = !showBreakdown }
            }
            if (showBreakdown) {
                Text("Tap a line to enter or change what it needs", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, color = c.accent)
                BreakdownCard("Earnings", slip.earnings, c.success, "+") { startEdit(it) }
                BreakdownCard("Deductions", slip.deductions, c.danger, "\u2212", empty = "No deductions this month") { startEdit(it) }
                AttendanceBasis(report)
            }

            // Got paid? Compare with what reached the bank
            if (showCredited) CreditedCard(month, slip.net, slip,
                com.attendance.tracker.core.PayCalculator.lopBase(rules) /
                    com.attendance.tracker.core.PayCalculator.dayDivisor(rules, report.workingDays, month.lengthOfMonth()).coerceAtLeast(1))
            else SoftCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val got = AttendanceController.settings.creditedPay[month.toString()]
                    Column(Modifier.weight(1f)) {
                        Text("Got paid?", style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                        Text(if (got != null) "Credited ${rs(got)}" else "Enter the amount to check the estimate", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    }
                    ActionChip(if (got != null) "Change" else "Enter") { showCredited = true }
                }
            }

            // Occasional extras, out of the way
            SoftCard {
                Row(Modifier.fillMaxWidth().clip(Soft.tileShape).pressScale { showMore = !showMore }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Claims and year summary", style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                    }
                    Text(if (showMore) "\u25B4" else "\u25BE", color = c.accent, style = MaterialTheme.typography.titleMedium)
                }
            }
            if (showMore) {
                ClaimsCard(report, rules)
                YearSummaryCard(month.year, rules)
            }
        } else {
            SoftCard {
                CardHeader(painterResource(R.drawable.ic_rupee), "Set up your salary", "Takes a minute \u00b7 stays on this phone", c.success, c.successSoft)
                Spacer(Modifier.height(8.dp))
                Text("Enter your monthly salary and the deductions on your payslip. The app then works out your take-home from your real attendance.",
                    style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                Spacer(Modifier.height(12.dp))
                SoftButton("Set up salary", { startEdit() })
            }
        }
        Text("Estimate \u2014 your company's payslip is final.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(NavBarClearance))
    }
}

/** The editing page: change the rules on a draft, see the take-home they would give, then Save or Cancel. */
@Composable
private fun SalaryEditorPage(
    month: YearMonth, draft: SalaryRules, saved: SalaryRules, report: MonthReport?, focus: String?,
    onChange: (SalaryRules) -> Unit, onSave: () -> Unit, onCancel: () -> Unit,
) {
    val c = Soft.colors
    val dirty = draft != saved
    val slipDraft = report?.let {
        if (draft.monthlyGross <= 0) null else com.attendance.tracker.core.PayCalculator.payslip(draft, it.workingDays, it.overtimeSec, it.absentDays, it.halfDays,
            month.lengthOfMonth(), com.attendance.tracker.core.TaxTables.financialYearOf(month))
    }
    val estimate = report?.let {
        com.attendance.tracker.core.PayCalculator.payslip(draft, it.workingDays, it.overtimeSec, it.absentDays, it.halfDays,
            month.lengthOfMonth(), com.attendance.tracker.core.TaxTables.financialYearOf(month)).net
    }
    val was = report?.let {
        if (saved.monthlyGross <= 0) null else com.attendance.tracker.core.PayCalculator.payslip(saved, it.workingDays, it.overtimeSec, it.absentDays, it.halfDays,
            month.lengthOfMonth(), com.attendance.tracker.core.TaxTables.financialYearOf(month)).net
    }
    Box(Modifier.fillMaxWidth().fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.padding(top = 6.dp, start = 2.dp)) {
                Text("Edit salary", style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
                Text("Applies from ${month.format(monthFmt)} onward. Tap Save to keep your changes.",
                    style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            }
            SalaryEditor(draft, slipDraft, focus, onChange)
            Spacer(Modifier.height(NavBarClearance + 90.dp))
        }
        // Save bar, above the tab bar: the new take-home when something changed, and the two buttons.
        Column(
            Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp).padding(bottom = NavBarClearance - 6.dp)
                .shadow(12.dp, RoundedCornerShape(24.dp), ambientColor = c.shadow, spotColor = c.shadow).clip(RoundedCornerShape(24.dp)).background(c.card).padding(12.dp),
        ) {
            if (dirty && estimate != null) {
                Text("New take-home ${rs(estimate)}" + if (was != null && Math.round(was) != Math.round(estimate)) "  \u00b7  was ${rs(was)}" else "",
                    style = MaterialTheme.typography.labelLarge, color = c.textPrimary)
                Spacer(Modifier.height(8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftGhostButton("Cancel", onCancel, Modifier.weight(1f))
                SoftButton("Save", onSave, Modifier.weight(1f), enabled = dirty)
            }
        }
    }
}

@Composable
private fun TakeHomeHero(p: Payslip, month: YearMonth, report: MonthReport) {
    val shape = Soft.cardShape
    val a = Color(0xFF34D3A0); val b = Color(0xFF12A97A)
    Column(
        Modifier.fillMaxWidth().shadow(24.dp, shape, ambientColor = b.copy(alpha = 0.4f), spotColor = b.copy(alpha = 0.4f))
            .clip(shape).background(Brush.linearGradient(listOf(a, b))).padding(22.dp),
    ) {
        Text("TAKE-HOME THIS MONTH", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
        Text(rs(p.net), color = Color.White, style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(6.dp))
        Text("Paid in ${month.plusMonths(1).month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())} \u00b7 estimate",
            color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium)
        Text("${report.presentDays} present \u00b7 ${report.absentDays} absent \u00b7 ${report.leaveDays} leave",
            color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun BreakdownCard(title: String, lines: List<PayLine>, color: Color, sign: String, empty: String = "", onLine: (String) -> Unit = {}) {
    val c = Soft.colors
    SoftCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            Text(rs(lines.sumOf { it.amount }), style = MaterialTheme.typography.titleMedium, color = color)
        }
        Spacer(Modifier.height(8.dp))
        if (lines.isEmpty()) Text(empty, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        lines.forEach { l ->
            Row(Modifier.fillMaxWidth().clip(Soft.tileShape).pressScale { onLine(lineKey(l.label) ?: if (sign == "+") "otherEarn" else "otherDed") }
                .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(l.label, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
                    if (l.note.isNotBlank()) Text(l.note, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                Text("$sign ${rs(l.amount)}", style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
                Text("\u203A", Modifier.padding(start = 8.dp), color = c.accent, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun AttendanceBasis(r: MonthReport) {
    val c = Soft.colors
    SoftCard {
        CardHeader(painterResource(R.drawable.ic_clock), "Based on your attendance", r.month.format(monthFmt))
        Spacer(Modifier.height(8.dp))
        InfoLine("Working days (excl. holidays)", "${r.workingDays}")
        InfoLine("Days present", "${r.presentDays}")
        InfoLine("Absent (no punches, no leave)", "${r.absentDays}", if (r.absentDays > 0) c.danger else c.textPrimary)
        InfoLine("Half days", "${r.halfDays}")
        InfoLine("Leave days (paid)", "${r.leaveDays}")
        InfoLine("Holidays (paid)", "${r.holidayDays}")
        InfoLine("Overtime", fmtDuration(r.overtimeSec), Color(0xFF6A4FE8))
    }
}

// ───────────────────────────── editor ─────────────────────────────

/** One pay line: its name and amount; tap it and its own inputs open right underneath. */
@Composable
private fun LineItem(open: Boolean, onToggle: () -> Unit, title: String, amount: String, hint: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = Soft.colors
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clip(Soft.tileShape).pressScale(onToggle).padding(vertical = 12.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            Text(amount, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
            Spacer(Modifier.width(8.dp))
            Text(if (open) "\u25B4" else "\u25BE", color = c.accent)
        }
        if (open) Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
    }
}

/** "+ Name" chips for the lines that aren't in use yet. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AddLines(options: List<Pair<String, String>>, onAdd: (String) -> Unit) {
    if (options.isEmpty()) return
    val c = Soft.colors
    Spacer(Modifier.height(10.dp))
    Text("Add a line", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 6.dp)) {
        options.forEach { (key, label) ->
            Text("+ $label", Modifier.clip(Soft.pillShape).background(c.accentSoft).pressScale { onAdd(key) }.padding(horizontal = 14.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelLarge, color = c.accent)
        }
    }
}

/** Every line of the payslip as a tappable row. Open one and fill in what it needs: amount, rate, on / off. */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun SalaryEditor(r: SalaryRules, slip: Payslip?, initialOpen: String?, save: (SalaryRules) -> Unit) {
    val c = Soft.colors
    val netH = AttendanceController.settings.settings.value.schedule.netMinutes / 60.0
    var open by remember { mutableStateOf(initialOpen) }
    fun toggle(k: String): () -> Unit = { open = if (open == k) null else k }
    // Show only the lines that are in use (plus the one you have open); the others are added from "Add a line".
    fun inUse(k: String) = when (k) {
        "overtime" -> r.overtimeRatePerHour > 0
        "otherEarn" -> r.otherEarnings.isNotEmpty()
        "pf" -> r.pfEnabled
        "esi" -> r.esiEnabled
        "pt" -> r.professionalTax > 0
        "insurance" -> r.insurance > 0
        "tds" -> r.autoTds || r.tds > 0
        "gratuity" -> r.gratuityInCtc
        "loan" -> r.loanEmi > 0
        "otherDed" -> r.otherDeductions.isNotEmpty()
        else -> true                                   // salary and loss of pay are always there
    }
    fun vis(k: String) = inUse(k) || open == k
    fun amt(vararg prefixes: String): Double = slip?.let { p -> (p.earnings + p.deductions).filter { l -> prefixes.any { l.label.startsWith(it) } }.sumOf { it.amount } } ?: 0.0
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SoftCard {
            CardHeader(painterResource(R.drawable.ic_rupee), "Earnings", "Tap a line to fill it in", c.success, c.successSoft)
            Spacer(Modifier.height(4.dp))
            LineItem(open == "salary", toggle("salary"), if (r.employerPfInSalary) "CTC (monthly)" else "Gross salary", rs(r.monthlyGross)) {
                MoneyField(if (r.employerPfInSalary) "Monthly CTC (salary before all deductions)" else "Monthly gross salary", r.monthlyGross) { save(r.copy(monthlyGross = it)) }
                if (r.employerPfInSalary) Text("Employer PF, employee PF, PT and insurance are all taken from this CTC.",
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            if (vis("overtime")) LineItem(open == "overtime", toggle("overtime"), "Overtime", if (r.overtimeRatePerHour > 0) "${rs(r.overtimeRatePerHour)} / h" else "Not set",
                hint = if (r.overtimeRatePerHour > 0) "Paid for time worked after logout" else "Add a rate to include overtime pay") {
                MoneyField("Overtime pay per hour", r.overtimeRatePerHour) { save(r.copy(overtimeRatePerHour = it)) }
                if (r.monthlyGross > 0 && r.overtimeRatePerHour == 0.0) {
                    val hourly = r.monthlyGross / 26 / netH
                    MiniAction("Use your hourly rate: \u20B9 %.0f / h".format(hourly)) { save(r.copy(overtimeRatePerHour = Math.round(hourly).toDouble())) }
                }
            }
            if (vis("otherEarn")) LineItem(open == "otherEarn", toggle("otherEarn"), "Other earnings", rs(r.otherEarnings.sumOf { it.second }), hint = "Incentive, allowance\u2026") {
                CustomItems("Add a line", r.otherEarnings) { save(r.copy(otherEarnings = it)) }
            }
            AddLines(listOf("overtime" to "Overtime", "otherEarn" to "Other earnings").filter { !vis(it.first) }) { open = it }
        }

        SoftCard {
            CardHeader(painterResource(R.drawable.ic_shield), "Deductions", "Tap a line to fill it in", c.danger, c.dangerSoft)
            Spacer(Modifier.height(4.dp))
            if (vis("pf")) LineItem(open == "pf", toggle("pf"), "Provident Fund (PF)", if (r.pfEnabled) rs(amt("Provident")) else "Off",
                hint = if (r.pfEnabled) "Employee share" + if (r.employerPfInSalary) " \u00b7 employer share ${rs(amt("Employer PF"))} also from CTC" else "" else null) {
                SoftSwitchRow("Provident Fund (PF)", "Employee share, % of basic", r.pfEnabled) { save(r.copy(pfEnabled = it)) }
                if (r.pfEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) { NumberField(if (r.employerPfInSalary) "Basic (% of CTC)" else "Basic (% of gross)", r.basicPercent, "%") { save(r.copy(basicPercent = it.coerceIn(1.0, 100.0))) } }
                        Box(Modifier.weight(1f)) { NumberField("PF rate", r.pfPercent, "%") { save(r.copy(pfPercent = it.coerceIn(0.0, 30.0))) } }
                    }
                    Text("PF calculated on basic up to", style = MaterialTheme.typography.titleSmall, color = c.textSecondary)
                    val capSel = if (!r.pfCapOn) 0.0 else r.pfCapBasic
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0.0 to "No limit", 15_000.0 to "\u20B9 15,000", 25_000.0 to "\u20B9 25,000").forEach { (v, label) ->
                            val sel = capSel == v
                            Box(Modifier.weight(1f).height(46.dp).clip(Soft.tileShape).background(if (sel) c.accent else c.cardMuted)
                                .pressScale { save(if (v == 0.0) r.copy(pfCapOn = false) else r.copy(pfCapOn = true, pfCapBasic = v)) },
                                contentAlignment = Alignment.Center) {
                                Text(label, color = if (sel) Color.White else c.textPrimary, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    Text(if (r.pfCapOn) "Max PF %s / month (%.0f%% of \u20B9 %,.0f)".format(rs(r.pfCapBasic * r.pfPercent / 100), r.pfPercent, r.pfCapBasic)
                        else "PF on your full basic, no ceiling", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    SoftSwitchRow("Employer PF is part of my salary", "Employer share also comes off your pay (CTC)", r.employerPfInSalary) { save(r.copy(employerPfInSalary = it)) }
                    if (r.employerPfInSalary) NumberField("Employer PF rate", r.employerPfPercent, "%") { save(r.copy(employerPfPercent = it.coerceIn(0.0, 30.0))) }
                }
            }
            if (vis("esi")) LineItem(open == "esi", toggle("esi"), "ESI", if (r.esiEnabled) rs(amt("ESI")) else "Off", hint = "Only when gross is \u20B9 21,000 or less") {
                SoftSwitchRow("ESI", "0.75% of gross \u00b7 only when gross \u2264 \u20B9 21,000", r.esiEnabled) { save(r.copy(esiEnabled = it)) }
                if (r.esiEnabled) NumberField("ESI rate", r.esiPercent, "%") { save(r.copy(esiPercent = it.coerceIn(0.0, 10.0))) }
            }
            if (vis("pt")) LineItem(open == "pt", toggle("pt"), "Professional tax", rs(r.professionalTax), hint = "Per month") {
                MoneyField("Professional tax (per month)", r.professionalTax) { save(r.copy(professionalTax = it)) }
            }
            if (vis("insurance")) LineItem(open == "insurance", toggle("insurance"), "Insurance", rs(r.insurance), hint = "Health / group premium, per month") {
                MoneyField("Insurance (per month)", r.insurance) { save(r.copy(insurance = it)) }
            }
            if (vis("tds")) LineItem(open == "tds", toggle("tds"), "Income tax (TDS)", rs(if (r.autoTds) amt("Income tax") else r.tds), hint = if (r.autoTds) "Worked out for you" else "Fixed amount") {
                SoftSwitchRow("Work out income tax (TDS) for me", "New tax regime estimate from your yearly salary", r.autoTds) { save(r.copy(autoTds = it)) }
                if (!r.autoTds) MoneyField("Income tax / TDS (per month)", r.tds) { save(r.copy(tds = it)) }
            }
            if (vis("gratuity")) LineItem(open == "gratuity", toggle("gratuity"), "Gratuity", if (r.gratuityInCtc) rs(amt("Gratuity")) else "Off", hint = "Part of your CTC") {
                SoftSwitchRow("Gratuity is part of my CTC", "Taken out of CTC each month", r.gratuityInCtc) { save(r.copy(gratuityInCtc = it)) }
                if (r.gratuityInCtc) NumberField("Gratuity rate", r.gratuityPercent, "%") { save(r.copy(gratuityPercent = it.coerceIn(0.0, 20.0))) }
            }
            LineItem(open == "lop", toggle("lop"), "Loss of pay (LOP)", rs(amt("Loss of pay")), hint = "Absent and half days") {
                SoftSwitchRow("Absent days", "Working day with no punches and no leave mark", r.deductAbsent) { save(r.copy(deductAbsent = it)) }
                SoftSwitchRow("Half days", "Half a day's pay", r.deductHalfDay) { save(r.copy(deductHalfDay = it)) }
                Text("One day's pay =", style = MaterialTheme.typography.titleSmall, color = c.textSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("working" to "\u00f7 working\ndays", "30" to "\u00f7 30", "calendar" to "\u00f7 days in\nmonth", "26" to "\u00f7 26").forEach { (v, label) ->
                        val sel = r.dayBasis == v
                        Box(Modifier.weight(1f).height(52.dp).clip(Soft.tileShape).background(if (sel) c.accent else c.cardMuted).pressScale { save(r.copy(dayBasis = v)) },
                            contentAlignment = Alignment.Center) {
                            Text(label, color = if (sel) Color.White else c.textPrimary, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                        }
                    }
                }
                Text("Pick the one your payslip uses. Many companies use \u00f7 30. Leave, sick leave, WFH and holidays are paid.",
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            if (vis("loan")) LineItem(open == "loan", toggle("loan"), "Loan / salary advance", rs(r.loanEmi), hint = "Per month") {
                MoneyField("Loan / salary advance (per month)", r.loanEmi) { save(r.copy(loanEmi = it)) }
            }
            if (vis("otherDed")) LineItem(open == "otherDed", toggle("otherDed"), "Other deductions", rs(r.otherDeductions.sumOf { it.second }), hint = "Canteen, transport\u2026") {
                CustomItems("Add a line", r.otherDeductions) { save(r.copy(otherDeductions = it)) }
            }
            AddLines(listOf("pf" to "Provident Fund", "esi" to "ESI", "pt" to "Professional tax", "insurance" to "Insurance", "tds" to "Income tax",
                "gratuity" to "Gratuity", "loan" to "Loan / advance", "otherDed" to "Other").filter { !vis(it.first) }) { open = it }
        }
    }
}

@Composable
private fun MoneyField(label: String, value: Double, onChange: (Double) -> Unit) =
    NumberField(label, value, "₹", prefix = true, onChange = onChange)

@Composable
private fun NumberField(label: String, value: Double, unit: String, prefix: Boolean = false, onChange: (Double) -> Unit) {
    val c = Soft.colors
    var text by remember(label) { mutableStateOf(if (value == 0.0) "" else java.math.BigDecimal(value).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()) }
    val unitText: @Composable () -> Unit = { Text(if (prefix) "$unit " else unit, color = c.textSecondary) }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t.filter { it.isDigit() || it == '.' }
            onChange(text.toDoubleOrNull() ?: 0.0)
        },
        label = { Text(label) }, singleLine = true,
        prefix = if (prefix) unitText else null,
        suffix = if (!prefix) unitText else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.accent, unfocusedBorderColor = Color.Transparent,
            focusedContainerColor = c.card, unfocusedContainerColor = c.cardMuted, cursorColor = c.accent,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** A small list of named amounts with add / remove. */
@Composable
private fun CustomItems(title: String, items: List<Pair<String, Double>>, onChange: (List<Pair<String, Double>>) -> Unit) {
    val c = Soft.colors
    var name by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    Text(title, style = MaterialTheme.typography.titleSmall, color = c.textSecondary)
    Spacer(Modifier.height(6.dp))
    items.forEachIndexed { i, (n, a) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(Soft.tileShape).background(c.cardMuted)
            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(n, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
            Text(rs(a), style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
            Text("✕", Modifier.clip(CircleShape).pressScale { onChange(items.filterIndexed { j, _ -> j != i }) }.padding(10.dp),
                color = c.textSecondary)
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(name, { name = it }, Modifier.weight(1.4f), singleLine = true, placeholder = { Text("Name") },
            shape = RoundedCornerShape(16.dp))
        OutlinedTextField(amount, { amount = it.filter { ch -> ch.isDigit() || ch == '.' } }, Modifier.weight(1f), singleLine = true,
            placeholder = { Text("₹") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(16.dp))
        Text("Add", Modifier.clip(Soft.pillShape).background(c.accent).pressScale {
            val a = amount.toDoubleOrNull()
            if (name.isNotBlank() && a != null && a > 0) { onChange(items + (name.trim() to a)); name = ""; amount = "" }
        }.padding(horizontal = 14.dp, vertical = 12.dp), color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

/** Month-by-month for the year: take-home, PF saved (both shares), insurance and loss of pay. */
@Composable
private fun YearSummaryCard(year: Int, rules: SalaryRules) {
    val c = Soft.colors
    var open by remember { mutableStateOf(false) }
    val rows = rememberInBackground(year, rules, open) {
        if (!open) emptyList() else (1..12).map { YearMonth.of(year, it) }.filter { !it.isAfter(YearMonth.now()) }.mapNotNull { ym ->
            runCatching { MonthReports.build(ym) }.getOrNull()?.takeIf { it.presentDays > 0 || it.leaveDays > 0 }?.payslip()?.let { p ->
                fun sum(prefix: String) = p.deductions.filter { it.label.startsWith(prefix) }.sumOf { it.amount }
                listOf(ym.format(java.time.format.DateTimeFormatter.ofPattern("MMM")), p.net,
                    sum("Provident") + sum("Employer PF"), sum("Insurance"), sum("Loss of pay"))
            }
        }
    }
    SoftCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$year summary", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            MiniAction(if (open) "Hide" else "Show") { open = !open }
        }
        if (open) {
            if (rows == null) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent)
            else if (rows.isEmpty()) Text("No months with attendance yet.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            else {
                Spacer(Modifier.height(8.dp))
                val headers = listOf("Month", "Take-home", "PF saved", "Insurance", "LOP")
                Row { headers.forEachIndexed { i, h -> Text(h, Modifier.weight(if (i == 0) 0.8f else 1f), style = MaterialTheme.typography.labelSmall, color = c.accent) } }
                rows.forEach { r ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(r[0] as String, Modifier.weight(0.8f), style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
                        (1..4).forEach { i -> Text("%,.0f".format(r[i] as Double), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = c.textPrimary) }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row {
                    Text("Total", Modifier.weight(0.8f), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                    (1..4).forEach { i -> Text("%,.0f".format(rows.sumOf { it[i] as Double }), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.textPrimary) }
                }
            }
        }
    }
}

/** What actually reached your bank this month, and how far it is from the estimate. */
@Composable
private fun CreditedCard(month: YearMonth, estimate: Double, slip: com.attendance.tracker.core.Payslip, perDay: Double) {
    val c = Soft.colors
    val key = month.toString()
    var text by remember(key) { mutableStateOf(AttendanceController.settings.creditedPay[key]?.let { "%.0f".format(it) } ?: "") }
    SoftCard {
        CardHeader(painterResource(R.drawable.ic_rupee), "Actually credited", "From your bank / payslip for ${month.format(monthFmt)}", c.accent, c.accentSoft)
        Spacer(Modifier.height(10.dp))
        SoftField("Amount credited (\u20B9)", text, keyboard = androidx.compose.ui.text.input.KeyboardType.Number) { v ->
            text = v.filter { it.isDigit() || it == '.' }
            val m = AttendanceController.settings.creditedPay.toMutableMap()
            text.toDoubleOrNull()?.let { m[key] = it } ?: m.remove(key)
            AttendanceController.settings.creditedPay = m
        }
        text.toDoubleOrNull()?.let { actual ->
            val diff = actual - estimate
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    kotlin.math.abs(diff) < 1 -> "\u2705 Matches the estimate exactly"
                    diff > 0 -> "Credited ${rs(diff)} more than the estimate"
                    else -> "Credited ${rs(-diff)} less than the estimate \u2014 check LOP days and deductions"
                },
                style = MaterialTheme.typography.bodyMedium, color = if (kotlin.math.abs(diff) < 1) c.success else c.warning,
            )
            com.attendance.tracker.core.PayReconcile.hints(diff, slip, perDay).forEach { hint ->
                Spacer(Modifier.height(4.dp))
                Text("\u2022 $hint", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
    }
}

/** Overtime and On duty travel claims for the month, with a one-page PDF for HR. */
@Composable
private fun ClaimsCard(report: MonthReport, rules: SalaryRules) {
    val ctx = LocalContext.current
    val c = Soft.colors
    val ot = report.days.filter { it.overtimeSec >= 60 }.map { it.date to it.overtimeSec }
    val travel = rememberInBackground(report) { AttendanceController.travelClaims(report.month) }.orEmpty()
    if (ot.isEmpty() && travel.isEmpty()) return
    val kmRate = AttendanceController.settings.kmRate.toDouble()
    val otAmt = ot.sumOf { it.second / 3600.0 * rules.overtimeRatePerHour }
    val trKm = travel.sumOf { it.third }
    SoftCard {
        CardHeader(painterResource(R.drawable.ic_clock), "Claims", report.month.format(monthFmt), Color(0xFF6A4FE8), Color(0x1F6A4FE8))
        Spacer(Modifier.height(8.dp))
        if (ot.isNotEmpty()) InfoLine("Overtime ${ot.size} day${if (ot.size == 1) "" else "s"} \u00b7 ${fmtDuration(ot.sumOf { it.second })}",
            if (rules.overtimeRatePerHour > 0) rs(otAmt) else "set OT rate")
        if (travel.isNotEmpty()) InfoLine("Travel ${travel.size} trip${if (travel.size == 1) "" else "s"} \u00b7 %.1f km".format(trKm),
            if (kmRate > 0) rs(trKm * kmRate) else "set \u20B9/km in Advanced")
        Spacer(Modifier.height(8.dp))
        SoftGhostButton("Claims PDF", {
            runCatching { com.attendance.tracker.report.ReportExporter.shareClaimsPdf(ctx, report.month, ot, rules.overtimeRatePerHour, travel, kmRate) }
        })
    }
}
