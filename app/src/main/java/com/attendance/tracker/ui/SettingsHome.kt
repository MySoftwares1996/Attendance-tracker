package com.attendance.tracker.ui

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.defaultMinSize
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.R
import com.attendance.tracker.data.AppSettings
import com.attendance.tracker.health.HealthCheck
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.attendance.tracker.health.HealthReport
import com.attendance.tracker.update.UpdateManager
import com.attendance.tracker.update.UpdateState
import kotlinx.coroutines.launch
import java.util.Locale

// Settings: a short home (search, one status line, five categories). Each category is its own short page with
// one clear control per row; the choices sit full-width under their title instead of squeezed beside it.

private val TileGrey = Color(0xFF7A7F8C)
private val TilePurple = Hue.Duty
private val TileBlue = Color(0xFF3F5BFF)
private val TileGreen = Color(0xFF12A87A)
private val TileOrange = Color(0xFFD0640F)
private val TileRed = Color(0xFFE0452B)
private val TileTeal = Hue.Permission

@Composable
internal fun IconTile(icon: Painter, color: Color, size: Dp = 38.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape((size.value * 0.27f).dp)).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.53f))
    }
}

@Composable
internal fun SettingsSection(title: String) {
    Text(title.uppercase(Locale.getDefault()), Modifier.padding(start = 8.dp, top = 12.dp),
        style = MaterialTheme.typography.labelMedium, color = Soft.colors.textSecondary)
}

/** A few small pill choices in one row. */
@Composable
internal fun <T> MiniChips(options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    val c = Soft.colors
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (label, value) ->
            val on = value == selected
            Text(label,
                Modifier.clip(Soft.pillShape).background(if (on) c.accent else c.cardMuted).pressScale { onSelect(value) }
                    .padding(horizontal = 13.dp, vertical = 7.dp),
                style = MaterialTheme.typography.labelLarge, color = if (on) Color.White else c.textPrimary)
        }
    }
}

/** A small tappable pill for an action ("Check", "Reset"). */
@Composable
internal fun ActionChip(label: String, danger: Boolean = false, onClick: () -> Unit) {
    val c = Soft.colors
    Text(label,
        Modifier.clip(Soft.pillShape).background(if (danger) c.dangerSoft else c.accentSoft).pressScale(onClick)
            .defaultMinSize(minHeight = Soft.minTouch).wrapContentHeight(Alignment.CenterVertically)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelLarge, color = if (danger) c.danger else c.accent)
}


/** Choices that share the full width equally, so every option is always visible (no sideways scrolling). */
@Composable
internal fun <T> Segmented(options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    val c = Soft.colors
    val dark = c.card.luminance() < 0.5f
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.cardMuted).padding(3.dp)) {
        options.forEach { (label, value) ->
            val on = value == selected
            val thumb = animatedColor(if (on) (if (dark) Color(0xFF636366) else Color.White) else Color.Transparent, "seg")
            Box(Modifier.weight(1f).then(if (on) Modifier.shadow(2.dp, RoundedCornerShape(11.dp)) else Modifier)
                .clip(RoundedCornerShape(11.dp)).background(thumb)
                .pressScale { onSelect(value) }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = c.textPrimary, maxLines = 1)
            }
        }
    }
}


/** A tappable row that opens something: icon, title, one line of state, and a chevron. */
@Composable
internal fun NavRow(icon: Painter, tile: Color, title: String, subtitle: String? = null, value: String? = null,
                    valueColor: Color = Soft.colors.textSecondary, titleColor: Color = Soft.colors.textPrimary, onClick: () -> Unit) {
    val c = Soft.colors
    Row(Modifier.fillMaxWidth().clip(Soft.tileShape).rowPress(onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon, tile, 32.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 2)
        }
        if (value != null) { Text(value, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, color = valueColor) }
        Icon(rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), null, tint = c.textSecondary.copy(alpha = 0.55f), modifier = Modifier.size(22.dp))
    }
}

