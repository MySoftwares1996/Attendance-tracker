package com.attendance.tracker.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer

/** White rounded card with a very soft, tinted shadow. */
@Composable
fun SoftCard(
    modifier: Modifier = Modifier,
    shape: Shape = Soft.cardShape,
    color: Color = Soft.colors.card,
    padding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Soft.colors
    // The whole card (shadow included) moves with the finger, not just what is written on it.
    val press = if (onClick != null) rememberPress() else null
    var m = (if (press != null) Modifier.pressLayer(press, 0.02f) else Modifier).then(modifier)
        .fillMaxWidth()
        .shadow(elevation = 2.dp, shape = shape, ambientColor = c.shadow, spotColor = c.shadow)
        .clip(shape)
        .background(color)
        .then(if (c.card.luminance() < 0.5f) Modifier.border(0.5.dp, c.hairline, shape) else Modifier)
    if (onClick != null && press != null) m = m.softClick(press, onClick = onClick)
    Column(m.padding(padding), content = content)
}

/** Gentle press-to-shrink feedback used on tappable surfaces. Accidental double taps are ignored unless [repeatable] (steppers). */
@Composable
fun Modifier.pressScale(onClick: () -> Unit): Modifier = pressScale(false, onClick)

@Composable
fun Modifier.pressScale(repeatable: Boolean, onClick: () -> Unit): Modifier {
    val press = rememberPress()
    return this.pressLayer(press, 0.05f).softClick(press, repeatable, onClick)
}

/** Full-width list row feedback: the row dims while pressed and fades back (like an iOS list), no bounce. */
@Composable
fun Modifier.rowPress(onClick: () -> Unit): Modifier {
    val press = rememberPress()
    val dim = Soft.colors.cardMuted
    return this
        .drawBehind { val a = press.amount.value.coerceIn(0f, 1f); if (a > 0f) drawRect(dim, alpha = a) }
        .softClick(press, repeatable = true, onClick = onClick)
}

/** Large, pill-shaped primary button with a gradient fill. */
@Composable
fun SoftButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: Pair<Color, Color> = Soft.colors.accent to Soft.colors.accent.copy(alpha = 0.85f),
    contentColor: Color = Color.White,
    icon: Painter? = null,
    enabled: Boolean = true,
) {
    val alpha by animateFloatAsState(if (enabled) 1f else 0.45f, label = "btnAlpha")
    val press = rememberPress()
    Box(
        modifier.pressLayer(press)
            .fillMaxWidth()
            .height(54.dp)
            .shadow(if (enabled) 6.dp else 0.dp, Soft.pillShape, ambientColor = colors.second.copy(alpha = 0.22f), spotColor = colors.second.copy(alpha = 0.22f))
            .clip(Soft.pillShape)
            .background(Brush.horizontalGradient(listOf(colors.first.copy(alpha = alpha), colors.second.copy(alpha = alpha))))
            .then(if (enabled) Modifier.softClick(press, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = contentColor, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(text, color = contentColor, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/** Quiet secondary button: tinted background, no shadow. */
@Composable
fun SoftGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Soft.colors.accent,
    background: Color = Soft.colors.accentSoft,
    icon: Painter? = null,
    enabled: Boolean = true,
) {
    val press = rememberPress()
    Box(
        modifier.pressLayer(press)
            .fillMaxWidth()
            .height(50.dp)
            .clip(Soft.pillShape)
            .background(background.copy(alpha = if (enabled) 1f else 0.5f))
            .then(if (enabled) Modifier.softClick(press, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, color = tint.copy(alpha = if (enabled) 1f else 0.5f), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Round tinted icon container. */
@Composable
fun IconBubble(icon: Painter, tint: Color, background: Color, size: Dp = 40.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(background),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.5f)) }
}

/** Card header row: icon bubble + title + optional subtitle. */
@Composable
fun CardHeader(icon: Painter, title: String, subtitle: String? = null, tint: Color = Soft.colors.accent, bubble: Color = Soft.colors.accentSoft) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconBubble(icon, tint, bubble)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Soft.colors.textPrimary)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Soft.colors.textSecondary)
        }
    }
}

/** Plain card title (no icon bubble): the iOS-style heading used inside cards. */
@Composable
fun CardTitle(title: String, subtitle: String? = null) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Soft.colors.textPrimary)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Soft.colors.textSecondary)
    }
}

@Composable
fun Pill(text: String, color: Color, background: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.clip(Soft.pillShape).background(background).padding(horizontal = 12.dp, vertical = 6.dp),
        color = color, style = MaterialTheme.typography.labelMedium,
    )
}

/** Key/value line with soft secondary label. */
@Composable
fun InfoLine(label: String, value: String, valueColor: Color = Soft.colors.textPrimary) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Soft.colors.textSecondary, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = valueColor, textAlign = TextAlign.End)
    }
}

/** Animated circular progress ring. */
@Composable
fun ProgressRing(
    progress: Float,
    color: Color,
    track: Color,
    modifier: Modifier = Modifier,
    stroke: Dp = 10.dp,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing), label = "ring")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val s = stroke.toPx()
            val d = size.minDimension - s
            val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
            drawArc(track, 0f, 360f, false, tl, Size(d, d), style = Stroke(s, cap = StrokeCap.Round))
            drawArc(color, -90f, 360f * p, false, tl, Size(d, d), style = Stroke(s, cap = StrokeCap.Round))
        }
        content()
    }
}

