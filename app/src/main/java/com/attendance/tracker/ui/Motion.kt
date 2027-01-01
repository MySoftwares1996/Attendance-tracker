package com.attendance.tracker.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest

/** The one set of movement rules every screen shares, so everything speeds up and settles the same way. */
object Motion {
    /** Starts promptly, lands gently. */
    val ease = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** No bounce: glides to its place and can change direction half way without a jolt. */
    fun <T> glide(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = 380f)

    /** Content that opens in place (a notice, an expanded card). */
    val open: EnterTransition get() = expandVertically(glide()) + fadeIn(tween(220, delayMillis = 40))
    val close: ExitTransition get() = shrinkVertically(glide()) + fadeOut(tween(120))
}

/** How far a surface is pressed (0 = resting, 1 = fully pressed). Read only while drawing, so a press never rebuilds the screen. */
@Stable
class PressState internal constructor(internal val source: MutableInteractionSource, internal val amount: Animatable<Float, AnimationVector1D>)

@Composable
fun rememberPress(): PressState {
    val state = remember { PressState(MutableInteractionSource(), Animatable(0f)) }
    LaunchedEffect(state) {
        state.source.interactions.collectLatest { i ->
            when (i) {
                is PressInteraction.Press -> state.amount.animateTo(1f, tween(90, easing = Motion.ease))
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    // A quick tap still shows a small, complete dip instead of a flicker.
                    if (i is PressInteraction.Release && state.amount.value < 0.6f) state.amount.animateTo(0.6f, tween(50))
                    state.amount.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 260f))
                }
            }
        }
    }
    return state
}

/** Shrinks the whole surface a touch while pressed. Put it before the shadow and background. */
fun Modifier.pressLayer(p: PressState, depth: Float = 0.03f): Modifier = graphicsLayer {
    val s = 1f - depth * p.amount.value
    scaleX = s; scaleY = s
}

/** Tap with a soft haptic. Taps closer than 0.7 s are ignored (accidental double tap) unless [repeatable] (steppers). */
@Composable
fun Modifier.softClick(p: PressState, repeatable: Boolean = false, onClick: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    val lastTap = remember { mutableLongStateOf(0L) }
    return clickable(interactionSource = p.source, indication = null, role = Role.Button) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!repeatable && now - lastTap.longValue < 700) return@clickable
        lastTap.longValue = now
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onClick()
    }
}

/** The raised thumb of a segmented control: it slides to the chosen option. Drawn behind [count] equal segments. */
@Composable
internal fun Modifier.slidingThumb(count: Int, index: Int, radius: Dp, color: Color): Modifier {
    val at = animateFloatAsState(index.coerceAtLeast(0).toFloat(), Motion.glide(), label = "thumb")
    if (index < 0 || count <= 0) return this
    return drawBehind {
        val w = size.width / count
        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - w * (at.value + 1) else w * at.value
        val r = CornerRadius(radius.toPx())
        drawRoundRect(Color.Black.copy(alpha = 0.04f), Offset(x, 1.5.dp.toPx()), Size(w, size.height), r)
        drawRoundRect(Color.Black.copy(alpha = 0.05f), Offset(x, 0.5.dp.toPx()), Size(w, size.height), r)
        drawRoundRect(color, Offset(x, 0f), Size(w, size.height), r)
    }
}

/** Scroll position of a bottom tab; tapping the tab you are already on glides back to the top. */
@Composable
internal fun rememberTabScroll(tab: Int): ScrollState {
    val scroll = rememberScrollState()
    OnTabReselected(tab) { scroll.animateScrollTo(0, tween(420, easing = Motion.ease)) }
    return scroll
}

@Composable
internal fun OnTabReselected(tab: Int, toTop: suspend () -> Unit) {
    val seen = remember { UiChrome.reselectTick }
    LaunchedEffect(UiChrome.reselectTick) {
        if (UiChrome.reselectTick != seen && UiChrome.activeTab == tab) toTop()
    }
}
