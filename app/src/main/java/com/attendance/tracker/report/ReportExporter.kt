package com.attendance.tracker.report

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.attendance.tracker.AttendanceController
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Exports a month as PDF or Excel-compatible CSV and opens the share sheet. */
object ReportExporter {
    private val zone = ZoneId.systemDefault()
    private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy")
    private val dateFmt = DateTimeFormatter.ofPattern("dd MMM, EEE")

    private fun t(ms: Long?) = ms?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
        ?.let { "%d:%02d %s".format(if (it.hour % 12 == 0) 12 else it.hour % 12, it.minute, if (it.hour < 12) "AM" else "PM") } ?: ""
    private fun hm(sec: Long) = if (sec <= 0) "" else "%d:%02d".format(sec / 3600, (sec % 3600) / 60)
    private fun punchList(r: DayReport) = r.punches.joinToString(" | ") {
        (if (it.type.name == "CHECK_IN") "IN " else "OUT ") + t(it.timeMs) +
            (if (it.detail.startsWith(AttendanceController.MANUAL_PREFIX)) " (manual)" else "") +
            (if (it.detail.contains(com.attendance.tracker.security.TrustChecks.NOT_VERIFIED)) " (not verified)" else "")
    }

    private fun dir(ctx: Context) = File(ctx.cacheDir, "reports").apply { mkdirs() }

    fun shareCsv(ctx: Context, r: MonthReport) {
        val f = File(dir(ctx), "attendance-${r.month}.csv")
        val sb = StringBuilder("﻿") // BOM so Excel reads UTF-8 correctly
        sb.append("Date,Day,First IN,Last OUT,Net worked (h:mm),Lunch (h:mm),Overtime (h:mm),Day mark,Punches\n")
        r.days.filter { it.workedSec > 0 || it.mark != null || it.holiday != null || it.punches.isNotEmpty() }.forEach { d ->
            fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
            sb.append(listOf(
                d.date.toString(), d.date.dayOfWeek.name.take(3), t(d.firstInMs), t(d.lastOutMs),
                hm(d.workedSec), hm(d.lunchSec), hm(d.overtimeSec), d.mark?.label ?: d.holiday ?: "", punchList(d),
            ).joinToString(",") { q(it) }).append('\n')
        }
        sb.append('\n')
        sb.append("\"Days present\",${r.presentDays}\n\"Average per day\",\"${hm(r.avgSec ?: 0)}\"\n")
        sb.append("\"Total worked\",\"${hm(r.totalSec)}\"\n\"Overtime\",\"${hm(r.overtimeSec)}\"\n")
        sb.append("\"Leave days\",${r.leaveDays}\n\"Holidays\",${r.holidayDays}\n")
        r.payslip()?.let { p ->
            sb.append("\n\"Earnings\"\n")
            p.earnings.forEach { sb.append("\"${it.label}\",\"%.2f\"\n".format(it.amount)) }
            sb.append("\"Deductions\"\n")
            p.deductions.forEach { sb.append("\"${it.label}\",\"%.2f\"\n".format(it.amount)) }
            sb.append("\"Gross\",\"%.2f\"\n\"Total deductions\",\"%.2f\"\n\"Take-home (estimate)\",\"%.2f\"\n".format(p.gross, p.totalDeductions, p.net))
        }
        f.writeText(sb.toString())
        share(ctx, f, "text/csv", "Attendance ${r.month.format(monthFmt)}")
    }

