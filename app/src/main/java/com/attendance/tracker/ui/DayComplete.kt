package com.attendance.tracker.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.dp

/** The moment the day's net hours are done: a check that pops in, with the total and any overtime. Sits at the top of the Today card. */
@Composable
fun DayCompleteNote(netSec: Long, targetSec: Long, overtimeSec: Long) {
    val c = Soft.colors
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)) }
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(Soft.tileShape).background(c.cardMuted).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).scale(pop.value).clip(CircleShape).background(c.success), contentAlignment = Alignment.Center) {
            Text("✓", color = c.onAccent, style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Day complete", style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
            Text("${fmtDuration(netSec)} net of ${fmtDuration(targetSec)}" + if (overtimeSec >= 60) " · +${fmtDuration(overtimeSec)} extra" else "",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
    }
}
