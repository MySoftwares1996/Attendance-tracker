package com.attendance.tracker.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.core.WhyNoPunch
import com.attendance.tracker.permissions.PermissionsManager

/** "No punch recorded? Find out why": the likely causes in plain words, each with a button that fixes it. */
@Composable
fun WhyNoPunchDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = Soft.colors
    val reasons = rememberInBackground(Unit) {
        val st = AttendanceController.state.value
        val p = kotlinx.coroutines.runBlocking { PermissionsManager.status(ctx) }
        val s = AttendanceController.settings
        WhyNoPunch.reasons(WhyNoPunch.Inputs(
            officeSet = s.settings.value.office != null, trackingOn = s.trackingEnabled && com.attendance.tracker.service.TrackingService.running,
            userPaused = s.userPaused, preciseLocation = p.preciseLocation, backgroundLocation = p.backgroundLocation,
            locationSwitchOn = p.locationServicesOn, batteryUnrestricted = p.batteryUnrestricted,
            lastFixAgeMin = st.lastAcceptedMs?.let { ((System.currentTimeMillis() - it) / 60_000).coerceAtLeast(0) },
            lastReject = st.lastReject, presence = st.presence, edgeDistanceM = st.edgeDistanceM,
        ))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Why no punch?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (reasons == null) Text("Checking…", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                else reasons.forEach { r ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(r.text, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        fixIntent(ctx, r.fix)?.let { (label, intent) ->
                            MiniAction(label) { runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                        }
                    }
                }
                Text("Still wrong after this? Use Missed punch to add the time by hand.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        shape = RoundedCornerShape(28.dp), containerColor = c.card,
    )
}

private fun fixIntent(ctx: android.content.Context, f: WhyNoPunch.Fix): Pair<String, Intent>? = when (f) {
    WhyNoPunch.Fix.LOCATION_PERMISSION, WhyNoPunch.Fix.APP_SETTINGS -> "Open app settings" to PermissionsManager.appSettingsIntent(ctx)
    WhyNoPunch.Fix.LOCATION_SWITCH -> "Turn on location" to Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
    WhyNoPunch.Fix.BATTERY -> "Allow background use" to PermissionsManager.batteryIntent(ctx)
    WhyNoPunch.Fix.OFFICE_SETUP, WhyNoPunch.Fix.NONE -> null
}
