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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextAlign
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
internal fun IconTile(icon: Painter, color: Color, size: androidx.compose.ui.unit.Dp = 38.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(11.dp)).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.53f))
    }
}

@Composable
internal fun SettingsSection(title: String) {
    Text(title.uppercase(Locale.getDefault()), Modifier.padding(start = 8.dp, top = 10.dp),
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
            .padding(horizontal = 14.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelLarge, color = if (danger) c.danger else c.accent)
}


/** Choices that share the full width equally, so every option is always visible (no sideways scrolling). */
@Composable
internal fun <T> Segmented(options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    val c = Soft.colors
    Row(Modifier.fillMaxWidth().clip(Soft.pillShape).background(c.cardMuted).padding(3.dp)) {
        options.forEach { (label, value) ->
            val on = value == selected
            Box(Modifier.weight(1f).clip(Soft.pillShape).background(if (on) c.accent else Color.Transparent)
                .pressScale { onSelect(value) }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) Color.White else c.textPrimary, maxLines = 1)
            }
        }
    }
}

/** A square-ish card for one setting page: icon, name and its current state. */
@Composable
private fun SettingTile(icon: Painter, color: Color, title: String, sub: String, modifier: Modifier, onClick: () -> Unit) {
    val c = Soft.colors
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(c.card).pressScale(onClick).padding(14.dp)) {
        IconTile(icon, color, 42.dp)
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 1)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 2)
    }
}

/** A pill you tap to switch on (green with a tick) or off. */
@Composable
private fun ToggleChip(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Soft.colors
    Text((if (checked) "\u2713  " else "") + label,
        Modifier.clip(Soft.pillShape).background(if (checked) c.success else c.cardMuted).pressScale { onChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 9.dp),
        style = MaterialTheme.typography.labelLarge, color = if (checked) Color.White else c.textPrimary)
}

