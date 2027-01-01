package com.attendance.tracker.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp

/** White summary card: small label, big figure, one line, then up to three divided stats. */
@Composable
internal fun SummaryCard(label: String, value: String, sub: String, stats: List<Pair<String, String>>, onClick: (() -> Unit)? = null) {
    val c = Soft.colors
    SoftCard(onClick = onClick) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        CountUpText(value, MaterialTheme.typography.displaySmall, c.textPrimary)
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

/** A figure like "₹ 50,175" that counts up to its value when it first shows or changes. Other text is shown as it is. */
@Composable
internal fun CountUpText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val m = remember(text) { Regex("""\d[\d,]*""").find(text) }
    val target = m?.value?.replace(",", "")?.toLongOrNull()
    if (m == null || target == null || target > 100_000_000L) { Text(text, modifier, style = style, color = color, maxLines = 1); return }
    // Rolls from the figure shown before to the new one; coming back to the tab does not replay it.
    var last by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableLongStateOf(0L) }
    var from by remember { androidx.compose.runtime.mutableLongStateOf(last) }
    val anim = remember { Animatable(if (last == target) 1f else 0f) }
    LaunchedEffect(target) {
        if (last == target && anim.value == 1f) return@LaunchedEffect
        from = last; last = target
        anim.snapTo(0f)
        anim.animateTo(1f, tween(600, easing = Motion.ease))
    }
    val f = anim.value.toDouble()
    val shown = if (f >= 1.0) target else (from + (target - from) * f).toLong()
    val grouped = if (m.value.contains(',')) "%,d".format(shown) else shown.toString()
    Text(text.substring(0, m.range.first) + grouped + text.substring(m.range.last + 1), modifier, style = style, color = color, maxLines = 1)
}

/** A soft pulsing grey shape that stands in for content that is still loading. */
@Composable
internal fun Skeleton(modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 16.dp, radius: androidx.compose.ui.unit.Dp = 8.dp) {
    val t = rememberInfiniteTransition(label = "skeleton")
    val a = t.animateFloat(0.45f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "skeletonAlpha")
    Box(modifier.height(height).graphicsLayer { alpha = a.value }.clip(RoundedCornerShape(radius)).background(Soft.colors.cardMuted))
}

/** What the Insights and Salary screens show while their numbers are being worked out. */
@Composable
internal fun SkeletonCards(count: Int = 2) {
    repeat(count) {
        SoftCard {
            Skeleton(Modifier.width(140.dp), 12.dp)
            Spacer(Modifier.height(10.dp))
            Skeleton(Modifier.width(200.dp), 34.dp, 10.dp)
            Spacer(Modifier.height(10.dp))
            Skeleton(Modifier.fillMaxWidth(), 12.dp)
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) { Skeleton(Modifier.weight(1f), 38.dp, 10.dp) }
            }
        }
    }
}