/** A setting with a few choices: title and hint on top, the choices full width below. */
@Composable
internal fun ChoiceBlock(title: String, hint: String? = null, content: @Composable () -> Unit) {
    val c = Soft.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

/** An on/off setting: title, one line of explanation and a switch. */
@Composable
internal fun SwitchItem(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Box(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) { SoftSwitchRow(title, hint, checked, onChange) }
}

@Composable
internal fun RowLine() = Box(Modifier.padding(start = 58.dp, end = 4.dp).fillMaxWidth().height(0.5.dp).background(Soft.colors.hairline))

@Composable
internal fun Panel(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column {
        if (title != null) SettingsSection(title)
        SoftCard(padding = 4.dp, content = content)
    }
}

// ───────────────────────────── search ─────────────────────────────

private data class Hit(val title: String, val hint: String, val words: String, val icon: Painter, val tile: Color, val go: () -> Unit)

// ───────────────────────────── home ─────────────────────────────

@Composable
internal fun SettingsHome(s: AppSettings, open: (Page) -> Unit) {
    val c = Soft.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val stg = AttendanceController.settings
    val sc = s.schedule

    var health by remember { mutableStateOf<HealthReport?>(null) }
    LaunchedEffect(Unit) { health = runCatching { HealthCheck.run(ctx) }.getOrNull() }
    val upd by UpdateManager.state.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }

    Column(Modifier.padding(start = 4.dp, top = 4.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
    }
    OutlinedTextField(
        query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(16.dp),
        placeholder = { Text("Search settings") },
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedContainerColor = c.cardMuted, unfocusedContainerColor = c.cardMuted,
            focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
        ),
        leadingIcon = { Icon(rememberVectorPainter(Icons.Filled.Search), null, tint = c.textSecondary) },
        trailingIcon = if (query.isNotEmpty()) ({
            Icon(rememberVectorPainter(Icons.Filled.Close), "Clear", Modifier.clip(Soft.pillShape).pressScale { query = "" }.padding(8.dp), tint = c.textSecondary)
        }) else null,
    )

    if (query.isNotBlank()) {
        val hits = listOf(
            Hit("Theme", "Auto, light, dark, night", "theme dark light night appearance colour", rememberVectorPainter(Icons.Filled.Settings), TileGrey) { open(Page.CAT_APP) },
            Hit("App updates", "Version and check for updates", "version update upgrade install check", painterResource(R.drawable.ic_system_update), TileBlue) { open(Page.UPDATES) },
            Hit("Auto-punch health", "Permissions, battery, GPS", "health permission battery autostart gps location score fix", painterResource(R.drawable.ic_shield), TileGreen) { open(Page.CHECK) },
            Hit("Office", "Draw the office area", "office map area boundary location", painterResource(R.drawable.ic_gate), TileBlue) { open(Page.OFFICE) },
            Hit("Gates", "Mark the gates", "gate gates entrance exit", painterResource(R.drawable.ic_target), TilePurple) { open(Page.GATES) },
            Hit("IN / OUT detection", "Faster, balanced or safer", "detection accuracy faster safer balanced punch gps", painterResource(R.drawable.ic_shield), TileTeal) { open(Page.CAT_PUNCH) },
            Hit("IN / OUT alerts", "Off, silent or sound", "alert sound silent volume chime punch notification", rememberVectorPainter(Icons.Filled.Notifications), TileOrange) { open(Page.CAT_PUNCH) },
            Hit("Work hours", "Net hours and working days", "work hours net days week saturday sunday", painterResource(R.drawable.ic_clock), TileBlue) { open(Page.HOURS) },
            Hit("Lunch", "Daily lunch allowance", "lunch break allowance", painterResource(R.drawable.ic_lunch), TileOrange) { open(Page.LUNCH) },
            Hit("Holidays", "Company holiday list", "holiday holidays festival", rememberVectorPainter(Icons.Filled.DateRange), TilePurple) { open(Page.HOLIDAYS) },
            Hit("Home (commute)", "Measure your travel time", "home commute travel", rememberVectorPainter(Icons.Filled.Home), TileGreen) { open(Page.HOME) },
            Hit("Salary & deductions", "Opens the Salary tab", "salary pay deductions pf esi tax ctc", painterResource(R.drawable.ic_rupee), TileGreen) { UiChrome.requestTab = 4 },
            Hit("Reminders", "Morning check, missed OUT, reports, breaks", "reminder reminders morning missed out weekly monthly break", rememberVectorPainter(Icons.Filled.Notifications), TileOrange) { open(Page.CAT_NOTIFY) },
            Hit("Reminder times & automation", "Times, Live Updates, calendar, lock, travel rate", "time times live updates calendar fingerprint lock travel rate work locations client site automation", rememberVectorPainter(Icons.Filled.Settings), TileGrey) { open(Page.ADVANCED) },
            Hit("Backup & restore", "Backup file, password, restore", "backup restore password drive file export import", painterResource(R.drawable.ic_shield), TileBlue) { open(Page.BACKUP) },
            Hit("Delete entries or reset", "Danger zone", "delete reset clear erase records danger start over", rememberVectorPainter(Icons.Filled.Delete), TileRed) { open(Page.RESET) },
        ).filter { h -> query.lowercase().split(" ").filter { it.isNotBlank() }.all { w -> (h.title + " " + h.hint + " " + h.words).lowercase().contains(w) } }
        if (hits.isEmpty()) {
            Text("Nothing found for \u201c${query.trim()}\u201d", Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
        } else Panel {
            hits.forEachIndexed { i, h ->
                if (i > 0) RowLine()
                NavRow(h.icon, h.tile, h.title, h.hint) { query = ""; h.go() }
            }
        }
        return
    }

    // ── one status line ──
    val h = health
    val ok = (h?.problems ?: 0) == 0
    val badge = if (h == null || ok) c.success else c.warning
    SoftCard(padding = 14.dp, onClick = { open(Page.CHECK) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(60.dp).clip(RoundedCornerShape(18.dp)).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(badge.copy(alpha = 0.85f), badge))),
                contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(h?.score?.toString() ?: "\u2026", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("/100", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(when { h == null -> "Checking\u2026"; ok -> "Auto-punch is ready"; else -> "${h.problems} thing${if (h.problems == 1) "" else "s"} to fix" },
                    style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Text("${s.office?.name?.takeIf { it.isNotBlank() } ?: "No office set"} \u00b7 ${s.office?.gates?.size ?: 0} gate${if ((s.office?.gates?.size ?: 0) == 1) "" else "s"} \u00b7 ${sc.netMinutes / 60}h ${sc.netMinutes % 60}m net",
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 2)
                if (!ok && h != null) Text("Tap to fix", style = MaterialTheme.typography.labelMedium, color = c.warning)
            }
            Icon(rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), null, tint = c.textSecondary.copy(alpha = 0.55f))
        }
    }

    // ── five categories ──
    val o = s.office
    Panel {
        NavRow(painterResource(R.drawable.ic_shield), TileTeal, "Auto-punch", "Office, gates, detection and alerts",
            ) { open(Page.CAT_PUNCH) }
        RowLine()
        NavRow(painterResource(R.drawable.ic_clock), TileBlue, "Work & holidays",
            "${hoursLabel(sc.netMinutes).removeSuffix(" per day")} net \u00b7 ${daysLabel(sc.workDays)}") { open(Page.CAT_WORK) }
        RowLine()
        NavRow(rememberVectorPainter(Icons.Filled.Notifications), TileOrange, "Reminders", "Morning check, reports and breaks") { open(Page.CAT_NOTIFY) }
    }
    Panel {
        NavRow(rememberVectorPainter(Icons.Filled.Settings), TilePurple, "Appearance & updates", "Theme \u00b7 version ${UpdateManager.currentVersionName}") { open(Page.CAT_APP) }
        RowLine()
        NavRow(painterResource(R.drawable.ic_shield), TileGreen, "Backup & data", "Backup, restore, reset") { open(Page.CAT_DATA) }
    }

    // ── backup & restore, one tap away ──
    run {
        val last = com.attendance.tracker.backup.BackupManager.lastBackupMs(ctx)
        val configured = com.attendance.tracker.backup.BackupManager.backupUri(ctx) != null
        var busy by remember { mutableStateOf(false) }
        SoftCard(padding = 14.dp) {
            Text("Your data", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            Text(
                when {
                    !configured -> "No backup file chosen yet \u2014 a new phone would start empty."
                    last <= 0 -> "Backup file chosen, not written yet."
                    else -> "Last backup " + java.time.Instant.ofEpochMilli(last).atZone(java.time.ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofPattern("d MMM, h:mm a"))
                },
                style = MaterialTheme.typography.bodySmall, color = if (configured && last > 0) c.textSecondary else c.warning,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionChip(if (busy) "Backing up\u2026" else "Back up now") {
                    if (busy) return@ActionChip
                    if (!configured) { open(Page.BACKUP); return@ActionChip }
                    busy = true
                    scope.launch {
                        val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { com.attendance.tracker.backup.BackupManager.backupNow(ctx) }.getOrDefault(false)
                        }
                        busy = false
                        Toast.makeText(ctx, if (ok) "Backup saved and verified" else "Couldn't write the backup file \u2014 open Backup to check it", Toast.LENGTH_LONG).show()
                    }
                }
                ActionChip("Restore from file") { open(Page.BACKUP) }
            }
        }
    }

    // ── version: the one thing worth having on the front page ──
    val (sub, action) = when (val u = upd) {
        is UpdateState.Available -> "Update available \u00b7 v${u.info.versionName}" to "Update"
        is UpdateState.Checking -> "Checking\u2026" to null
        is UpdateState.UpToDate -> "Up to date \u2713" to "Check"
        is UpdateState.Downloading -> "Downloading \u00b7 ${u.percent}%" to null
        is UpdateState.Installing -> "Installing\u2026 confirm if asked" to null
        is UpdateState.Failed -> u.message to "Check"
        else -> "Tap Check to look for a new version" to "Check"
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Version ${UpdateManager.currentVersionName}", style = MaterialTheme.typography.labelLarge, color = c.textPrimary)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = if (upd is UpdateState.Available) c.accent else c.textSecondary, maxLines = 2)
        }
        if (action != null) ActionChip(action) { if (upd is UpdateState.Available) open(Page.UPDATES) else scope.launch { UpdateManager.check() } }
    }
}

