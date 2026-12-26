package com.attendance.tracker.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.backup.BackupManager
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** First launch: start fresh, or bring everything back from a backup file. */
object Welcome {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("welcome", Context.MODE_PRIVATE)

    /** Shown only on a brand-new install: not set up yet and no records on the phone. */
    fun needed(ctx: Context): Boolean =
        !prefs(ctx).getBoolean("done", false) && !AttendanceController.settings.onboarded &&
            AttendanceController.settings.settings.value.office == null &&
            AttendanceController.db.counts()["events"] == 0

    fun done(ctx: Context) = prefs(ctx).edit().putBoolean("done", true).apply()
}

@Composable
fun WelcomeScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val c = Soft.colors
    var pending by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) pending = u }

    Column(
        Modifier.fillMaxSize().background(c.background).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Text("Welcome", style = MaterialTheme.typography.displaySmall, color = c.textPrimary)
        Text("Automatic office attendance from your location and gates. How would you like to begin?",
            style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))

        Panel {
            WelcomeChoice("\u2728", c.accent, "Start fresh", "New setup: allow location, draw your office and gates, set hours and lunch.") { Welcome.done(ctx); onDone() }
            RowLine()
            WelcomeChoice("\u267B\uFE0F", c.success, "Restore from backup",
                "Pick your backup file (e.g. attendance-backup.json on Google Drive). Your history, office map, gates, salary, leave and all settings come back exactly as they were.") {
                pick.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
            }
        }

        if (busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), color = c.accent)
        Text("You'll still be asked to allow location afterwards — Android never restores permissions from a backup.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }

    pending?.let { u ->
        var pwTyped by remember(u) { mutableStateOf("") }
        var pwApplied by remember(u) { mutableStateOf<String?>(null) }
        val info = remember(u, pwApplied) { BackupManager.inspect(ctx, u, pwApplied) }
        val needsPw = com.attendance.tracker.core.BackupCrypto.needsPassword(info.exceptionOrNull()?.message)
        val f = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a")
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (info.isSuccess) "Restore this backup?" else "Can't use this file") },
            text = {
                info.fold({ i ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        InfoLine("Made on", if (i.createdAt > 0) Instant.ofEpochMilli(i.createdAt).atZone(ZoneId.systemDefault()).format(f) else "—")
                        InfoLine("Records", "${i.events}")
                        InfoLine("Day marks", "${i.marks}")
                        InfoLine("Office map", if (i.hasOffice) "Yes · ${i.gates} gate${if (i.gates == 1) "" else "s"}" else "No")
                        InfoLine("Checksum", if (i.verified) "Verified ✓" else "Older format", if (i.verified) c.success else c.warning)
                    }
                }, { e ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(e.message ?: "This file can't be used.")
                        if (needsPw) androidx.compose.material3.OutlinedTextField(pwTyped, { pwTyped = it }, singleLine = true,
                            label = { Text("Backup password") },
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                    }
                })
            },
            confirmButton = {
                if (needsPw) TextButton(enabled = pwTyped.isNotEmpty(), onClick = { pwApplied = pwTyped }) { Text("Unlock") }
                else if (info.isSuccess) TextButton(onClick = {
                    busy = true
                    val err = BackupManager.restore(ctx, u, pwApplied)
                    busy = false; pending = null
                    if (err == null) {
                        Welcome.done(ctx)
                        Toast.makeText(ctx, "Restored ✓ everything verified", Toast.LENGTH_LONG).show()
                        onDone()
                    } else Toast.makeText(ctx, err, Toast.LENGTH_LONG).show()
                }) { Text("Restore") }
                else TextButton(onClick = { pending = null }) { Text("Choose another") }
            },
            dismissButton = { if (info.isSuccess || needsPw) TextButton(onClick = { pending = null }) { Text("Cancel") } },
            shape = RoundedCornerShape(28.dp), containerColor = c.card,
        )
    }
}

/** One row of the Welcome list: tinted square icon, title, a few lines of explanation, chevron. */
@Composable
private fun WelcomeChoice(glyph: String, tint: androidx.compose.ui.graphics.Color, title: String, body: String, onClick: () -> Unit) {
    val c = Soft.colors
    Row(Modifier.fillMaxWidth().rowPress(onClick).padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(40.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Text(glyph, fontSize = 20.sp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            Spacer(Modifier.height(2.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        }
        Text("\u203A", Modifier.padding(start = 8.dp), color = c.textSecondary.copy(alpha = 0.5f), style = MaterialTheme.typography.titleLarge)
    }
}