@OptIn(ExperimentalLayoutApi::class)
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

    // ── status hero: is auto-punch ready, and which version is installed ──
    val h = health
    val good = (h?.problems ?: 0) == 0
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
        .background(Brush.linearGradient(if (good) listOf(Color(0xFF12B886), Color(0xFF0E8C8C)) else listOf(Color(0xFFF59F00), Color(0xFFE0452B))))
        .padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("AUTO-PUNCH", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
                Text(when {
                    h == null -> "Checking\u2026"
                    h.problems == 0 -> "Ready"
                    else -> "${h.problems} to fix"
                }, style = MaterialTheme.typography.headlineMedium, color = Color.White)
                Text(h?.let { "Score ${it.score}/100" } ?: "Looking at permissions and GPS", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.9f))
            }
            Text("Health check", Modifier.clip(Soft.pillShape).background(Color.White).pressScale { open(Page.CHECK) }.padding(horizontal = 16.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge, color = if (good) Color(0xFF0E8C8C) else Color(0xFFD0640F))
        }
        Spacer(Modifier.height(14.dp))
        val (sub, action) = when (val u = upd) {
            is UpdateState.Available -> "Update available \u00b7 v${u.info.versionName}" to "Update"
            is UpdateState.Checking -> "Checking for updates\u2026" to null
            is UpdateState.UpToDate -> "Up to date \u2713" to "Check"
            is UpdateState.Downloading -> "Downloading \u00b7 ${u.percent}%" to null
            is UpdateState.Installing -> "Installing\u2026 confirm if asked" to null
            is UpdateState.Failed -> u.message to "Check"
            else -> "Tap Check to look for a new version" to "Check"
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Version ${UpdateManager.currentVersionName}", style = MaterialTheme.typography.titleSmall, color = Color.White)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.9f), maxLines = 2)
            }
            if (action != null) Text(action, Modifier.clip(Soft.pillShape).background(Color.White.copy(alpha = 0.25f)).pressScale {
                if (upd is UpdateState.Available) open(Page.UPDATES) else scope.launch { UpdateManager.check() }
            }.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge, color = Color.White)
        }
    }

    // ── quick settings: each choice on its own full-width switch ──
    SettingsSection("Quick settings")
    SoftCard {
        var tm by remember { mutableIntStateOf(stg.themeMode) }
        Text("Theme", style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
        Spacer(Modifier.height(8.dp))
        Segmented(listOf("Auto" to 0, "Light" to 1, "Dark" to 2, "Night" to 3), tm) { tm = it; stg.themeMode = it }
        Text("Night = dark from 7 PM to 7 AM", Modifier.padding(top = 4.dp, start = 4.dp), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)

        Spacer(Modifier.height(16.dp))
        val acc = s.accuracy
        val level = when { acc.confirmSamples <= 2 -> 0; acc.confirmSamples >= 4 -> 2; else -> 1 }
        Text("IN / OUT detection", style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
        Spacer(Modifier.height(8.dp))
        Segmented(listOf("Faster" to 0, "Balanced" to 1, "Safer" to 2), level) { v ->
            val (m, n) = when (v) { 0 -> 50f to 2; 2 -> 30f to 4; else -> 35f to 3 }
            persist(ctx, current().copy(accuracy = current().accuracy.copy(maxAccuracyM = m, confirmSamples = n, rejectMock = true)))
        }
        Text("Faster punches sooner \u00b7 Safer waits for more GPS readings", Modifier.padding(top = 4.dp, start = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)

        Spacer(Modifier.height(16.dp))
        var punchMode by remember { mutableIntStateOf(if (!stg.punchAlertsOn) 0 else if (!stg.punchSound) 1 else 2) }
        Text("IN / OUT alerts", style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
        Spacer(Modifier.height(8.dp))
        Segmented(listOf("Off" to 0, "Silent" to 1, "Sound" to 2), punchMode) { v -> punchMode = v; stg.punchAlertsOn = v > 0; stg.punchSound = v == 2 }
        Text("Sound plays at full volume on every punch", Modifier.padding(top = 4.dp, start = 4.dp), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }

    // ── setup pages as a grid of tiles ──
    SettingsSection("Set up")
    val last = com.attendance.tracker.backup.BackupManager.lastBackupMs(ctx)
    val nextHol = remember { com.attendance.tracker.data.Holidays.upcoming(days = 120).firstOrNull() }
    val tiles = listOf<Triple<Triple<Painter, Color, String>, String, () -> Unit>>(
        Triple(Triple(painterResource(R.drawable.ic_gate), TileBlue, "Office"),
            o?.let { if (it.hasPolygon) "Area drawn on map" else "Circle \u00b7 draw the exact area" } ?: "Not set") { open(Page.OFFICE) },
        Triple(Triple(painterResource(R.drawable.ic_target), TilePurple, "Gates"),
            o?.gates?.takeIf { it.isNotEmpty() }?.joinToString { it.name } ?: "None added") { open(Page.GATES) },
        Triple(Triple(painterResource(R.drawable.ic_clock), TileBlue, "Work hours"),
            "${hoursLabel(sc.netMinutes).removeSuffix(" per day")} net \u00b7 ${daysLabel(sc.workDays)}") { open(Page.HOURS) },
        Triple(Triple(painterResource(R.drawable.ic_lunch), TileOrange, "Lunch"), "${sc.maxLunchMinutes} min per day") { open(Page.LUNCH) },
        Triple(Triple(rememberVectorPainter(Icons.Filled.DateRange), TilePurple, "Holidays"),
            nextHol?.let { "${it.second} \u00b7 ${it.first.dayOfMonth} ${it.first.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())}" }
                ?: "Add your list") { open(Page.HOLIDAYS) },
        Triple(Triple(rememberVectorPainter(Icons.Filled.Home), TileGreen, "Home"),
            if (stg.hasHome) "Commute measured" else "Optional") { open(Page.HOME) },
        Triple(Triple(painterResource(R.drawable.ic_rupee), TileGreen, "Salary"),
            stg.salaryRules.let { r -> if (r.monthlyGross > 0) "\u20B9 %,.0f / month".format(r.monthlyGross) else "Optional" }) { UiChrome.requestTab = 4 },
        Triple(Triple(painterResource(R.drawable.ic_shield), TileTeal, "Backup"),
            if (last > 0) "Last ${fmtTime(last)} \u00b7 ${java.time.Instant.ofEpochMilli(last).atZone(java.time.ZoneId.systemDefault()).toLocalDate().let { "${it.dayOfMonth} ${it.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())}" }}"
            else "Not set up") { open(Page.BACKUP) },
    )
    tiles.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { (head, sub, click) ->
                SettingTile(head.first, head.second, head.third, sub, Modifier.weight(1f).fillMaxHeight(), click)
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }

    // ── reminders: tap to switch on / off ──
    SettingsSection("Reminders")
    SoftCard {
        var m1 by remember { mutableStateOf(stg.morningCheckOn) }
        var m2 by remember { mutableStateOf(stg.missedOutCheckOn) }
        var m3 by remember { mutableStateOf(stg.remindWeekly) }
        var m4 by remember { mutableStateOf(stg.remindMonthly) }
        var m5 by remember { mutableStateOf(stg.breakNudge) }
        Text("Tap to switch on or off", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleChip("Morning check", m1) { m1 = it; stg.morningCheckOn = it }
            ToggleChip("Missed OUT", m2) { m2 = it; stg.missedOutCheckOn = it }
            ToggleChip("Weekly report", m3) { m3 = it; stg.remindWeekly = it }
            ToggleChip("Monthly summary", m4) { m4 = it; stg.remindMonthly = it }
            ToggleChip("Break every 2 h", m5) { m5 = it; stg.breakNudge = it }
        }
        Spacer(Modifier.height(10.dp))
        Text("Reminder times, lock, travel rate, calendar \u203A", Modifier.clip(Soft.pillShape).pressScale { open(Page.ADVANCED) }.padding(vertical = 6.dp),
            style = MaterialTheme.typography.labelLarge, color = c.accent)
    }

    // ── danger zone ──
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.dangerSoft).padding(16.dp)) {
        Text("Danger zone", style = MaterialTheme.typography.titleSmall, color = c.danger)
        Text("Delete test records, or start the whole app over", style = MaterialTheme.typography.bodySmall, color = c.danger.copy(alpha = 0.8f))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Delete entries", "Reset").forEach { label ->
                Text(label, Modifier.weight(1f).clip(Soft.pillShape).background(c.danger).pressScale { open(Page.RESET) }.padding(vertical = 11.dp),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge, color = Color.White)
            }
        }
    }
}