// ───────────────────────────── category pages ─────────────────────────────

@Composable
internal fun PunchCategory(s: AppSettings, open: (Page) -> Unit) {
    val ctx = LocalContext.current
    val stg = AttendanceController.settings
    val o = s.office
    var health by remember { mutableStateOf<HealthReport?>(null) }
    LaunchedEffect(Unit) { health = runCatching { HealthCheck.run(ctx) }.getOrNull() }
    StepTitle("Auto-punch", "How IN and OUT are detected")
    // Live GPS state (this used to sit at the bottom of Today).
    val live by AttendanceController.state.collectAsStateWithLifecycle()
    val nowTick by androidx.compose.runtime.produceState(System.currentTimeMillis()) {
        while (true) { kotlinx.coroutines.delay(1_000); value = System.currentTimeMillis() }
    }
    LocationCard(live, s.accuracy.maxAccuracyM, nowTick)
    Panel {
        val h = health
        NavRow(painterResource(R.drawable.ic_shield), if ((h?.problems ?: 0) == 0) TileGreen else TileOrange, "Health check",
            h?.let { if (it.problems == 0) "All good" else "${it.problems} to fix" } ?: "Checking\u2026", value = h?.let { "${it.score}/100" }) { open(Page.CHECK) }
    }
    Panel("Where") {
        NavRow(painterResource(R.drawable.ic_gate), TileBlue, "Office",
            o?.let { if (it.hasPolygon) "Area drawn on the map" else "Circle \u2014 draw the exact area" } ?: "Not set") { open(Page.OFFICE) }
        RowLine()
        NavRow(painterResource(R.drawable.ic_target), TilePurple, "Gates", o?.gates?.takeIf { it.isNotEmpty() }?.joinToString { it.name } ?: "None added") { open(Page.GATES) }
    }
    Panel("Detection") {
        val acc = s.accuracy
        val level = when { acc.confirmSamples <= 2 -> 0; acc.confirmSamples >= 4 -> 2; else -> 1 }
        ChoiceBlock("IN / OUT detection", "Faster punches sooner. Safer waits for more GPS readings.") {
            Segmented(listOf("Faster" to 0, "Balanced" to 1, "Safer" to 2), level) { v ->
                val (m, n) = when (v) { 0 -> 50f to 2; 2 -> 30f to 4; else -> 35f to 3 }
                persist(ctx, current().copy(accuracy = current().accuracy.copy(maxAccuracyM = m, confirmSamples = n, rejectMock = true)))
            }
        }
        RowLine()
        var punchMode by remember { mutableIntStateOf(if (!stg.punchAlertsOn) 0 else if (!stg.punchSound) 1 else 2) }
        ChoiceBlock("IN / OUT alerts", "Sound plays at full volume on every punch.") {
            Segmented(listOf("Off" to 0, "Silent" to 1, "Sound" to 2), punchMode) { v -> punchMode = v; stg.punchAlertsOn = v > 0; stg.punchSound = v == 2 }
        }
    }
}

