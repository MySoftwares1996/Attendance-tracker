package com.attendance.tracker.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.data.AttendanceEvent
import com.attendance.tracker.data.EventType
import com.attendance.tracker.trailFor

/**
 * Everything about one punch in one place: when, where, how sure the GPS was, the trail it was judged from,
 * and the actions (change the time, mark the outing On duty, remove it).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PunchSheet(e: AttendanceEvent, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = Soft.colors
    val isIn = e.type == EventType.CHECK_IN
    val office = remember { AttendanceController.settings.settings.value.office }
    val trail = remember(e.id) { AttendanceController.trailFor(e.timeMs) }
    val outing = remember(e.id) { if (isIn) null else AttendanceController.outingFor(e) }
    var editOpen by remember { mutableStateOf(false) }
    var removeOpen by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }
    if (editOpen) EditPunchDialog(e) { editOpen = false; onDismiss() }
    if (removeOpen) AlertDialog(
        onDismissRequest = { removeOpen = false },
        title = { Text("Remove this ${if (isIn) "IN" else "OUT"}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Use this for a wrong punch (for example a false OUT from weak GPS). It is noted in the day's log.",
                    style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                OutlinedTextField(reason, { reason = it }, label = { Text("Reason (optional)") }, modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp), maxLines = 2)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                AttendanceController.removePunch(e, reason)
                Toast.makeText(ctx, "Punch removed", Toast.LENGTH_SHORT).show()
                removeOpen = false; onDismiss()
            }) { Text("Remove", color = c.danger) }
        },
        dismissButton = { TextButton(onClick = { removeOpen = false }) { Text("Keep") } },
        shape = RoundedCornerShape(28.dp), containerColor = c.card,
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${if (isIn) "IN" else "OUT"} · ${AttendanceController.clock(e.timeMs)}", style = MaterialTheme.typography.headlineSmall, color = c.textPrimary)
            val manual = e.detail.startsWith(AttendanceController.MANUAL_PREFIX)
            val gate = Regex("via (.+?)( \\(|$| ·)").find(e.detail)?.groupValues?.get(1)
            val facts = buildList {
                if (manual) add("Added by hand") else add(gate ?: "Office boundary")
                e.accuracyM?.let { add("±${it.toInt()} m") }
                if (e.detail.contains(com.attendance.tracker.security.TrustChecks.VERIFIED)) add("✓ Verified")
                if (e.detail.contains("Edited from")) add("time edited")
                if (e.detail.contains("approximate")) add("time approximate")
            }
            Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)

            if (trail != null && office != null && trail.points.isNotEmpty()) {
                TrailMap(trail, office)
                val farthest = trail.points.maxOf { office.edgeDistanceM(it.lat, it.lng) }
                val back = outing?.inMs?.let { ((it - e.timeMs) / 60_000).coerceAtLeast(0) }
                Text(buildString {
                    append("${trail.points.size} GPS readings · ")
                    append(if (farthest > 0) "up to ${farthest.toInt()} m outside the boundary" else "all inside the boundary")
                    if (back != null) append(" · back in $back min")
                }, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                Text("Orange: readings up to the punch · red: after it · blue: gates", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
            } else {
                Text(if (manual) "A punch you added has no GPS trail." else "No GPS trail was saved for this punch.",
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }

            if (!isIn) OutingSection(e)

            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Change time", Modifier.weight(1f).clip(Soft.pillShape).background(c.accentSoft).pressScale { editOpen = true }.padding(vertical = 12.dp),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge, color = c.accent)
                Text("Remove", Modifier.weight(1f).clip(Soft.pillShape).background(c.dangerSoft).pressScale { removeOpen = true }.padding(vertical = 12.dp),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge, color = c.danger)
            }
        }
    }
}
