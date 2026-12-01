package com.attendance.tracker.ui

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
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.R
import com.attendance.tracker.core.AccuracyConfig
import com.attendance.tracker.data.AppSettings
import com.attendance.tracker.health.HealthCheck
import com.attendance.tracker.health.HealthReport
import com.attendance.tracker.update.UpdateManager
import com.attendance.tracker.update.UpdateState
import kotlinx.coroutines.launch
import java.util.Locale

// The Settings home page: grouped cards under small section labels; every row is a coloured icon tile,
// a title with a one-line state, and on the right a chevron, a switch or a few quick choices.

private val TileGrey = Color(0xFF7A7F8C)
private val TilePurple = Color(0xFF6A4FE8)
private val TileBlue = Color(0xFF3F5BFF)
private val TileGreen = Color(0xFF12A87A)
private val TileOrange = Color(0xFFD0640F)
private val TileRed = Color(0xFFE0452B)
private val TileTeal = Color(0xFF0E8C8C)

@Composable
internal fun IconTile(icon: Painter, color: Color) {
    Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun SettingsSection(title: String) {
    Text(title.uppercase(Locale.getDefault()), Modifier.padding(start = 10.dp, top = 8.dp),
        style = MaterialTheme.typography.labelMedium, color = Soft.colors.textSecondary)
}

@Composable
internal fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) = SoftCard(padding = 6.dp, content = content)

/** One row. [trailing] sits on the right; [below] (e.g. quick choices) goes under the text. */
@Composable
internal fun SettingsRow(
    icon: Painter, tile: Color, title: String, subtitle: String? = null,
    titleColor: Color = Soft.colors.textPrimary, subtitleColor: Color = Soft.colors.textSecondary,
    onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null, below: (@Composable () -> Unit)? = null,
) {
    val c = Soft.colors
    val base = Modifier.fillMaxWidth().clip(Soft.tileShape)
    Column((if (onClick != null) base.pressScale(onClick) else base).padding(horizontal = 10.dp, vertical = 9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon, tile)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = titleColor)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor, maxLines = 2)
            }
            trailing?.invoke()
            if (onClick != null && trailing == null) {
                Icon(rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), null, tint = c.textSecondary)
            }
        }
        if (below != null) Row(Modifier.padding(start = 50.dp, top = 8.dp)) { below() }
    }
}

@Composable
internal fun SettingsDivider() = Box(Modifier.padding(start = 60.dp).fillMaxWidth().height(1.dp).background(Soft.colors.hairline))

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
            .padding(horizontal = 14.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelLarge, color = if (danger) c.danger else c.accent)
}

@Composable
private fun SwitchEnd(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(checked, onChange, colors = SwitchDefaults.colors(
        checkedThumbColor = Color.White, checkedTrackColor = Soft.colors.success,
        uncheckedThumbColor = Color.White, uncheckedTrackColor = Soft.colors.hairline, uncheckedBorderColor = Color.Transparent))
}