@Composable
internal fun WorkCategory(s: AppSettings, open: (Page) -> Unit) {
    val stg = AttendanceController.settings
    val sc = s.schedule
    StepTitle("Work & holidays", "Your hours, lunch, holidays and pay")
    val nextHol = remember { com.attendance.tracker.data.Holidays.upcoming(days = 120).firstOrNull() }
    Panel {
        NavRow(painterResource(R.drawable.ic_clock), TileBlue, "Work hours",
            "${hoursLabel(sc.netMinutes).removeSuffix(" per day")} net \u00b7 ${daysLabel(sc.workDays)}") { open(Page.HOURS) }
        RowLine()
        NavRow(painterResource(R.drawable.ic_lunch), TileOrange, "Lunch", "${sc.maxLunchMinutes} min per day") { open(Page.LUNCH) }
        RowLine()
        NavRow(rememberVectorPainter(Icons.Filled.DateRange), TilePurple, "Holidays",
            nextHol?.let { "Next: ${it.second} \u00b7 ${it.first.dayOfMonth} ${it.first.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())}" }
                ?: "Add your company's holiday list") { open(Page.HOLIDAYS) }
    }
    Panel("Optional") {
        NavRow(rememberVectorPainter(Icons.Filled.Home), TileGreen, "Home (commute)",
            if (stg.hasHome) "Set \u00b7 commute is measured" else "Measure your travel time") { open(Page.HOME) }
        RowLine()
        NavRow(painterResource(R.drawable.ic_rupee), TileGreen, "Salary & deductions",
            stg.salaryRules.let { r -> if (r.monthlyGross > 0) "\u20B9 %,.0f / month \u00b7 opens the Salary tab".format(r.monthlyGross) else "Opens the Salary tab" }) { UiChrome.requestTab = 4 }
    }
}

