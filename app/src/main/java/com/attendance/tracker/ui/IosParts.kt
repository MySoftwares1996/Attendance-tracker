package com.attendance.tracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** White summary card: small label, big figure, one line, then up to three divided stats. */
@Composable
internal fun SummaryCard(label: String, value: String, sub: String, stats: List<Pair<String, String>>, onClick: (() -> Unit)? = null) {
    val c = Soft.colors
    SoftCard(Modifier.then(if (onClick != null) Modifier.rowPress(onClick) else Modifier)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = MaterialTheme.typography.displaySmall, color = c.textPrimary, maxLines = 1)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        if (stats.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.hairline))
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                stats.forEachIndexed { i, (l, v) ->
                    if (i > 0) Box(Modifier.width(0.5.dp).height(36.dp).background(c.hairline).align(Alignment.CenterVertically))
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(v, style = MaterialTheme.typography.titleLarge, color = c.textPrimary, maxLines = 1)
                        Text(l, style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                    }
                }
            }
        }
    }
}

/** Month name at the left, ‹ › at the right. */
@Composable
internal fun MonthNav(title: String, canNext: Boolean, onPrev: () -> Unit, onNext: () -> Unit) {
    val c = Soft.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
        Text("\u2039", Modifier.clip(CircleShape).pressScale { onPrev() }.padding(horizontal = 14.dp, vertical = 2.dp), fontSize = 30.sp, color = c.accent)
        Text("\u203A", Modifier.clip(CircleShape).then(if (canNext) Modifier.pressScale { onNext() } else Modifier).padding(horizontal = 14.dp, vertical = 2.dp),
            fontSize = 30.sp, color = if (canNext) c.accent else c.hairline)
    }
}

/** A grouped-list row: tinted square icon, title and note, value at the right. */
@Composable
internal fun ValueRow(glyph: String, tint: Color, title: String, note: String, value: String, onClick: (() -> Unit)? = null) {
    val c = Soft.colors
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.rowPress(onClick) else Modifier).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Text(glyph, fontSize = 17.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 1)
            Text(note, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 1)
    }
}