@Composable
internal fun SettingsHome(s: AppSettings, open: (Page) -> Unit) {
    val c = Soft.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val stg = AttendanceController.settings
    val sc = s.schedule
    val o = s.office

    var health by remember { mutableStateOf<HealthReport?>(null) }
    LaunchedEffect(Unit) { health = runCatching { HealthCheck.run(ctx) }.getOrNull() }
    val upd by UpdateManager.state.collectAsStateWithLifecycle()

    Column(Modifier.padding(start = 4.dp, top = 4.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
    }

    // ── appearance and version ──
    SettingsGroup {
        var tm by remember { mutableIntStateOf(stg.themeMode) }
        SettingsRow(rememberVectorPainter(Icons.Filled.Settings), TileGrey, "Theme",
            below = { MiniChips(listOf("Auto" to 0, "Light" to 1, "Dark" to 2, "7PM–7AM" to 3), tm) { tm = it; stg.themeMode = it } })
        SettingsDivider()
        val (sub, subColor, action) = when (val u = upd) {
            is UpdateState.Available -> Triple("Update available · v${u.info.versionName}", c.accent, "Update")
            is UpdateState.Checking -> Triple("Checking…", c.textSecondary, null)
            is UpdateState.UpToDate -> Triple("Up to date ✓", c.success, "Check")
            is UpdateState.Downloading -> Triple("Downloading v${u.info.versionName} · ${u.percent}%", c.accent, null)
            is UpdateState.Installing -> Triple("Installing… confirm if asked", c.accent, null)
            is UpdateState.Failed -> Triple(u.message, c.danger, "Check")
            else -> Triple("Tap Check to look for a new version", c.textSecondary, "Check")
        }
        SettingsRow(painterResource(R.drawable.ic_system_update), TileBlue, "Version ${UpdateManager.currentVersionName}", sub, subtitleColor = subColor,
            trailing = if (action != null) ({
                ActionChip(action) { if (upd is UpdateState.Available) open(Page.UPDATES) else scope.launch { UpdateManager.check() } }
            }) else null)
    }

    // ── auto-punch ──
    SettingsSection("Auto-punch")
    SettingsGroup {
        val h = health
        val good = (h?.score ?: 100) >= 85
        SettingsRow(painterResource(R.drawable.ic_shield), if (good) TileGreen else TileOrange, "Auto-punch health",
            h?.let { if (it.problems == 0) "${it.score}/100 · all good" else "${it.score}/100 · ${it.problems} to fix" } ?: "Checking…",
            subtitleColor = if (good) c.success else c.warning, onClick = { open(Page.CHECK) })
        SettingsDivider()
        SettingsRow(painterResource(R.drawable.ic_gate), TileBlue, "Office",
            o?.let { if (it.hasPolygon) "${it.name} · area drawn on map" else "${it.name} · circle — tap to draw the exact area" } ?: "Not set",
            onClick = { open(Page.OFFICE) })
        SettingsDivider()
        SettingsRow(painterResource(R.drawable.ic_target), TilePurple, "Gates",
            o?.gates?.takeIf { it.isNotEmpty() }?.joinToString { it.name } ?: "None added", onClick = { open(Page.GATES) })
        SettingsDivider()
        val acc = s.accuracy
        val level = when { acc.confirmSamples <= 2 -> 0; acc.confirmSamples >= 4 -> 2; else -> 1 }
        SettingsRow(rememberVectorPainter(Icons.Filled.Settings), TileTeal, "IN / OUT detection",
            "Faster punches sooner · Safer waits for more GPS readings",
            below = {
                MiniChips(listOf("Faster" to 0, "Balanced" to 1, "Safer" to 2), level) { v ->
                    val (m, n) = when (v) { 0 -> 50f to 2; 2 -> 30f to 4; else -> 35f to 3 }
                    persist(ctx, current().copy(accuracy = current().accuracy.copy(maxAccuracyM = m, confirmSamples = n, rejectMock = true)))
                }
            })
        SettingsDivider()
        var punchMode by remember { mutableIntStateOf(if (!stg.punchAlertsOn) 0 else if (!stg.punchSound) 1 else 2) }
        SettingsRow(rememberVectorPainter(Icons.Filled.Notifications), TileOrange, "IN / OUT alerts",
            "Sound plays at full volume on every punch",
            below = { MiniChips(listOf("Off" to 0, "Silent" to 1, "Sound" to 2), punchMode) { v -> punchMode = v; stg.punchAlertsOn = v > 0; stg.punchSound = v == 2 } })
    }

    // ── work and pay ──
    SettingsSection("Work & pay")
    SettingsGroup {
        SettingsRow(painterResource(R.drawable.ic_clock), TileBlue, "Work hours",
            "${hoursLabel(sc.netMinutes).removeSuffix(" per day")} net + ${sc.maxLunchMinutes}m lunch · ${daysLabel(sc.workDays)}",
            onClick = { open(Page.HOURS) })
        SettingsDivider()
        SettingsRow(painterResource(R.drawable.ic_lunch), TileOrange, "Lunch", "${sc.maxLunchMinutes} min per day", onClick = { open(Page.LUNCH) })
        SettingsDivider()
        val nextHol = remember { com.attendance.tracker.data.Holidays.upcoming(days = 120).firstOrNull() }
        SettingsRow(rememberVectorPainter(Icons.Filled.DateRange), TilePurple, "Holidays",
            nextHol?.let { "Next: ${it.second} · ${it.first.dayOfMonth} ${it.first.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())}" }
                ?: "Add your company's holiday list", onClick = { open(Page.HOLIDAYS) })
        SettingsDivider()
        SettingsRow(rememberVectorPainter(Icons.Filled.Home), TileGreen, "Home (commute)",
            if (stg.hasHome) "Set · commute is measured" else "Optional · measure travel time", onClick = { open(Page.HOME) })
        SettingsDivider()
        SettingsRow(painterResource(R.drawable.ic_rupee), TileGreen, "Salary & deductions",
            stg.salaryRules.let { r -> if (r.monthlyGross > 0) "₹ %,.0f / month · opens the Salary tab".format(r.monthlyGross) else "Optional · opens the Salary tab" },
            onClick = { UiChrome.requestTab = 4 })
    }

    // ── reminders ──
    SettingsSection("Reminders")
    SettingsGroup {
        var m1 by remember { mutableStateOf(stg.morningCheckOn) }
        var m2 by remember { mutableStateOf(stg.missedOutCheckOn) }
        var m3 by remember { mutableStateOf(stg.remindWeekly) }
        var m4 by remember { mutableStateOf(stg.remindMonthly) }
        var m5 by remember { mutableStateOf(stg.breakNudge) }
        SettingsRow(rememberVectorPainter(Icons.Filled.Notifications), TileOrange, "Morning check", "Near the office but no IN recorded",
            trailing = { SwitchEnd(m1) { m1 = it; stg.morningCheckOn = it } })
        SettingsDivider()
        SettingsRow(rememberVectorPainter(Icons.Filled.Notifications), TileRed, "Missed OUT yesterday", "A day that ended with an IN and no OUT",
            trailing = { SwitchEnd(m2) { m2 = it; stg.missedOutCheckOn = it } })
        SettingsDivider()
        SettingsRow(rememberVectorPainter(Icons.Filled.DateRange), TileBlue, "Weekly report", "Saturday evening",
            trailing = { SwitchEnd(m3) { m3 = it; stg.remindWeekly = it } })
        SettingsDivider()
        SettingsRow(rememberVectorPainter(Icons.Filled.DateRange), TilePurple, "Monthly summary", "On the 1st",
            trailing = { SwitchEnd(m4) { m4 = it; stg.remindMonthly = it } })
        SettingsDivider()
        SettingsRow(rememberVectorPainter(Icons.Filled.Notifications), TileTeal, "Break reminder", "Every 2 hours in the office",
            trailing = { SwitchEnd(m5) { m5 = it; stg.breakNudge = it } })
        SettingsDivider()
        SettingsRow(rememberVectorPainter(Icons.Filled.Settings), TileGrey, "More reminders & times", "Reminder times, lock, travel rate, calendar",
            onClick = { open(Page.ADVANCED) })
    }

    // ── data ──
    SettingsSection("Data")
    SettingsGroup {
        val last = com.attendance.tracker.backup.BackupManager.lastBackupMs(ctx)
        SettingsRow(painterResource(R.drawable.ic_shield), TileBlue, "Backup & restore",
            if (last > 0) "Last backup ${fmtTime(last)} · ${java.time.Instant.ofEpochMilli(last).atZone(java.time.ZoneId.systemDefault()).toLocalDate()}"
            else "Save to Google Drive · restore on a new phone", onClick = { open(Page.BACKUP) })
        SettingsDivider()
        SettingsRow(rememberVectorPainter(Icons.Filled.Delete), TileRed, "Danger zone", "Delete test records or start over",
            titleColor = c.danger,
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionChip("Delete entries", danger = true) { open(Page.RESET) }
                    ActionChip("Reset", danger = true) { open(Page.RESET) }
                }
            })
    }
}