@Composable
internal fun NotifyCategory(open: (Page) -> Unit) {
    val stg = AttendanceController.settings
    StepTitle("Reminders", "Switch each one on or off")
    Panel {
        var m1 by remember { mutableStateOf(stg.morningCheckOn) }
        var m2 by remember { mutableStateOf(stg.missedOutCheckOn) }
        var m3 by remember { mutableStateOf(stg.remindWeekly) }
        var m4 by remember { mutableStateOf(stg.remindMonthly) }
        var m5 by remember { mutableStateOf(stg.breakNudge) }
        SwitchItem("Morning check", "When you're at the office but no IN is recorded", m1) { m1 = it; stg.morningCheckOn = it }
        RowLine()
        SwitchItem("Missed OUT yesterday", "A day that ended with an IN and no OUT", m2) { m2 = it; stg.missedOutCheckOn = it }
        RowLine()
        SwitchItem("Weekly report", "Saturday evening", m3) { m3 = it; stg.remindWeekly = it }
        RowLine()
        SwitchItem("Monthly summary", "On the 1st, for last month", m4) { m4 = it; stg.remindMonthly = it }
        RowLine()
        SwitchItem("Break reminder", "Every 2 hours in the office", m5) { m5 = it; stg.breakNudge = it }
    }
    Panel("More") {
        NavRow(rememberVectorPainter(Icons.Filled.Settings), TileGrey, "Times & automation",
            "Reminder times, Live Updates, calendar, lock, travel rate") { open(Page.ADVANCED) }
    }
}