    fun sharePdf(ctx: Context, r: MonthReport) {
        val doc = PdfDocument()
        val W = 595; val H = 842; val M = 36f
        val title = Paint().apply { textSize = 18f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); color = Color.rgb(28, 32, 51) }
        val head = Paint().apply { textSize = 8.5f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); color = Color.rgb(91, 108, 255) }
        val body = Paint().apply { textSize = 8.5f; color = Color.rgb(28, 32, 51) }
        val sub = Paint().apply { textSize = 9.5f; color = Color.rgb(122, 128, 153) }
        val line = Paint().apply { color = Color.rgb(232, 234, 242); strokeWidth = 0.8f }
        val cols = floatArrayOf(M, M + 78, M + 140, M + 202, M + 252, M + 296, M + 344, M + 378)
        val headers = listOf("Date", "First IN", "Last OUT", "Net", "Lunch", "Overtime", "", "Mark / note")
        val office = AttendanceController.settings.settings.value.office?.name ?: "Office"

        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f
        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            val started = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            page = started
            val c = started.canvas
            y = M + 10
            if (pageNo == 1) {
                c.drawText("Attendance report — ${r.month.format(monthFmt)}", M, y, title); y += 18
                c.drawText(office, M, y, sub); y += 22
                val stats = listOf(
                    "Days present" to "${r.presentDays}", "Average / day" to hm(r.avgSec ?: 0).ifBlank { "—" },
                    "Total worked" to hm(r.totalSec).ifBlank { "0:00" }, "Overtime" to hm(r.overtimeSec).ifBlank { "0:00" },
                    "Leave days" to "${r.leaveDays}", "Absent days" to "${r.absentDays}", "Half days" to "${r.halfDays}",
                    "Permission used" to (hm(r.permissionMin * 60L).ifBlank { "0:00" }), "Holidays" to "${r.holidayDays}",
                    r.payslip()?.let { "Take-home (est.)" to "\u20B9 %,.0f".format(it.net) } ?: ("Working days" to "${r.workingDays}"),
                )
                stats.forEachIndexed { i, (k, v) ->
                    val x = M + (i % 3) * 175f; val yy = y + (i / 3) * 30f
                    c.drawText(k, x, yy, sub)
                    c.drawText(v, x, yy + 13, title.apply { textSize = 13f })
                }
                title.textSize = 18f
                y += 102
            }
            headers.forEachIndexed { i, h -> c.drawText(h.uppercase(), cols[i], y, head) }
            y += 6; c.drawLine(M, y, W - M, y, line); y += 13
        }
        newPage()
        r.days.forEach { d ->
            if (d.workedSec == 0L && d.mark == null && d.holiday == null && d.punches.isEmpty() &&
                d.state != com.attendance.tracker.report.DayState.ABSENT) return@forEach
            if (y > H - M) newPage()
            val c = page?.canvas ?: return@forEach
            val manual = d.punches.count { it.detail.startsWith(AttendanceController.MANUAL_PREFIX) }
            val cells = listOf(
                d.date.format(dateFmt), t(d.firstInMs), t(d.lastOutMs), hm(d.workedSec), hm(d.lunchSec), hm(d.overtimeSec),
                "",
                listOfNotNull(d.mark?.label ?: d.holiday,
                    if (d.permissionMin > 0) "Permission ${hm(d.permissionMin * 60L)}" else null,
                    if (d.state == com.attendance.tracker.report.DayState.ABSENT && d.mark == null) "Absent" else null,
                    if (manual > 0) "$manual manual punch${if (manual > 1) "es" else ""}" else null).joinToString(", "),
            )
            cells.forEachIndexed { i, v -> c.drawText(v, cols[i], y, body) }
            y += 6; c.drawLine(M, y, W - M, y, line); y += 12
        }
        page?.let { doc.finishPage(it) }
        val f = File(dir(ctx), "attendance-${r.month}.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        share(ctx, f, "application/pdf", "Attendance ${r.month.format(monthFmt)}")
    }

    /** One-page salary slip: CTC / earnings, every deduction, LOP and take-home. */
    fun sharePayslipPdf(ctx: Context, r: MonthReport, p: com.attendance.tracker.core.Payslip) {
        val doc = PdfDocument()
        val W = 595; val H = 842; val M = 48f
        val title = Paint().apply { textSize = 20f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); color = Color.rgb(28, 32, 51) }
        val head = Paint().apply { textSize = 11f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); color = Color.rgb(91, 108, 255) }
        val body = Paint().apply { textSize = 11f; color = Color.rgb(28, 32, 51) }
        val sub = Paint().apply { textSize = 9.5f; color = Color.rgb(122, 128, 153) }
        val bold = Paint(body).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textSize = 13f }
        val line = Paint().apply { color = Color.rgb(232, 234, 242); strokeWidth = 0.8f }
        val page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, 1).create())
        val c = page.canvas
        var y = M + 10
        fun money(v: Double) = "\u20B9 %,.2f".format(v)
        fun right(t: String, yy: Float, pt: Paint) = c.drawText(t, W - M - pt.measureText(t), yy, pt)
        c.drawText("Salary slip \u2014 ${r.month.format(monthFmt)}", M, y, title); y += 18
        c.drawText((AttendanceController.settings.settings.value.office?.name ?: "") + " \u00b7 estimate from your own attendance", M, y, sub); y += 26
        listOf("Working days" to "${r.workingDays}", "Days present" to "${r.presentDays}", "Absent" to "${r.absentDays}",
            "Half days" to "${r.halfDays}", "Leave" to "${r.leaveDays}", "Permission" to hm(r.permissionMin * 60L).ifBlank { "0:00" })
            .forEachIndexed { i, (k, v) -> val x = M + (i % 3) * 170f; val yy = y + (i / 3) * 28f
                c.drawText(k, x, yy, sub); c.drawText(v, x, yy + 13, body) }
        y += 70
        fun section(name: String, lines: List<com.attendance.tracker.core.PayLine>, total: Double) {
            c.drawText(name.uppercase(), M, y, head); y += 8; c.drawLine(M, y, W - M, y, line); y += 16
            lines.forEach { l ->
                c.drawText(l.label, M, y, body); if (l.note.isNotBlank()) c.drawText(l.note, M + 200, y, sub)
                right(money(l.amount), y, body); y += 18
            }
            c.drawLine(M, y - 6, W - M, y - 6, line); y += 8
            c.drawText("Total ${name.lowercase()}", M, y, bold); right(money(total), y, bold); y += 30
        }
        section("Earnings", p.earnings, p.gross)
        section("Deductions", p.deductions, p.totalDeductions)
        c.drawText("Take-home", M, y, title); right(money(p.net), y, title); y += 24
        c.drawText("Estimate only \u2014 your company's payslip is final.", M, y, sub)
        doc.finishPage(page)
        val f = File(dir(ctx), "payslip-${r.month}.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        share(ctx, f, "application/pdf", "Salary slip ${r.month.format(monthFmt)}")
    }

    /** Overtime and travel (On duty) claims for a month on one page. */
    fun shareClaimsPdf(ctx: Context, month: java.time.YearMonth, ot: List<Pair<java.time.LocalDate, Long>>, otRate: Double,
                       travel: List<Triple<java.time.LocalDate, String, Double>>, kmRate: Double) {
        val doc = PdfDocument()
        val W = 595; val H = 842; val M = 48f
        val title = Paint().apply { textSize = 20f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); color = Color.rgb(28, 32, 51) }
        val head = Paint().apply { textSize = 11f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); color = Color.rgb(91, 108, 255) }
        val body = Paint().apply { textSize = 10.5f; color = Color.rgb(28, 32, 51) }
        val bold = Paint(body).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val line = Paint().apply { color = Color.rgb(232, 234, 242); strokeWidth = 0.8f }
        val page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, 1).create())
        val c = page.canvas
        var y = M + 10
        fun money(v: Double) = "\u20B9 %,.2f".format(v)
        fun right(t: String, yy: Float, p: Paint) = c.drawText(t, W - M - p.measureText(t), yy, p)
        val df = DateTimeFormatter.ofPattern("EEE, d MMM")
        c.drawText("Claims \u2014 ${month.format(monthFmt)}", M, y, title); y += 30
        c.drawText("OVERTIME", M, y, head); y += 8; c.drawLine(M, y, W - M, y, line); y += 16
        ot.forEach { (d, sec) ->
            c.drawText(d.format(df), M, y, body); c.drawText(hm(sec), M + 200, y, body); right(money(sec / 3600.0 * otRate), y, body); y += 17
        }
        val otTotal = ot.sumOf { it.second / 3600.0 * otRate }
        c.drawText("Total overtime ${hm(ot.sumOf { it.second })} @ \u20B9 %.0f / h".format(otRate), M, y, bold); right(money(otTotal), y, bold); y += 32
        c.drawText("TRAVEL (ON DUTY)", M, y, head); y += 8; c.drawLine(M, y, W - M, y, line); y += 16
        travel.forEach { (d, why, km) ->
            c.drawText(d.format(df), M, y, body); c.drawText(why.take(30), M + 110, y, body); c.drawText("%.1f km".format(km), M + 330, y, body)
            right(money(km * kmRate), y, body); y += 17
        }
        val trTotal = travel.sumOf { it.third * kmRate }
        c.drawText("Total %.1f km @ \u20B9 %.0f / km".format(travel.sumOf { it.third }, kmRate), M, y, bold); right(money(trTotal), y, bold); y += 32
        c.drawText("Grand total", M, y, title); right(money(otTotal + trTotal), y, title)
        doc.finishPage(page)
        val f = File(dir(ctx), "claims-$month.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        share(ctx, f, "application/pdf", "Claims ${month.format(monthFmt)}")
    }

    /** A clean picture of the month (no pay figures, safe to send to a manager): day grid, counts, averages. */
    fun shareMonthCard(ctx: Context, r: MonthReport) {
        val w = 1080; val pad = 64f
        val cell = (w - 2 * pad - 6 * 10f) / 7f
        val weeks = (r.month.atDay(1).dayOfWeek.value - 1 + r.days.size + 6) / 7
        val h = (330 + weeks * (cell + 10f) + 330).toInt()
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(Color.rgb(244, 245, 251))
        val ink = Color.rgb(22, 26, 43); val muted = Color.rgb(107, 113, 133)
        fun paint(size: Float, bold: Boolean = false, col: Int = ink) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; color = col; typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        c.drawText("ATTENDANCE", pad, 110f, paint(30f, col = muted))
        c.drawText(r.month.format(monthFmt), pad, 190f, paint(70f, true))
        c.drawText("${r.presentDays} days present" + (r.avgSec?.let { " \u00b7 avg ${hm(it)} / day" } ?: ""), pad, 250f, paint(34f, col = muted))
        fun fill(state: DayState, d: DayReport) = when {
            state == DayState.OK || state == DayState.TODAY -> Color.rgb(205, 241, 226)
            state == DayState.SHORT -> Color.rgb(255, 233, 184)
            state == DayState.ABSENT -> Color.rgb(255, 208, 216)
            state == DayState.LEAVE -> Color.rgb(229, 220, 250)
            else -> Color.rgb(233, 235, 244)
        }
        val box = Paint(Paint.ANTI_ALIAS_FLAG); val num = paint(30f, col = ink).apply { textAlign = Paint.Align.CENTER }
        val lead = r.month.atDay(1).dayOfWeek.value - 1
        r.days.forEachIndexed { i, d ->
            val idx = lead + i
            val x = pad + (idx % 7) * (cell + 10f); val y = 300f + (idx / 7) * (cell + 10f)
            box.color = fill(d.state, d)
            c.drawRoundRect(x, y, x + cell, y + cell, 22f, 22f, box)
            c.drawText("${d.date.dayOfMonth}", x + cell / 2, y + cell / 2 + 11f, num)
        }
        var y = 300f + weeks * (cell + 10f) + 50f
        val colW = (w - 2 * pad) / 3f
        fun stat(i: Int, value: String, label: String) {
            val x = pad + i * colW
            c.drawText(value, x, y + 56f, paint(60f, true)); c.drawText(label, x, y + 104f, paint(30f, col = muted))
        }
        stat(0, "${r.presentDays}", "present"); stat(1, "${r.absentDays}", "absent")
        stat(2, if (r.overtimeSec > 0) hm(r.overtimeSec) else "0:00", "overtime (h:mm)")
        y += 160f
        val extra = listOfNotNull(
            "${r.leaveDays} leave".takeIf { r.leaveDays > 0 }, "${r.holidayDays} holidays".takeIf { r.holidayDays > 0 },
            "${r.halfDays} half days".takeIf { r.halfDays > 0 }, "total ${hm(r.totalSec)} h".takeIf { r.totalSec > 0 },
        ).joinToString(" \u00b7 ")
        if (extra.isNotEmpty()) c.drawText(extra, pad, y, paint(32f, col = muted))
        c.drawText("Made with Attendance Tracker", pad, h - 56f, paint(26f, col = muted))
        val f = File(dir(ctx), "attendance-${r.month}.png")
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        share(ctx, f, "image/png", "Attendance ${r.month.format(monthFmt)}")
    }

    private fun share(ctx: Context, f: File, mime: String, subject: String) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        val send = Intent(Intent.ACTION_SEND).setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, "Share report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
