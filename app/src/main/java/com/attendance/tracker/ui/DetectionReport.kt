package com.attendance.tracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.core.PunchMethod
import com.attendance.tracker.data.AttendanceEvent
import com.attendance.tracker.data.EventType

@Composable
fun qualityColor(q: PunchMethod.Quality): Color {
    val c = Soft.colors
    return when (q) {
        PunchMethod.Quality.GOOD -> c.success
        PunchMethod.Quality.FAIR -> c.warning
        PunchMethod.Quality.WEAK -> c.danger
        PunchMethod.Quality.MANUAL -> c.accent
    }
}

/** What the method means, in one plain sentence. */
fun methodExplain(i: PunchMethod.Info): String = when (i.kind) {
    PunchMethod.Kind.GATE -> "Time is when you passed ${i.gate ?: "the gate"}."
    PunchMethod.Kind.PATH -> "Time worked out from your GPS path at walking pace" + (i.gate?.let { ", crossing at $it." } ?: ".")
    PunchMethod.Kind.BOUNDARY -> "Time is when your GPS position crossed the office boundary."
    PunchMethod.Kind.SUSTAINED -> "GPS was unsure at the edge, so this was confirmed by your position staying put for several minutes."
    PunchMethod.Kind.ALREADY_INSIDE -> "You were already inside when tracking started, so this is when tracking began."
    PunchMethod.Kind.GAP -> "The phone had no location for a while, so the time is approximate. Check it."
    PunchMethod.Kind.WEAK_GPS -> "GPS was weak (far away, but not precise), so the time is your last good reading in the office. Check it."
    PunchMethod.Kind.MANUAL -> "You added this punch by hand."
} + if (i.edited && i.kind != PunchMethod.Kind.MANUAL) " The time was later edited by hand." else ""

@Composable
fun MethodRow(i: PunchMethod.Info, verified: Boolean = false) {
    val c = Soft.colors
    val col = qualityColor(i.quality)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(i.kind.label, Modifier.clip(Soft.pillShape).background(col.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium, color = col)
        val d = i.detail + if (verified) (if (i.detail.isEmpty()) "" else " · ") + "✓ Verified" else ""
        if (d.isNotEmpty()) Text(d, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
}

/**
 * Today's (or a day's) IN / OUT punches with how each one was detected.
 * Tapping a row opens the punch's own sheet (trail map, change time, remove).
 */
@Composable
fun DetectionList(punches: List<AttendanceEvent>) {
    val c = Soft.colors
    val rows = punches.filter { it.type == EventType.CHECK_IN || it.type == EventType.CHECK_OUT }
    val infos = remember(rows) { rows.map { PunchMethod.of(it.detail, it.accuracyM) } }
    var open by remember { mutableStateOf<AttendanceEvent?>(null) }
    open?.let { e -> PunchSheet(e) { open = null } }
    if (rows.isEmpty()) {
        Text("No punches yet.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        return
    }
    val sum = PunchMethod.summary(infos)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("How each punch was found", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
        val good = sum.weak == 0 && sum.auto == sum.total
        val col = if (sum.weak > 0) c.danger else if (good) c.success else c.accent
        Text("${sum.auto} of ${sum.total} automatic · ${sum.label}", Modifier.clip(Soft.pillShape).background(col.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, color = col)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { idx, e ->
            val i = infos[idx]
            Row(Modifier.fillMaxWidth().clip(Soft.tileShape).pressScale { open = e }.padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.Top) {
                Text(AttendanceController.clock(e.timeMs), Modifier.widthIn(min = 72.dp), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, color = c.textPrimary)
                Box(Modifier.padding(top = 5.dp).size(10.dp).clip(CircleShape).background(qualityColor(i.quality)))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("${if (e.type == EventType.CHECK_IN) "IN" else "OUT"} · ${i.kind.label}", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                    if (i.detail.isNotEmpty()) Text(i.detail, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                Text("›", style = MaterialTheme.typography.titleMedium, color = c.textSecondary)
            }
        }
    }
    if (sum.weak > 0) Text("Red punches were timed from weak or missing GPS. Tap one to check its trail and correct the time if needed.",
        style = MaterialTheme.typography.bodySmall, color = c.danger)
}