@Composable
internal fun AppCategory(open: (Page) -> Unit) {
    val c = Soft.colors
    val stg = AttendanceController.settings
    val upd by UpdateManager.state.collectAsStateWithLifecycle()
    StepTitle("Appearance & updates", "How the app looks, and which version you have")
    Panel("Appearance") {
        var tm by remember { mutableIntStateOf(stg.themeMode) }
        var accentSel by remember { mutableIntStateOf(stg.accentStyle) }
        ChoiceBlock("Accent colour", "Changes buttons, highlights and the big cards") {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                AccentStyle.all.forEachIndexed { i, st ->
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(Brush.linearGradient(listOf(st.heroA, st.heroB)))
                            .then(if (i == accentSel) Modifier.border(3.dp, c.textPrimary, CircleShape) else Modifier)
                            .pressScale { accentSel = i; stg.accentStyle = i },
                        contentAlignment = Alignment.Center,
                    ) { if (i == accentSel) Text("\u2713", color = Color.White, style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
        ChoiceBlock("Theme", "Night = dark from 7 PM to 7 AM") {
            Segmented(listOf("Auto" to 0, "Light" to 1, "Dark" to 2, "Night" to 3), tm) { tm = it; stg.themeMode = it }
        }
    }
    Panel("Updates") {
        val state = when (val u = upd) {
            is UpdateState.Available -> "Update available \u00b7 v${u.info.versionName}"
            is UpdateState.UpToDate -> "Up to date \u2713"
            is UpdateState.Checking -> "Checking\u2026"
            is UpdateState.Downloading -> "Downloading \u00b7 ${u.percent}%"
            else -> "Tap to check for a new version"
        }
        NavRow(painterResource(R.drawable.ic_system_update), TileBlue, "Version ${UpdateManager.currentVersionName}", state) { open(Page.UPDATES) }
    }
}

@Composable
internal fun DataCategory(open: (Page) -> Unit) {
    val ctx = LocalContext.current
    StepTitle("Backup & data", "Keep your records safe")
    val last = com.attendance.tracker.backup.BackupManager.lastBackupMs(ctx)
    Panel {
        NavRow(painterResource(R.drawable.ic_shield), TileBlue, "Backup & restore",
            if (last > 0) "Last backup ${fmtTime(last)} \u00b7 ${java.time.Instant.ofEpochMilli(last).atZone(java.time.ZoneId.systemDefault()).toLocalDate()}"
            else "Save to Google Drive \u00b7 restore on a new phone") { open(Page.BACKUP) }
    }
    Panel("Danger zone") {
        NavRow(rememberVectorPainter(Icons.Filled.Delete), TileRed, "Delete entries or reset", "Remove test records or start the app over",
            titleColor = Soft.colors.danger) { open(Page.RESET) }
    }
}