/** Animated horizontal progress bar with rounded ends. */
@Composable
fun SoftBar(progress: Float, color: Color, track: Color, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val p = animateFloatAsState(progress.coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing), label = "bar")
    Box(modifier.fillMaxWidth().height(height).clip(Soft.pillShape).background(track).drawBehind {
        val w = size.width * p.value
        val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - w else 0f
        drawRoundRect(color, Offset(x, 0f), Size(w, size.height), androidx.compose.ui.geometry.CornerRadius(size.height / 2))
    })
}

/** Breathing dot used to show live tracking. */
@Composable
fun PulseDot(color: Color, active: Boolean, size: Dp = 10.dp) {
    if (!active) {
        Box(Modifier.size(size * 2.4f), contentAlignment = Alignment.Center) { Box(Modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.5f))) }
        return
    }
    val t = rememberInfiniteTransition(label = "pulse")
    val halo = t.animateFloat(1f, 2.4f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "halo")
    val haloAlpha = t.animateFloat(0.45f, 0f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "haloA")
    Box(Modifier.size(size * 2.4f), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).graphicsLayer { scaleX = halo.value; scaleY = halo.value; alpha = haloAlpha.value }.clip(CircleShape).background(color))
        Box(Modifier.size(size).clip(CircleShape).background(color))
    }
}

@Composable
fun SoftSwitchRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Soft.colors.textPrimary)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Soft.colors.textSecondary)
        }
        val haptics = LocalHapticFeedback.current
        Switch(
            checked, { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onChange(it) },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF34C759), checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = if (Soft.colors.card.luminance() < 0.5f) Color(0xFF39393D) else Color(0xFFE9E9EA),
                uncheckedBorderColor = Color.Transparent,
            )
        )
    }
}

/** Tinted notice with an action, e.g. permissions. */
@Composable
fun NoticeCard(icon: Painter, text: String, action: String, tint: Color, background: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(Soft.tileShape).background(background).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Soft.colors.textPrimary)
        Spacer(Modifier.width(10.dp))
        Text(
            action,
            Modifier.clip(Soft.pillShape).background(tint).pressScale(onClick).padding(horizontal = 14.dp, vertical = 8.dp),
            color = Color.White, style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** Animated colour helper so status colours cross-fade smoothly. */
@Composable
fun animatedColor(target: Color, label: String, millis: Int = 280): Color =
    animateColorAsState(target, tween(millis, easing = FastOutSlowInEasing), label = label).value

/**
 * Computes [block] on a background thread (database / report work) and returns its latest
 * result; the previous result stays on screen while a new one is computed, so nothing flickers.
 */
@Composable
fun <T> rememberInBackground(vararg keys: Any?, block: () -> T): T? {
    val state = androidx.compose.runtime.produceState<T?>(initialValue = null, *keys) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching(block).getOrNull() } ?: value
    }
    return state.value
}

/** Last result per key, kept for the life of the process so a screen can show it instantly next time it opens. */
object BgCache {
    val values = java.util.concurrent.ConcurrentHashMap<String, Any>()
}

/**
 * Like [rememberInBackground] but starts from the last value computed under [cacheKey] (if any), so the
 * content doesn't pop in (and shift the layout) every time the screen opens; it is replaced when the fresh value arrives.
 */
@Composable
fun <T : Any> rememberCachedInBackground(cacheKey: String, vararg keys: Any?, block: () -> T?): T? {
    @Suppress("UNCHECKED_CAST")
    val state = androidx.compose.runtime.produceState<T?>(initialValue = BgCache.values[cacheKey] as T?, *keys) {
        val fresh = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching(block).getOrNull() }
        if (fresh != null) { BgCache.values[cacheKey] = fresh; value = fresh }
    }
    return state.value
}

/**
 * The big gradient card every tab opens with (same look as Today's): small label, one large figure,
 * a line under it and up to three small stats along the bottom.
 */
@Composable
fun PageHero(
    label: String, value: String, sub: String,
    stats: List<Pair<String, String>> = emptyList(),
    from: Color = Soft.colors.heroA, to: Color = Soft.colors.heroB,
    onClick: (() -> Unit)? = null,
) {
    val shape = Soft.cardShape
    val press = if (onClick != null) rememberPress() else null
    var m = (if (press != null) Modifier.pressLayer(press, 0.02f) else Modifier).fillMaxWidth()
        .shadow(12.dp, shape, ambientColor = to.copy(alpha = 0.30f), spotColor = to.copy(alpha = 0.30f))
        .clip(shape).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(from, to)))
    if (onClick != null && press != null) m = m.softClick(press, onClick = onClick)
    Column(m.padding(20.dp)) {
        Text(label, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color.White, style = MaterialTheme.typography.displaySmall, maxLines = 1)
        Text(sub, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium)
        if (stats.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                stats.take(3).forEach { (l, v) ->
                    Column(Modifier.weight(1f)) {
                        Text(l, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        Text(v, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * Bottom sheet used for quick edits (permission, day mark, …): title, content, then Cancel / Save within thumb reach.
 * Replaces the centred pop-up dialogs so every edit feels like the punch sheet.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SheetFrame(title: String, onDismiss: () -> Unit, confirm: String = "Save", onConfirm: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = Soft.colors
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.card,
        shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, color = c.textPrimary, textAlign = TextAlign.Center)
            content()
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftGhostButton("Cancel", onDismiss, Modifier.weight(1f))
                SoftButton(confirm, onConfirm, Modifier.weight(1f))
            }
        }
    }
}
